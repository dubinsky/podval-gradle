## Pull request and verification

This file is the pull-request and verification lifecycle.

The repository's `AGENTS.md` names the gate.
When that file says a docs-only change does not need the gate, that sentence is the gate for that change.

When the desktop finish rule is present, do not open a pull request.
A release follows `grok/skills/release/SKILL.md`.

Otherwise, run targeted local checks and tests while iterating and debugging.
Push the branch and open a draft pull request.
When the work needs more than one pull request, open each draft pull request as that pull request's targeted checks pass.
Do not hold every pull request locally.

GitHub CI runs the full verification suite once.
If CI fails, reproduce and debug the failing tests locally, push the fixes, and keep the pull request a draft while CI is
failing or running.

Run `/review`.
Mark the pull request ready for review once CI is green and any required verification that CI does not run has passed.

Do not push `master`.
