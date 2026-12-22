import tempfile
import unittest
from pathlib import Path

import uses_pins


SHA = "abcdef1234567890abcdef1234567890abcdef12"


class UsesPinsTest(unittest.TestCase):
    def write_tree(self, files: dict[str, str]) -> Path:
        root = Path(tempfile.mkdtemp())
        github = root / ".github"
        for relative, text in files.items():
            path = github / relative
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8")
        return github

    def test_sha_and_local_uses_pass(self) -> None:
        github = self.write_tree(
            {
                "workflows/ci.yml": (
                    "jobs:\n"
                    "  build:\n"
                    f"    uses: actions/setup-java@{SHA} # v6.3.0\n"
                    "    steps:\n"
                    "      - uses: ./local-action\n"
                    "      - uses: ./.github/workflows/ci.yml\n"
                    "      - uses: $/.github/actions/composite-checkout\n"
                )
            }
        )
        self.assertEqual(uses_pins.unpinned(github), [])

    def test_tag_pin_fails(self) -> None:
        github = self.write_tree(
            {
                "actions/composite-checkout/action.yml": "runs:\n  steps:\n    - uses: actions/checkout@v6\n"
            }
        )
        problems = uses_pins.unpinned(github)
        self.assertEqual(len(problems), 1)
        self.assertIn("actions/checkout@v6", problems[0])

    def test_commented_uses_are_ignored(self) -> None:
        github = self.write_tree(
            {
                "workflows/ci.yml": (
                    "#       uses: actions/checkout@v6\n"
                    f"      - uses: actions/checkout@{SHA} # v6.1.0\n"
                )
            }
        )
        self.assertEqual(uses_pins.unpinned(github), [])

    def test_short_sha_fails(self) -> None:
        github = self.write_tree({"workflows/ci.yml": "      - uses: actions/checkout@abc123\n"})
        self.assertEqual(len(uses_pins.unpinned(github)), 1)

    def test_repository_pins(self) -> None:
        github = Path(__file__).resolve().parents[1]
        self.assertEqual(uses_pins.unpinned(github), [])


if __name__ == "__main__":
    unittest.main()
