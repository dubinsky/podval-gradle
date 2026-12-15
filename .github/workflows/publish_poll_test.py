import tempfile
import unittest
from pathlib import Path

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

    def test_curl_does_not_follow_redirects(self):
        command = poll.curl_command(
            "https://plugins.gradle.org/m2/org/podval/tools/org.podval.tools.scala/2.5.0/"
            "org.podval.tools.scala-2.5.0.pom"
        )
        self.assertEqual(command[0], "curl")
        self.assertNotIn("-L", command)
        self.assertNotIn("--location", command)
        self.assertEqual(command[command.index("--max-redirs") + 1], "0")
        self.assertEqual(command[command.index("--write-out") + 1], "%{http_code}")
        self.assertEqual(command[command.index("--output") + 1], "/dev/null")
        self.assertIn("--silent", command)
        self.assertIn("--show-error", command)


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
        self.assertIn("SHA: ${{ job.workflow_sha }}", text)
        poll_step = text.split("- name: Poll published POMs", 1)[1]
        self.assertNotIn("secrets", poll_step)
        self.assertNotIn("ORG_GRADLE_PROJECT", poll_step)
        self.assertNotIn("GRADLE_PUBLISH", poll_step)
        self.assertNotIn("nmcpPublishDeployment", poll_step)
        self.assertNotIn("-PnmcpDeploymentId", poll_step)
        for line in (
            'tool="$RUNNER_TEMP/podval-gradle-workflow"',
            'git init "$tool"',
            "git -C \"$tool\" remote add origin https://github.com/dubinsky/podval-gradle.git",
            'git -C "$tool" fetch --depth 1 origin "$SHA"',
            'git -C "$tool" checkout --detach FETCH_HEAD',
            'tool checkout is not job.workflow_sha',
            'python3 "$tool/.github/workflows/publish_poll.py"',
            '--root "$GITHUB_WORKSPACE"',
        ):
            self.assertIn(line, poll_step)
        self.assertNotIn("python3 .github/workflows/publish_poll.py", text)

    def test_ci_runs_the_unit_test_next_to_dependency_updates(self):
        text = CI.read_text(encoding="utf-8")
        dependency = _step(text, "Test dependency updates")
        published = _step(text, "Test publish poll")
        directory = "working-directory: ${{ steps.composites.outputs.working-directory }}"
        self.assertIn(directory, dependency)
        self.assertIn(directory, published)
        self.assertIn("python3 .github/workflows/publish_poll_test.py", published)
        self.assertLess(text.index("dependency_updates_test.py"), text.index("publish_poll_test.py"))


def _step(text: str, name: str) -> str:
    marker = f"- name: {name}\n"
    start = text.index(marker)
    rest = text[start + len(marker) :]
    next_step = rest.find("\n      - name:")
    if next_step == -1:
        return rest
    return rest[:next_step]


if __name__ == "__main__":
    unittest.main()
