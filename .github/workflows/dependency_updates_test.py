import base64
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

import dependency_updates as du


WORKFLOW = Path(__file__).resolve().parent / "dependency-updates.yml"
CHECK = Path(__file__).resolve().parent / "dependency-updates-check.yml"
SHA = "abcdef1234567890abcdef1234567890abcdef12"


def extract_run(workflow: str, step_name: str) -> str:
    lines = workflow.splitlines()
    marker = f"- name: {step_name}"
    start = None
    for index, line in enumerate(lines):
        if line.strip() == marker:
            start = index
            break
    if start is None:
        raise AssertionError(f"missing step {step_name}")
    run_index = None
    run_indent = 0
    for index in range(start + 1, len(lines)):
        stripped = lines[index].lstrip()
        if stripped.startswith("- name:"):
            break
        if stripped == "run: |":
            run_index = index
            run_indent = len(lines[index]) - len(stripped)
            break
    if run_index is None:
        raise AssertionError(f"missing run block for {step_name}")
    body: list[str] = []
    for line in lines[run_index + 1 :]:
        if line.strip() == "":
            body.append("")
            continue
        indent = len(line) - len(line.lstrip(" "))
        if indent <= run_indent:
            break
        body.append(line[run_indent + 2 :])
    return "\n".join(body) + "\n"


def report_row(group, name, version, release=None, milestone=None, **extra):
    available = {"release": release, "milestone": milestone}
    available.update(extra)
    return {
        "group": group,
        "name": name,
        "version": version,
        "available": available,
    }


def dependency_report(*rows, gradle=None, count=None):
    body = {
        "outdated": {
            "count": len(rows) if count is None else count,
            "dependencies": list(rows),
        }
    }
    if gradle is not None:
        body["gradle"] = gradle
    return body


def write(path: Path, text: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8")


class ChosenTest(unittest.TestCase):
    def test_release_else_milestone_including_r_version(self):
        self.assertEqual(
            du.chosen({"available": {"release": "2.0.0", "milestone": "3.0.0"}}),
            "2.0.0",
        )
        self.assertEqual(
            du.chosen({"available": {"release": None, "milestone": "3.0.0-r"}}),
            "3.0.0-r",
        )
        self.assertEqual(
            du.chosen({"available": {"release": "", "milestone": "3.0.0"}}),
            "3.0.0",
        )
        self.assertEqual(
            du.chosen({"available": {"release": "8.0.0.202612020050-r", "milestone": "1.0.0"}}),
            "8.0.0.202612020050-r",
        )
        self.assertIsNone(
            du.chosen({"available": {"preRelease": "1.0.0-beta", "integration": "9.0.0"}})
        )
        self.assertIsNone(du.PIN_VERSION_RE.fullmatch("8.0.0.202612020050-r"))

    def test_pin_sentence_does_not_accept_r_version(self):
        row = report_row(
            "org.podval.conventions",
            "org.podval.conventions.gradle.plugin",
            "0.6.0",
            release="8.0.0.202612020050-r",
        )
        self.assertEqual(du.chosen(row), "8.0.0.202612020050-r")
        self.assertIsNone(du.workflow_pin_version(dependency_report(row)))
        dotted = report_row(
            "org.podval.conventions.settings",
            "org.podval.conventions.settings.gradle.plugin",
            "0.6.0",
            release="0.7.0",
        )
        self.assertEqual(du.workflow_pin_version(dependency_report(dotted)), "0.7.0")

    def test_r_version_is_applied(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "build.gradle",
                "\n".join(
                    [
                        "// stays at org.eclipse.jgit:org.eclipse.jgit:7.0.0.2024-r",
                        "implementation 'org.eclipse.jgit:org.eclipse.jgit:7.0.0.2024-r'",
                        "/* org.eclipse.jgit:org.eclipse.jgit:7.0.0.2024-r */",
                        "",
                    ]
                ),
            )
            write(root / "CHANGELOG.md", "## [Unreleased]\n- already\n")
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row(
                        "org.eclipse.jgit",
                        "org.eclipse.jgit",
                        "7.0.0.2024-r",
                        release="8.0.0.202612020050-r",
                    )
                ),
                "example/example",
            )
            text = (root / "build.gradle").read_text(encoding="utf-8")
            self.assertEqual(result.applied[0]["chosen"], "8.0.0.202612020050-r")
            self.assertIn(
                "implementation 'org.eclipse.jgit:org.eclipse.jgit:8.0.0.202612020050-r'",
                text,
            )
            self.assertIn("stays at org.eclipse.jgit:org.eclipse.jgit:7.0.0.2024-r", text)
            self.assertIn("/* org.eclipse.jgit:org.eclipse.jgit:7.0.0.2024-r */", text)
            changelog = (root / "CHANGELOG.md").read_text(encoding="utf-8")
            self.assertEqual(changelog.count(du.SUBJECT), 1)
            self.assertTrue(changelog.splitlines()[1] == du.SUBJECT)


class NotAppliedTest(unittest.TestCase):
    def test_no_release_or_milestone_is_not_applied(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / "build.gradle", "implementation 'com.example:lib:1.0.0'\n")
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row(
                        "com.example",
                        "lib",
                        "1.0.0",
                        preRelease="1.1.0-beta",
                        integration="1.2.0",
                    )
                ),
                "example/example",
            )
            self.assertEqual(result.not_applied[0]["reason"], "no release or milestone")
            self.assertEqual(result.outcome, "none-applied")
            self.assertIn("1.0.0", (root / "build.gradle").read_text(encoding="utf-8"))

    def test_scala_version_property_is_not_on_one_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / "gradle.properties", "scalaVersion=3.10.1\n")
            write(root / "build.gradle", "plugins { id 'scala' }\n")
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row("org.scala-lang", "scala3-library_3", "3.10.1", release="3.10.2")
                ),
                "example/example",
            )
            self.assertEqual(result.not_applied[0]["reason"], "not on one line")
            self.assertEqual((root / "gradle.properties").read_text(encoding="utf-8"), "scalaVersion=3.10.1\n")
            self.assertEqual(result.outcome, "none-applied")

    def test_variable_targets_disagree(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "configure.gradle",
                "\n".join(
                    [
                        "String flexMarkVersion = '0.64.8'",
                        "dependencies {",
                        '  implementation "com.vladsch.flexmark:flexmark:$flexMarkVersion"',
                        '  implementation "com.vladsch.flexmark:flexmark-ext-tables:$flexMarkVersion"',
                        "}",
                        "",
                    ]
                ),
            )
            original = (root / "configure.gradle").read_text(encoding="utf-8")
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row("com.vladsch.flexmark", "flexmark", "0.64.8", release="0.64.9"),
                    report_row(
                        "com.vladsch.flexmark",
                        "flexmark-ext-tables",
                        "0.64.8",
                        release="0.65.0",
                    ),
                ),
                "example/example",
            )
            reasons = {row["name"]: row["reason"] for row in result.not_applied}
            self.assertEqual(
                reasons,
                {
                    "flexmark": "variable targets disagree",
                    "flexmark-ext-tables": "variable targets disagree",
                },
            )
            self.assertEqual((root / "configure.gradle").read_text(encoding="utf-8"), original)
            self.assertFalse(result.applied)

    def test_variable_targets_agree_once(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "build.gradle",
                "\n".join(
                    [
                        "final String catsVersion = '2.13.0'",
                        "dependencies {",
                        '  testImplementation "org.typelevel:cats-core_3:$catsVersion"',
                        '  testImplementation "org.typelevel:cats-laws_3:${catsVersion}"',
                        "}",
                        "",
                    ]
                ),
            )
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row("org.typelevel", "cats-core_3", "2.13.0", release="2.14.0"),
                    report_row("org.typelevel", "cats-laws_3", "2.13.0", milestone="2.14.0"),
                ),
                "example/example",
            )
            self.assertEqual(len(result.applied), 2)
            text = (root / "build.gradle").read_text(encoding="utf-8")
            self.assertIn("final String catsVersion = '2.14.0'", text)
            self.assertEqual(text.count("2.14.0"), 1)
            self.assertIn("$catsVersion", text)

    def test_ambiguous_version_literal(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(root / "gradle.properties", "version_foo = 1.2.3\n")
            write(root / "build.gradle", 'implementation "com.example:foo:$version_foo"\n')
            write(root / du.VERSIONS_WRITER, "object VersionsWriter\n")
            write(
                root / "src/main/scala/Sample.scala",
                "\n".join(
                    [
                        "object Alpha:",
                        '  versionDefault = Version("1.2.3")',
                        "object Beta:",
                        '  versionDefault = Version("1.2.3")',
                        "",
                    ]
                ),
            )
            original = (root / "src/main/scala/Sample.scala").read_text(encoding="utf-8")
            result = du.apply_edits(
                root,
                dependency_report(report_row("com.example", "foo", "1.2.3", release="1.2.4")),
                "dubinsky/scalajs-gradle",
            )
            self.assertEqual(result.not_applied[0]["reason"], "ambiguous Version literal")
            self.assertEqual((root / "src/main/scala/Sample.scala").read_text(encoding="utf-8"), original)

    def test_restore_settings_plugin_when_include_build_omits_the_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "settings.gradle",
                "plugins {\n  id 'org.podval.conventions.settings' version '0.6.0'\n}\n",
            )
            report = {
                "count": 1,
                "current": {"dependencies": []},
                "outdated": {"count": 0, "dependencies": []},
            }
            line = du.restore_settings_plugin(report, root, latest="0.7.0")
            self.assertEqual(
                line,
                " - org.podval.conventions.settings:org.podval.conventions.settings.gradle.plugin [0.6.0 -> 0.7.0]\n",
            )
            self.assertEqual(report["outdated"]["count"], 1)
            self.assertEqual(report["outdated"]["dependencies"][0]["available"]["release"], "0.7.0")
            result = du.apply_edits(root, report, "example/example")
            text = (root / "settings.gradle").read_text(encoding="utf-8")
            self.assertIn("version '0.7.0'", text)
            self.assertEqual(result.applied[0]["chosen"], "0.7.0")

    def test_restore_settings_plugin_keeps_a_current_pin(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "settings.gradle",
                'plugins {\n  id "org.podval.conventions.settings" version "0.6.0"\n}\n',
            )
            report = {"count": 0, "current": {"dependencies": []}, "outdated": {"count": 0, "dependencies": []}}
            line = du.restore_settings_plugin(report, root, latest="0.6.0")
            self.assertEqual(
                line,
                " - org.podval.conventions.settings:org.podval.conventions.settings.gradle.plugin:0.6.0\n",
            )
            self.assertEqual(report["outdated"]["count"], 0)
            self.assertEqual(report["current"]["dependencies"][0]["version"], "0.6.0")

    def test_restore_settings_plugin_leaves_an_existing_marker(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "settings.gradle",
                "plugins {\n  id 'org.podval.conventions.settings' version '0.6.0'\n}\n",
            )
            report = dependency_report(
                report_row(
                    "org.podval.conventions.settings",
                    "org.podval.conventions.settings.gradle.plugin",
                    "0.6.0",
                    release="0.7.0",
                )
            )
            self.assertIsNone(du.restore_settings_plugin(report, root, latest="0.8.0"))
            self.assertEqual(len(report["outdated"]["dependencies"]), 1)

    def test_plugin_id_line(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "settings.gradle",
                "\n".join(
                    [
                        "plugins {",
                        "  id 'org.podval.conventions'",
                        "  id 'org.podval.conventions.settings' version '0.6.0'",
                        "}",
                        "",
                    ]
                ),
            )
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row(
                        "org.podval.conventions.settings",
                        "org.podval.conventions.settings.gradle.plugin",
                        "0.6.0",
                        release="0.7.0",
                    )
                ),
                "example/example",
            )
            text = (root / "settings.gradle").read_text(encoding="utf-8")
            self.assertIn("id 'org.podval.conventions.settings' version '0.7.0'", text)
            self.assertIn("id 'org.podval.conventions'\n", text)
            self.assertEqual(result.applied[0]["chosen"], "0.7.0")


class ScalaJsTest(unittest.TestCase):
    def _tree(self, root: Path) -> None:
        write(root / "gradle.properties", "version_scala = 3.10.1\nversion_node = 26.13.1\n")
        write(
            root / "build.gradle",
            "\n".join(
                [
                    "scala.scalaVersion = version_scala",
                    "dependencies {",
                    '  compileOnly "org.example:node:$version_node"',
                    "}",
                    "",
                ]
            ),
        )
        write(
            root / du.VERSIONS_WRITER,
            "\n".join(
                [
                    "object VersionsWriter:",
                    '  private val gradleVersion: Version = Version("9.9.4")',
                    '  private val pluginVersion: Version = Version("2.4.0")',
                    "",
                ]
            ),
        )
        write(
            root / "src/main/scala/org/podval/tools/build/ScalaBinaryVersion.scala",
            "\n".join(
                [
                    "object ScalaBinaryVersion:",
                    "  case object Scala3WithScala3Library extends Scala3(",
                    '    versionDefault = Version("3.10.1")',
                    "  )",
                    "  case object Scala3WithScala2Library extends Scala3(",
                    '    versionDefault = Version("3.7.4")',
                    "  )",
                    "  case object Scala2_13 extends Scala2(",
                    '    versionDefault = Version("2.13.18")',
                    "  )",
                    "  case object Scala2_12 extends Scala2(",
                    '    versionDefault = Version("2.12.21")',
                    "  )",
                    "",
                ]
            ),
        )
        write(
            root / "src/main/scala/org/podval/tools/node/NodeInstaller.scala",
            'object NodeInstaller:\n  override def versionDefault: Version = Version("26.13.1")\n',
        )

    def test_version_scala_matches_only_scala3_library_3(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._tree(root)
            result = du.apply_edits(
                root,
                dependency_report(
                    report_row("org.scala-lang", "scala3-library_3", "3.10.1", release="3.10.2"),
                    report_row("org.scala-lang", "scala3-library", "3.10.1", release="3.10.9"),
                    report_row("org.scala-lang", "scala-library", "2.13.18", release="2.13.19"),
                    report_row("org.example", "node", "26.13.1", release="26.14.0"),
                ),
                "dubinsky/scalajs-gradle",
            )
            scala = (
                root / "src/main/scala/org/podval/tools/build/ScalaBinaryVersion.scala"
            ).read_text(encoding="utf-8")
            self.assertIn('versionDefault = Version("3.10.2")', scala)
            self.assertIn('versionDefault = Version("3.7.4")', scala)
            self.assertIn('versionDefault = Version("2.13.18")', scala)
            self.assertIn('versionDefault = Version("2.12.21")', scala)
            self.assertNotIn("3.10.9", scala)
            self.assertNotIn("2.13.19", scala)
            node = (root / "src/main/scala/org/podval/tools/node/NodeInstaller.scala").read_text(
                encoding="utf-8"
            )
            self.assertIn('Version("26.13.1")', node)
            self.assertNotIn("26.14.0", node)
            reasons = {row["name"]: row["reason"] for row in result.not_applied}
            self.assertEqual(reasons["scala3-library"], "not on one line")
            self.assertEqual(reasons["scala-library"], "not on one line")
            self.assertEqual(reasons["node"], "not on one line")
            self.assertEqual(result.applied[0]["name"], "scala3-library_3")
            self.assertTrue(result.scala_script)
            self.assertTrue(result.needs_write_versions)
            body = du.render_pr_body(result.as_json())
            self.assertIn(du.SCALA_SCRIPT_SENTENCE, body)
            self.assertIn("Scala versions", body)

    def test_gradle_version_literal_not_plugin_version(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            self._tree(root)
            result = du.apply_edits(
                root,
                dependency_report(
                    gradle={
                        "running": {"version": "9.9.4"},
                        "current": {
                            "version": "9.9.5",
                            "isUpdateAvailable": True,
                            "isFailure": False,
                        },
                    },
                    count=0,
                ),
                "dubinsky/scalajs-gradle",
            )
            text = (root / du.VERSIONS_WRITER).read_text(encoding="utf-8")
            self.assertIn('private val gradleVersion: Version = Version("9.9.5")', text)
            self.assertIn('private val pluginVersion: Version = Version("2.4.0")', text)
            self.assertTrue(result.needs_write_versions)
            self.assertEqual(result.gradle_to, "9.9.5")
            self.assertFalse(result.scala_script)


class XmlReadmeTest(unittest.TestCase):
    def test_adapter_lines_follow_changed_variables_only(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            write(
                root / "build.gradle",
                "\n".join(
                    [
                        "String zioBlocksVersion = '0.0.58'",
                        "String scalaXmlVersion = '2.5.0'",
                        "String scalaTagsVersion = '0.13.1'",
                        "String tagsoupVersion = '1.2.1'",
                        "dependencies {",
                        '  api "dev.zio:zio-blocks-schema_3:$zioBlocksVersion"',
                        '  compileOnly "org.scala-lang.modules:scala-xml_3:$scalaXmlVersion"',
                        "}",
                        "",
                    ]
                ),
            )
            write(
                root / "README.adoc",
                "\n".join(
                    [
                        "org.podval:org.podval.xml:0.1.0",
                        "----",
                        'implementation "dev.zio:zio-blocks-schema-xml_3:0.0.56"',
                        'implementation "dev.zio:zio-blocks-html_3:0.0.56"',
                        "implementation 'org.scala-lang.modules:scala-xml_3:2.5.0'",
                        "implementation 'com.lihaoyi:scalatags_3:0.13.1'",
                        "implementation 'org.ccil.cowan.tagsoup:tagsoup:1.2.1'",
                        "----",
                        "",
                    ]
                ),
            )
            du.apply_edits(
                root,
                dependency_report(
                    report_row("dev.zio", "zio-blocks-schema_3", "0.0.58", release="0.0.59"),
                    report_row(
                        "org.scala-lang.modules",
                        "scala-xml_3",
                        "2.5.0",
                        release="2.5.1",
                    ),
                ),
                "dubinsky/xml",
            )
            readme = (root / "README.adoc").read_text(encoding="utf-8")
            self.assertIn("zio-blocks-schema-xml_3:0.0.59", readme)
            self.assertIn("zio-blocks-html_3:0.0.59", readme)
            self.assertIn("scala-xml_3:2.5.1", readme)
            self.assertIn("scalatags_3:0.13.1", readme)
            self.assertIn("tagsoup:1.2.1", readme)
            self.assertIn("org.podval:org.podval.xml:0.1.0", readme)
            diff = "\n".join(
                [
                    "--- a/README.adoc",
                    "+++ b/README.adoc",
                    "@@",
                    '-implementation "dev.zio:zio-blocks-schema-xml_3:0.0.56"',
                    '+implementation "dev.zio:zio-blocks-schema-xml_3:0.0.59"',
                    '-implementation "dev.zio:zio-blocks-html_3:0.0.56"',
                    '+implementation "dev.zio:zio-blocks-html_3:0.0.59"',
                    "-implementation 'org.scala-lang.modules:scala-xml_3:2.5.0'",
                    "+implementation 'org.scala-lang.modules:scala-xml_3:2.5.1'",
                ]
            )
            self.assertTrue(du.xml_readme_diff_ok(diff))
            self.assertTrue(du.path_allowed("dubinsky/xml", "README.adoc", diff, []))
            self.assertFalse(
                du.path_allowed(
                    "dubinsky/xml",
                    "README.adoc",
                    diff + "\n-org.podval:org.podval.xml:0.1.0\n+org.podval:org.podval.xml:0.2.0\n",
                    [],
                )
            )


class PlanTest(unittest.TestCase):
    def test_allowlist_empty_opens_no_pull_request_and_keeps_issue(self):
        idle = du.plan_idle(report_clean=False, open_pr_count=1)
        self.assertFalse(idle.create_pr)
        self.assertFalse(idle.push)
        self.assertFalse(idle.close_issue)
        self.assertTrue(idle.close_pr)
        absent = du.plan_idle(report_clean=False, open_pr_count=0)
        self.assertFalse(absent.create_pr)
        self.assertFalse(absent.close_issue)
        clean = du.plan_idle(report_clean=True, open_pr_count=1)
        self.assertTrue(clean.close_issue)
        self.assertFalse(clean.create_pr)

    def test_tree_equal_skips_push_and_edits_pull_request(self):
        self.assertTrue(du.trees_match(1, SHA, True, "tree", "tree"))
        plan = du.plan_after_commit(1, SHA, True, "tree", "tree")
        self.assertTrue(plan.skip_push)
        self.assertIsNone(plan.push_argv)
        self.assertEqual(plan.pr_action, "edit")
        self.assertIsNone(plan.error)
        edit = du.gh_edit_argv("/tmp/pr-body.md")
        self.assertEqual(edit[3], "dependency-updates")

    def test_failed_fetch_is_not_a_tree_match(self):
        self.assertFalse(du.trees_match(1, SHA, False, "tree", "tree"))
        self.assertFalse(du.trees_match(1, SHA, False, None, "tree"))
        self.assertFalse(du.trees_match(1, "", True, "tree", "tree"))
        plan = du.plan_after_commit(1, SHA, False, "tree", "tree")
        self.assertFalse(plan.skip_push)
        self.assertEqual(plan.pr_action, "edit")
        self.assertIn(f"--force-with-lease=refs/heads/dependency-updates:{SHA}", plan.push_argv)

    def test_force_with_lease_uses_fetched_sha(self):
        argv = du.push_command(SHA)
        self.assertIn(f"--force-with-lease=refs/heads/dependency-updates:{SHA}", argv)
        self.assertEqual(argv[-1], "HEAD:refs/heads/dependency-updates")
        plain = du.push_command("")
        self.assertEqual(plain, ["git", "push", "origin", "HEAD:refs/heads/dependency-updates"])
        self.assertFalse(any(arg.startswith("--force") for arg in plain))
        self.assertEqual(
            du.generated_extra(
                {"build.gradle": "a", "gradle.properties": "old", "README.adoc": "r"},
                {
                    "build.gradle": "b",
                    "gradle.properties": "new",
                    "README.adoc": "r",
                    "notes.md": "n",
                },
            ),
            ["build.gradle", "notes.md"],
        )
        self.assertEqual(du.gradle_running_version({"gradle": {"running": {"version": "9.9.4"}}}), "9.9.4")
        self.assertEqual(du.gradle_running_version({}), "")
        absent = du.plan_after_commit(0, "", False, None, "head")
        self.assertEqual(absent.pr_action, "create")
        self.assertEqual(absent.push_argv, tuple(plain))

    def test_gh_argv_names_master_base_and_dependency_updates_head(self):
        create = du.gh_create_argv("/tmp/pr-body.md")
        self.assertEqual(create[create.index("--base") + 1], "master")
        self.assertEqual(create[create.index("--head") + 1], "dependency-updates")
        self.assertEqual(create[create.index("--title") + 1], du.SUBJECT)
        edit = du.gh_edit_argv("/tmp/pr-body.md")
        self.assertEqual(edit[:4], ["gh", "pr", "edit", "dependency-updates"])
        close = du.gh_close_argv()
        self.assertEqual(close, ["gh", "pr", "close", "dependency-updates"])
        self.assertNotIn("--delete-branch", close)
        self.assertNotIn("--delete-branch", edit)
        self.assertNotIn("--delete-branch", create)
        for argv in du.git_identity_commands():
            self.assertNotIn("--global", argv)
            self.assertIn("github-actions[bot]", argv[3] if "user.name" in argv else argv[3])
        self.assertEqual(du.git_identity_commands()[1][3], du.BOT_EMAIL)

    def test_push_refuses_master_and_non_sha(self):
        with self.assertRaises(SystemExit):
            du.assert_safe_push("refs/heads/master")
        with self.assertRaises(SystemExit):
            du.assert_safe_push("main")
        du.assert_safe_push("refs/heads/dependency-updates")
        with self.assertRaises(SystemExit):
            du.push_command("not a sha")
        source = Path(du.__file__).read_text(encoding="utf-8")
        self.assertNotIn("pr merge", source)
        self.assertNotIn("pr review", source)
        self.assertNotIn("--delete-branch", source)

    def test_allowlist_rejects_unexpected_scala_diff(self):
        selections = [{"path": "src/main/scala/A.scala", "old": "1.0.0", "new": "1.0.1"}]
        good = "\n".join(
            [
                "--- a/src/main/scala/A.scala",
                "+++ b/src/main/scala/A.scala",
                '-  versionDefault = Version("1.0.0")',
                '+  versionDefault = Version("1.0.1")',
            ]
        )
        bad = good + '\n-  other = "1.0.0"\n+  other = "nope"\n'
        self.assertTrue(
            du.path_allowed("dubinsky/scalajs-gradle", "src/main/scala/A.scala", good, selections)
        )
        self.assertFalse(
            du.path_allowed("dubinsky/scalajs-gradle", "src/main/scala/A.scala", bad, selections)
        )
        self.assertFalse(du.path_allowed("example/example", "src/main/scala/A.scala", good, selections))
        self.assertTrue(du.path_allowed("example/example", "gradlew", "", []))
        self.assertFalse(du.path_allowed("example/example", "src/Evil.scala", good, selections))


class IssueBodyTest(unittest.TestCase):
    def test_existing_sections_stay(self):
        body = du.render_issue_body(
            outdated=2,
            pin_version="0.7.0",
            gradle_update=True,
            gradle_version="9.9.4",
            report_text="report-line\n",
            pr_number=12,
            not_applied=[
                {"group": "g", "name": "n", "current": "1", "reason": "not on one line"}
            ],
            job_error=None,
        )
        self.assertIn("Outdated dependencies: **2**", body)
        self.assertIn(
            "The workflow pin is the commit of tag `v0.7.0` on `dubinsky/podval-gradle`.",
            body,
        )
        self.assertIn("Gradle current channel: **9.9.4** is available.", body)
        self.assertIn("<details><summary>Full report</summary>", body)
        self.assertIn("report-line", body)
        self.assertIn("Pull request: #12", body)
        self.assertIn("`g:n` `1` — not on one line", body)
        self.assertIn(du.ISSUE_FOOTER, body)
        quiet = du.render_issue_body(
            outdated=0,
            pin_version=None,
            gradle_update=False,
            gradle_version="",
            report_text="x\n",
            pr_number=None,
            not_applied=[],
            job_error=None,
        )
        self.assertIn("Gradle current channel: no update.", quiet)
        self.assertNotIn("Pull request:", quiet)


class WorkflowFileTest(unittest.TestCase):
    def test_tool_checkout_uses_workflow_sha_and_not_clone_branch(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("SHA: ${{ job.workflow_sha }}", text)
        self.assertNotIn("github.workflow_sha", text)
        self.assertNotIn("github.job_workflow_sha", text)
        self.assertNotIn("git clone -b", text)
        self.assertNotIn("git clone", text)
        for line in (
            'git init "$tool"',
            'git -C "$tool" remote add origin https://github.com/dubinsky/podval-gradle.git',
            'git -C "$tool" fetch --depth 1 origin "$SHA"',
            'git -C "$tool" checkout --detach FETCH_HEAD',
        ):
            self.assertIn(line, text)
        self.assertIn("timeout-minutes: 45", text)
        self.assertIn("uses: $/.github/actions/composite-checkout", text)
        self.assertIn("mode: weekly", text)
        self.assertIn("id: composites", text)
        self.assertEqual(
            text.count("working-directory: ${{ steps.composites.outputs.working-directory }}"),
            3,
        )
        self.assertNotIn("ref: master", text)
        self.assertNotIn("persist-credentials: true", text)
        self.assertIn("git switch -C master", text)
        self.assertIn("http.https://github.com/.extraheader", text)
        self.assertIn('--root "$PWD"', text)
        self.assertNotIn('--root "$GITHUB_WORKSPACE"', text)
        self.assertIn("java-version:", text)
        self.assertIn('default: "25"', text)
        self.assertIn("java-version: ${{ inputs.java-version }}", text)
        self.assertNotIn("--revision", text)
        self.assertNotIn("gh pr merge", text)
        self.assertNotIn("--delete-branch", text)
        self.assertNotIn("not running it", text)
        self.assertIn('fail "writeVersions task is absent"', text)
        self.assertEqual(text.count("python3 -c"), 2)
        self.assertIn("x-access-token:", text)
        self.assertIn("fail() {", text)
        self.assertIn('snapshot \\', text)
        for key in ("contents: write", "pull-requests: write", "issues: write"):
            self.assertIn(key, text)
        check = CHECK.read_text(encoding="utf-8")
        self.assertNotIn("contents: read", check)
        for key in ("contents: write", "pull-requests: write", "issues: write"):
            self.assertGreaterEqual(check.count(key), 2)

    def test_prepare_caller_checkout_uses_master_and_keeps_the_token_off_the_log(self):
        script = extract_run(WORKFLOW.read_text(encoding="utf-8"), "Prepare the caller checkout")
        token = "test-token-value"
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            subprocess.run(["git", "init"], cwd=root, check=True, capture_output=True)
            subprocess.run(
                ["git", "config", "user.name", "test"],
                cwd=root,
                check=True,
                capture_output=True,
            )
            subprocess.run(
                ["git", "config", "user.email", "test@example.com"],
                cwd=root,
                check=True,
                capture_output=True,
            )
            (root / "README").write_text("x\n", encoding="utf-8")
            subprocess.run(["git", "add", "README"], cwd=root, check=True, capture_output=True)
            subprocess.run(
                ["git", "commit", "-m", "init"],
                cwd=root,
                check=True,
                capture_output=True,
            )
            subprocess.run(
                ["git", "checkout", "--detach", "HEAD"],
                cwd=root,
                check=True,
                capture_output=True,
            )
            env = os.environ.copy()
            env["GITHUB_TOKEN"] = token
            result = subprocess.run(
                ["bash", "-c", script],
                cwd=root,
                env=env,
                text=True,
                capture_output=True,
                check=False,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertNotIn(token, result.stdout)
            self.assertNotIn(token, result.stderr)
            branch = subprocess.run(
                ["git", "rev-parse", "--abbrev-ref", "HEAD"],
                cwd=root,
                check=True,
                text=True,
                capture_output=True,
            )
            self.assertEqual(branch.stdout.strip(), "master")
            header = subprocess.run(
                ["git", "config", "--local", "--get", "http.https://github.com/.extraheader"],
                cwd=root,
                check=True,
                text=True,
                capture_output=True,
            )
            expected = "AUTHORIZATION: basic " + base64.b64encode(
                f"x-access-token:{token}".encode()
            ).decode()
            self.assertEqual(header.stdout.strip(), expected)


if __name__ == "__main__":
    unittest.main()
