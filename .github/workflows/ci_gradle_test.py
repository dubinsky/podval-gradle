import os
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path


WORKFLOW = Path(__file__).resolve().parent / "ci.yml"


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


class CiGradleTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        text = WORKFLOW.read_text(encoding="utf-8")
        cls.env_script = extract_run(text, "Apply Gradle environment")
        cls.build_script = extract_run(text, "Build and test")

    def run_script(self, script: str, env: dict[str, str], cwd: Path) -> subprocess.CompletedProcess[str]:
        merged = os.environ.copy()
        merged.update(env)
        return subprocess.run(
            ["bash", "-c", script],
            cwd=cwd,
            env=merged,
            text=True,
            capture_output=True,
            check=False,
        )

    def test_environment_accepts_key_value_and_skips_blank_lines(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            github_env = Path(tmp) / "github.env"
            github_env.write_text("", encoding="utf-8")
            result = self.run_script(
                self.env_script,
                {
                    "GITHUB_ENV": str(github_env),
                    "GRADLE_ENVIRONMENT": "SITE_PUBLISHER_PRODUCTION=true\n\nFOO_BAR=1\n",
                },
                Path(tmp),
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(
                github_env.read_text(encoding="utf-8"),
                "SITE_PUBLISHER_PRODUCTION=true\nFOO_BAR=1\n",
            )

    def test_environment_rejects_heredoc_injection(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            github_env = Path(tmp) / "github.env"
            github_env.write_text("", encoding="utf-8")
            result = self.run_script(
                self.env_script,
                {
                    "GITHUB_ENV": str(github_env),
                    "GRADLE_ENVIRONMENT": "INJECTED=1\nKEY<<EOF\n",
                },
                Path(tmp),
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("KEY=VALUE", result.stdout + result.stderr)
            self.assertEqual(github_env.read_text(encoding="utf-8"), "")

    def test_environment_rejects_invalid_key(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            github_env = Path(tmp) / "github.env"
            github_env.write_text("", encoding="utf-8")
            result = self.run_script(
                self.env_script,
                {"GITHUB_ENV": str(github_env), "GRADLE_ENVIRONMENT": "1BAD=value\n"},
                Path(tmp),
            )
            self.assertNotEqual(result.returncode, 0)
            self.assertEqual(github_env.read_text(encoding="utf-8"), "")

    def write_gradlew(self, directory: Path) -> Path:
        recorded = directory / "args.txt"
        script = directory / "gradlew"
        script.write_text(
            "#!/usr/bin/env bash\n"
            "set -euo pipefail\n"
            f"printf '%s\\n' \"$@\" > '{recorded}'\n",
            encoding="utf-8",
        )
        script.chmod(script.stat().st_mode | stat.S_IEXEC)
        return recorded

    def test_arguments_split_on_whitespace(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            recorded = self.write_gradlew(work)
            result = self.run_script(
                self.build_script,
                {
                    "GRADLE_ARGUMENTS": "--no-daemon check",
                    "ADDITIONAL_GRADLE_ARGUMENTS": "--stacktrace",
                },
                work,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(
                recorded.read_text(encoding="utf-8").splitlines(),
                ["--no-daemon", "check", "--stacktrace"],
            )

    def test_empty_additional_arguments_add_no_empty_arg(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            recorded = self.write_gradlew(work)
            result = self.run_script(
                self.build_script,
                {"GRADLE_ARGUMENTS": "build", "ADDITIONAL_GRADLE_ARGUMENTS": ""},
                work,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(recorded.read_text(encoding="utf-8").splitlines(), ["build"])

    def test_newlines_split_as_whitespace(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            recorded = self.write_gradlew(work)
            result = self.run_script(
                self.build_script,
                {
                    "GRADLE_ARGUMENTS": "--no-daemon\ncheck",
                    "ADDITIONAL_GRADLE_ARGUMENTS": "",
                },
                work,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(
                recorded.read_text(encoding="utf-8").splitlines(),
                ["--no-daemon", "check"],
            )

    def test_glob_characters_are_not_expanded(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            work = Path(tmp)
            (work / "matched.txt").write_text("x", encoding="utf-8")
            recorded = self.write_gradlew(work)
            result = self.run_script(
                self.build_script,
                {"GRADLE_ARGUMENTS": "check *", "ADDITIONAL_GRADLE_ARGUMENTS": ""},
                work,
            )
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(recorded.read_text(encoding="utf-8").splitlines(), ["check", "*"])


if __name__ == "__main__":
    unittest.main()
