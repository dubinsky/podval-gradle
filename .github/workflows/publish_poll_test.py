import subprocess
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import publish_poll as poll


WORKFLOW = Path(__file__).resolve().parent / "publish-library.yaml"
CI = Path(__file__).resolve().parent / "CI.yaml"
SUBPROJECT_POM = Path("lib/build/publications/library/pom-default.xml")


def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


def pom_xml(group: str | None, artifact: str, version: str) -> str:
    group_line = f"  <groupId>{group}</groupId>\n" if group else ""
    return (
        '<?xml version="1.0" encoding="UTF-8"?>\n'
        '<project xmlns="http://maven.apache.org/POM/4.0.0">\n'
        "  <modelVersion>4.0.0</modelVersion>\n"
        "  <dependencies>\n"
        "    <dependency>\n"
        "      <groupId>com.wrong</groupId>\n"
        "      <artifactId>nope</artifactId>\n"
        "      <version>9.9.9</version>\n"
        "    </dependency>\n"
        "  </dependencies>\n"
        f"{group_line}"
        f"  <artifactId>{artifact}</artifactId>\n"
        f"  <version>{version}</version>\n"
        "</project>\n"
    )


def quiet(*args, **kwargs):
    kwargs["log"] = lambda _message: None
    return poll.poll_urls(*args, **kwargs)


class UrlAssemblyTest(unittest.TestCase):
    def test_subproject_pom_builds_the_maven_path(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / SUBPROJECT_POM,
                pom_xml("org.podval.tools", "org.podval.tools.scala", "2.5.0"),
            )
            central = poll.urls_for(root, "publish", "v2.5.0")
            portal = poll.urls_for(root, "portal", "v2.5.0")
        self.assertEqual(
            central,
            [
                "https://repo1.maven.org/maven2/org/podval/tools/"
                "org.podval.tools.scala/2.5.0/org.podval.tools.scala-2.5.0.pom"
            ],
        )
        self.assertEqual(
            portal,
            [
                "https://plugins.gradle.org/m2/org/podval/tools/"
                "org.podval.tools.scala/2.5.0/org.podval.tools.scala-2.5.0.pom"
            ],
        )

    def test_portal_and_central_use_different_hosts(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / SUBPROJECT_POM,
                pom_xml("org.podval", "org.podval.xml", "0.10.0"),
            )
            central = poll.urls_for(root, "publish", "v0.10.0")
            portal = poll.urls_for(root, "portal", "v0.10.0")
        self.assertTrue(central[0].startswith("https://repo1.maven.org/maven2/"))
        self.assertTrue(portal[0].startswith("https://plugins.gradle.org/m2/"))
        self.assertNotIn("plugins.gradle.org", central[0])
        self.assertNotIn("repo1.maven.org", portal[0])
        self.assertTrue(central[0].endswith("/org/podval/org.podval.xml/0.10.0/org.podval.xml-0.10.0.pom"))
        self.assertTrue(portal[0].endswith("/org/podval/org.podval.xml/0.10.0/org.podval.xml-0.10.0.pom"))


class RefusalTest(unittest.TestCase):
    def test_empty_pom_list_fails_before_a_get(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "org.example.not-the-group"
            write(root / "pom-default.xml", pom_xml("org.example", "library", "1.2.3"))
            write(root / "lib/build/tmp/pom-default.xml", pom_xml("org.example", "library", "1.2.3"))
            write(
                root / "build/publications/maven/pom.xml",
                pom_xml("org.example", "library", "1.2.3"),
            )
            fetched: list[str] = []
            with self.assertRaises(poll.PollFailure) as caught:
                poll.poll_publications(
                    root,
                    "publish",
                    "v1.2.3",
                    fetch=lambda url: fetched.append(url) or "200",
                    sleep=lambda _seconds: self.fail("slept"),
                )
        self.assertEqual(fetched, [])
        self.assertIn("refusing before any GET", str(caught.exception))
        self.assertNotIn("org/example/not-the-group", str(caught.exception))
        self.assertNotIn("repo1.maven.org", str(caught.exception))

    def test_version_other_than_the_tag_fails_before_a_get(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / SUBPROJECT_POM, pom_xml("org.podval", "org.podval.xml", "2.5.1"))
            fetched: list[str] = []
            with self.assertRaises(poll.PollFailure) as caught:
                poll.poll_publications(
                    root,
                    "publish",
                    "v2.5.0",
                    fetch=lambda url: fetched.append(url) or "200",
                    sleep=lambda _seconds: self.fail("slept"),
                )
        self.assertEqual(fetched, [])
        self.assertIn("2.5.1", str(caught.exception))
        self.assertIn("2.5.0", str(caught.exception))
        self.assertIn("refusing before any GET", str(caught.exception))

    def test_directory_name_is_not_a_group_fallback(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "org.example.not-the-group"
            write(
                root / SUBPROJECT_POM,
                pom_xml(None, "library", "1.2.3"),
            )
            fetched: list[str] = []
            with self.assertRaises(poll.PollFailure) as caught:
                poll.poll_publications(
                    root,
                    "publish",
                    "v1.2.3",
                    fetch=lambda url: fetched.append(url) or "200",
                    sleep=lambda _seconds: self.fail("slept"),
                )
        message = str(caught.exception)
        self.assertEqual(fetched, [])
        self.assertIn("missing groupId", message)
        self.assertNotIn("org.example.not-the-group", message)
        self.assertNotIn("org/example/not-the-group", message)
        self.assertNotIn("com/wrong", message)
        self.assertNotIn("repo1.maven.org", message)


class PollLoopTest(unittest.TestCase):
    def test_portal_303_waits(self):
        url = poll.maven_url("portal", "org.podval.tools", "org.podval.tools.scala", "2.5.0")
        seen: list[str] = []
        sleeps: list[int] = []

        def fetch(target: str) -> str:
            seen.append(target)
            return "303" if len(seen) == 1 else "200"

        quiet([url], fetch, lambda seconds: sleeps.append(seconds))
        self.assertEqual(seen, [url, url])
        self.assertEqual(sleeps, [poll.SLEEP_SECONDS])
        self.assertIn("plugins.gradle.org", url)

    def test_central_404_waits(self):
        url = poll.maven_url("publish", "org.podval", "org.podval.xml", "0.10.0")
        seen: list[str] = []
        sleeps: list[int] = []

        def fetch(target: str) -> str:
            seen.append(target)
            return "404" if len(seen) == 1 else "200"

        quiet([url], fetch, lambda seconds: sleeps.append(seconds))
        self.assertEqual(seen, [url, url])
        self.assertEqual(sleeps, [poll.SLEEP_SECONDS])
        self.assertIn("repo1.maven.org", url)

    def test_all_200_does_not_sleep(self):
        urls = [
            poll.maven_url("publish", "org.podval", "org.podval.xml", "0.10.0"),
            poll.maven_url("publish", "org.podval.tools", "org.podval.tools.scala", "2.5.0"),
        ]
        seen: list[str] = []
        sleeps: list[int] = []
        summary: list[str] = []

        def fetch(target: str) -> int:
            seen.append(target)
            return 200

        quiet(
            urls,
            fetch,
            lambda seconds: sleeps.append(seconds),
            summary=lambda lines: summary.extend(lines),
        )
        self.assertEqual(sleeps, [])
        self.assertEqual(seen, urls)
        self.assertEqual(summary, [f"{urls[0]} 200", f"{urls[1]} 200"])

    def test_round_120_does_not_sleep(self):
        url = poll.maven_url("publish", "org.podval", "org.podval.xml", "0.10.0")
        seen: list[str] = []
        sleeps: list[int] = []
        summary: list[str] = []

        def fetch(target: str) -> str:
            seen.append(target)
            return "404"

        with self.assertRaises(poll.PollFailure) as caught:
            quiet(
                [url],
                fetch,
                lambda seconds: sleeps.append(seconds),
                summary=lambda lines: summary.extend(lines),
            )
        self.assertEqual(len(seen), poll.ROUNDS)
        self.assertEqual(sleeps, [poll.SLEEP_SECONDS] * (poll.ROUNDS - 1))
        self.assertIn(url, str(caught.exception))
        self.assertIn("404", str(caught.exception))
        self.assertEqual(summary, [f"{url} 404"])


class TaskListTest(unittest.TestCase):
    def test_first_token_of_a_described_pom_task(self):
        text = "\n".join(
            [
                "generatePomFileForMavenPublication - Generates the Maven POM file for publication 'maven'.",
                "generatePomFileForMavenPublication - Generates the Maven POM file for publication 'maven'.",
                "publish - Publishes all publications produced by this project.",
                "nmcpPublishDeployment - Publishes the deployment.",
                "generatePomFileForIgnoredPublication",
                "publisher:generatePomFileForLibraryPublication - Generates the Maven POM file for publication 'library'.",
                "publisher:generatePomFileForLibraryPublication - Generates the Maven POM file for publication 'library'.",
                "plugin:generatePomFileForLibraryPublication - Generates the Maven POM file for publication 'library'.",
                "publisher:publish - Publishes all publications produced by this project.",
                "publisher:generatePomFileForIgnoredPublication",
                "generatePomFileForPluginMavenPublication - Generates the Maven POM file for publication 'pluginMaven'.",
            ]
        )
        self.assertEqual(
            poll.publication_tasks(text),
            [
                "generatePomFileForMavenPublication",
                "publisher:generatePomFileForLibraryPublication",
                "plugin:generatePomFileForLibraryPublication",
                "generatePomFileForPluginMavenPublication",
            ],
        )

    def test_pom_gradle_args_do_not_publish(self):
        args = poll.pom_gradle_args(
            [
                "generatePomFileForMavenPublication",
                "publisher:generatePomFileForLibraryPublication",
                "generatePomFileForPluginMavenPublication",
            ]
        )
        self.assertEqual(
            args,
            [
                "--no-configuration-cache",
                "--console=plain",
                "generatePomFileForMavenPublication",
                "publisher:generatePomFileForLibraryPublication",
                "generatePomFileForPluginMavenPublication",
            ],
        )
        self.assertNotIn("-PnmcpDeploymentId", " ".join(args))
        for name in poll.FORBIDDEN_TASKS:
            self.assertNotIn(name, args)
        self.assertEqual(
            poll.tasks_gradle_args(),
            ["tasks", "--all", "--no-configuration-cache", "--console=plain"],
        )
        with self.assertRaises(poll.PollFailure):
            poll.pom_gradle_args([])
        with self.assertRaises(poll.PollFailure):
            poll.pom_gradle_args(["publisher:publish"])

    def test_curl_follows_a_bounded_number_of_redirects(self):
        command = poll.curl_command(
            "https://plugins.gradle.org/m2/org/podval/tools/org.podval.tools.scala/2.5.0/"
            "org.podval.tools.scala-2.5.0.pom"
        )
        self.assertEqual(command[0], "curl")
        self.assertIn("--location", command)
        self.assertEqual(command[command.index("--max-redirs") + 1], "2")
        self.assertEqual(command[command.index("--write-out") + 1], "%{http_code} %{url_effective}")
        self.assertEqual(command[command.index("--output") + 1], "/dev/null")
        self.assertIn("--silent", command)
        self.assertIn("--show-error", command)


PORTAL_MARKER = (
    "https://plugins.gradle.org/m2/com/gradle/plugin-publish/com.gradle.plugin-publish.gradle.plugin/"
    "1.3.1/com.gradle.plugin-publish.gradle.plugin-1.3.1.pom"
)
PORTAL_MAIN = (
    "https://plugins-artifacts.gradle.org/com.gradle.publish/plugin-publish-plugin/1.3.1/"
    "74c7b6436d4dafed9b41bcffdc73922bc1ae5b2d4b1a73ca9135cdc0ce61af05/plugin-publish-plugin-1.3.1.pom"
)
CENTRAL_FALLTHROUGH = (
    "https://repo.maven.apache.org/maven2/org/podval/conventions/org.podval.conventions/"
    "0.6.0/org.podval.conventions-0.6.0.pom"
)
CENTRAL = (
    "https://repo1.maven.org/maven2/org/podval/conventions/org.podval.conventions/"
    "0.6.0/org.podval.conventions-0.6.0.pom"
)


class ClassifyTest(unittest.TestCase):
    def test_every_polled_host_is_allowed(self):
        self.assertEqual(set(poll.ALLOWED_HOSTS), set(poll.HOSTS))
        for action, base in poll.HOSTS.items():
            self.assertIn(base.split("/")[2], poll.ALLOWED_HOSTS[action])

    def test_portal_marker_served_directly(self):
        self.assertEqual(poll.classify("portal", f"200 {PORTAL_MARKER}"), "200")

    def test_portal_main_artifact_redirected_to_the_artifacts_host(self):
        self.assertEqual(poll.classify("portal", f"200 {PORTAL_MAIN}"), "200")

    def test_portal_missing_pom_ends_at_central_404(self):
        self.assertEqual(poll.classify("portal", f"404 {CENTRAL_FALLTHROUGH}"), "404")

    def test_portal_fallthrough_to_central_200_is_not_success(self):
        # The Portal redirects a POM it lacks to Central, which has it.
        self.assertEqual(
            poll.classify("portal", f"200 {CENTRAL_FALLTHROUGH}"),
            "200@repo.maven.apache.org",
        )

    def test_portal_redirect_left_unfollowed_keeps_the_3xx_code(self):
        self.assertEqual(poll.classify("portal", f"303 {PORTAL_MARKER}"), "303")

    def test_central_200_and_404(self):
        self.assertEqual(poll.classify("publish", f"200 {CENTRAL}"), "200")
        self.assertEqual(poll.classify("publish", f"404 {CENTRAL}"), "404")

    def test_central_200_from_another_host_is_not_success(self):
        self.assertEqual(poll.classify("publish", f"200 {PORTAL_MARKER}"), "200@plugins.gradle.org")

    def test_empty_output_and_missing_url(self):
        self.assertEqual(poll.classify("portal", ""), "000")
        self.assertEqual(poll.classify("portal", "  \n"), "000")
        self.assertEqual(poll.classify("portal", "200"), "200@unknown")

    def test_curl_status_classifies_curl_output(self):
        completed = subprocess.CompletedProcess([], 0, stdout=f"200 {PORTAL_MAIN}", stderr="")
        with mock.patch.object(poll.subprocess, "run", return_value=completed) as run:
            self.assertEqual(poll.curl_status("portal", PORTAL_MARKER), "200")
        self.assertEqual(run.call_args.args[0], poll.curl_command(PORTAL_MARKER))

    def test_curl_status_is_000_when_curl_cannot_run(self):
        with mock.patch.object(poll.subprocess, "run", side_effect=OSError):
            self.assertEqual(poll.curl_status("portal", PORTAL_MARKER), "000")


class WorkflowTest(unittest.TestCase):
    def test_publish_library_polls_after_publish_and_portal(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn(
            "timeout-minutes: ${{ (inputs.action == 'publish' || inputs.action == 'portal') && 180 || 30 }}",
            text,
        )
        self.assertIn("timeout-minutes: 15", text)
        self.assertNotIn("timeout-minutes: 30", text)
        self.assertNotIn("on its way to Maven Central", text)
        self.assertNotIn("repo1 is the check", text)
        self.assertIn("This upload is not a release.", text)
        self.assertIn("publishPlugins finished", text)
        self.assertLess(text.index("nmcpPublishDeployment"), text.index("publish_poll.py"))
        self.assertLess(text.index("publishPlugins"), text.index("publish_poll.py"))
        self.assertIn("if: inputs.action == 'publish' || inputs.action == 'portal'", text)
        self.assertNotIn("${{ github.workflow_sha }}", text)
        self.assertIn("uses: $/.github/actions/checkout-workflow-tools", text)
        self.assertIn("sha: ${{ job.workflow_sha }}", text)
        poll_step = text.split("- name: Poll published POMs", 1)[1]
        self.assertNotIn("secrets", poll_step)
        self.assertNotIn("ORG_GRADLE_PROJECT", poll_step)
        self.assertNotIn("GRADLE_PUBLISH", poll_step)
        self.assertNotIn("nmcpPublishDeployment", poll_step)
        self.assertNotIn("-PnmcpDeploymentId", poll_step)
        self.assertIn(
            'python3 "$RUNNER_TEMP/podval-gradle-workflow/.github/workflows/publish_poll.py"',
            poll_step,
        )
        self.assertIn('--root "$GITHUB_WORKSPACE"', poll_step)
        action = (
            Path(__file__).resolve().parents[1] / "actions" / "checkout-workflow-tools" / "action.yml"
        ).read_text(encoding="utf-8")
        for line in (
            'tool="$RUNNER_TEMP/podval-gradle-workflow"',
            'git init "$tool"',
            'git -C "$tool" remote add origin https://github.com/dubinsky/podval-gradle.git',
            'git -C "$tool" fetch --depth 1 origin "$SHA"',
            'git -C "$tool" checkout --detach FETCH_HEAD',
            'tool checkout is not job.workflow_sha',
        ):
            self.assertIn(line, action)
        self.assertNotIn("python3 .github/workflows/publish_poll.py", text)

    def test_check_runs_the_unit_test_next_to_dependency_updates(self):
        ci = CI.read_text(encoding="utf-8")
        self.assertNotIn("name: Scripts", ci)
        self.assertIn("uses: ./.github/workflows/ci.yml", ci)
        gradle = Path(__file__).resolve().parents[2].joinpath("build.gradle").read_text(encoding="utf-8")
        self.assertIn("python3', '.github/workflows/dependency_updates_test.py'", gradle)
        self.assertIn("python3', '.github/workflows/publish_poll_test.py'", gradle)
        self.assertLess(
            gradle.index("dependency_updates_test.py"),
            gradle.index("publish_poll_test.py"),
        )


if __name__ == "__main__":
    unittest.main()
