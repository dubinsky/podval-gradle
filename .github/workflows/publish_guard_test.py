import os
import stat
import subprocess
import tempfile
import unittest
from pathlib import Path


WORKFLOW = Path(__file__).resolve().parent / "publish-library.yaml"
SCRIPT = Path(__file__).resolve().parent / "publish_guard.sh"
CALLER = Path(__file__).resolve().parent / "publish.yaml"
CI = Path(__file__).resolve().parent / "CI.yaml"
UUID = "0f25dcfd-64bd-4037-aa08-1bc7338dd85d"


def run_guard(mode: str, env: dict[str, str], cwd: Path | None = None) -> subprocess.CompletedProcess[str]:
    merged = os.environ.copy()
    merged.update(env)
    return subprocess.run(
        ["bash", str(SCRIPT), mode],
        cwd=cwd,
        env=merged,
        text=True,
        capture_output=True,
        check=False,
    )


class InputsTest(unittest.TestCase):
    def base_env(self, **overrides: str) -> dict[str, str]:
        env = {
            "GITHUB_EVENT_NAME": "workflow_dispatch",
            "GITHUB_REF": "refs/heads/master",
            "TAG": "v0.8.0",
            "ACTION": "upload",
            "DEPLOYMENT_ID": "",
        }
        env.update(overrides)
        return env

    def test_upload_accepts_empty_deployment_id(self) -> None:
        result = run_guard("inputs", self.base_env())
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_publish_requires_uuid(self) -> None:
        result = run_guard("inputs", self.base_env(ACTION="publish", DEPLOYMENT_ID=UUID))
        self.assertEqual(result.returncode, 0, result.stderr)

    def test_rejects_unknown_action(self) -> None:
        result = run_guard("inputs", self.base_env(ACTION="release"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("action must be upload, publish, or portal", result.stdout + result.stderr)

    def test_rejects_bad_tag(self) -> None:
        result = run_guard("inputs", self.base_env(TAG="0.8.0"))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("tag must be v and dotted numeric components", result.stdout + result.stderr)

    def test_publish_rejects_missing_deployment_id(self) -> None:
        result = run_guard("inputs", self.base_env(ACTION="publish", DEPLOYMENT_ID=""))
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("publish requires a Central deployment id", result.stdout + result.stderr)

    def test_rejects_non_dispatch(self) -> None:
        result = run_guard("inputs", self.base_env(GITHUB_EVENT_NAME="push"))
        self.assertNotEqual(result.returncode, 0)

    def test_rejects_unknown_mode(self) -> None:
        result = run_guard("other", self.base_env())
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("mode must be inputs or tag", result.stdout + result.stderr)


class TagTest(unittest.TestCase):
    def make_repo(self, properties: str, annotated: bool = True, ancestor: bool = True) -> Path:
        root = Path(tempfile.mkdtemp())
        subprocess.run(["git", "init"], cwd=root, check=True, capture_output=True)
        subprocess.run(["git", "config", "user.email", "test@example.com"], cwd=root, check=True)
        subprocess.run(["git", "config", "user.name", "Test"], cwd=root, check=True)
        (root / "gradle.properties").write_text(properties, encoding="utf-8")
        subprocess.run(["git", "add", "gradle.properties"], cwd=root, check=True, capture_output=True)
        subprocess.run(["git", "commit", "-m", "release"], cwd=root, check=True, capture_output=True)
        if annotated:
            subprocess.run(["git", "tag", "-a", "v0.8.0", "-m", "v0.8.0"], cwd=root, check=True, capture_output=True)
        else:
            subprocess.run(["git", "tag", "v0.8.0"], cwd=root, check=True, capture_output=True)
        if ancestor:
            subprocess.run(
                ["git", "update-ref", "refs/remotes/origin/master", "HEAD"],
                cwd=root,
                check=True,
                capture_output=True,
            )
        return root

    def env(self, action: str = "upload") -> dict[str, str]:
        return {"TAG": "v0.8.0", "ACTION": action}

    def test_annotated_matching_version_passes(self) -> None:
        root = self.make_repo("version=0.8.0\n")
        result = run_guard("tag", self.env(), cwd=root)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_portal_reads_version_plugin(self) -> None:
        root = self.make_repo("version=0.1.0\nversion_plugin=0.8.0\n")
        result = run_guard("tag", self.env("portal"), cwd=root)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def test_lightweight_tag_fails(self) -> None:
        root = self.make_repo("version=0.8.0\n", annotated=False)
        result = run_guard("tag", self.env(), cwd=root)
        self.assertNotEqual(result.returncode, 0)

    def test_version_mismatch_fails(self) -> None:
        root = self.make_repo("version=0.7.0\n")
        result = run_guard("tag", self.env(), cwd=root)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("tag requires '0.8.0'", result.stdout + result.stderr)

    def test_duplicate_version_fails(self) -> None:
        root = self.make_repo("version=0.8.0\nversion=0.8.0\n")
        result = run_guard("tag", self.env(), cwd=root)
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("must appear once", result.stdout + result.stderr)

    def test_missing_origin_master_fails(self) -> None:
        root = self.make_repo("version=0.8.0\n", ancestor=False)
        result = run_guard("tag", self.env(), cwd=root)
        self.assertNotEqual(result.returncode, 0)


class WorkflowTest(unittest.TestCase):
    def test_both_jobs_call_the_fetched_guard(self) -> None:
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertEqual(text.count('publish_guard.sh" inputs'), 2)
        self.assertEqual(text.count('publish_guard.sh" tag'), 2)
        self.assertEqual(text.count("uses: $/.github/actions/checkout-workflow-tools"), 2)
        self.assertEqual(text.count("sha: ${{ job.workflow_sha }}"), 2)
        self.assertNotIn("github.workflow_sha }}", text)
        self.assertNotIn('case "$ACTION" in', text)
        self.assertNotIn("gawk -F=", text)
        self.assertIn("choice is workflow_dispatch-only", text)
        self.assertIn("type: string", text)
        action_block = text.split("      action:\n", 1)[1].split("      deployment_id:", 1)[0]
        self.assertIn("type: string", action_block)
        self.assertNotIn("type: choice", action_block)
        self.assertIn('java-version: ${{ inputs.java-version }}', text)
        self.assertIn('default: "25"', text)
        publish_step = text.split("- name: Publish Central deployment", 1)[1].split(
            "- name: Publish to the Plugin Portal", 1
        )[0]
        self.assertIn('tee "$log"', publish_step)
        self.assertIn("https://central.sonatype.com/publishing/deployments", publish_step)
        self.assertIn("Re-dispatch publish.yaml with action \\`publish\\` and this deployment id.", publish_step)
        self.assertNotIn("monthly", publish_step.lower())
        self.assertNotIn("out of releases", publish_step.lower())

    def test_caller_dispatch_uses_choice(self) -> None:
        text = CALLER.read_text(encoding="utf-8")
        self.assertIn("type: choice", text)
        self.assertIn("- upload", text)
        self.assertIn("- publish", text)

    def test_check_runs_the_guard_test(self) -> None:
        ci = CI.read_text(encoding="utf-8")
        self.assertNotIn("name: Scripts", ci)
        self.assertIn("uses: ./.github/workflows/ci.yml", ci)
        gradle = Path(__file__).resolve().parents[2].joinpath("build.gradle").read_text(encoding="utf-8")
        self.assertIn("python3', '.github/workflows/publish_poll_test.py'", gradle)
        self.assertIn("python3', '.github/workflows/publish_guard_test.py'", gradle)
        self.assertLess(gradle.index("publish_poll_test.py"), gradle.index("publish_guard_test.py"))

    def test_script_is_executable_or_invoked_with_bash(self) -> None:
        mode = SCRIPT.stat().st_mode
        self.assertTrue(mode & stat.S_IXUSR)
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn('bash "$RUNNER_TEMP/podval-gradle-workflow/.github/workflows/publish_guard.sh"', text)


if __name__ == "__main__":
    unittest.main()
