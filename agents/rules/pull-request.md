## Pull request and verification

This file is the pull-request and verification lifecycle.

The repository's `AGENTS.md` names the gate.
When that file says a docs-only change does not need the gate, that sentence is the gate for that change.
When GitHub CI runs that gate, or a command that runs that gate, the gate is CI-covered.

When the desktop finish rule is present, do not open a pull request.
A release follows `agents/skills/release/SKILL.md`.

Otherwise:

- On a Cloud Agent, run only fast targeted local checks and tests while iterating and debugging.
  Do not run the repository's full CI-covered gate locally, or a local command that runs that gate, before opening the
  draft pull request.
  Push each branch and open its draft pull request as soon as that branch's targeted checks pass.
  When the work needs more than one pull request, open each draft pull request as that pull request's targeted checks
  pass.
  Do not hold a branch, or every pull request, locally until the full suite has finished.
- On a desktop agent working via pull requests (such as Antigravity), you may run targeted or full local gates as
  appropriate before pushing, especially when `AGENTS.md` requires checking checked-out consumers that GitHub CI for a
  single pull request does not cover.
  After pull requests merge, keep visible local checkouts synced, pruned, and free of merged local branches per
  `agents/rules/environments.md`.

GitHub CI runs the full verification suite once.
If CI fails, reproduce and debug the failing tests locally, push the fixes, and keep the pull request a draft while CI
is failing or running.

On an implementation, a harness that provides `/review` (Grok Build) runs `/review`.
On an implementation without `/review` (such as Antigravity), review the diff directly against the checks in
`agents/review.md`.
A release does not read `agents/review.md`.
Mark the pull request ready for review once CI is green and any required verification that CI does not run has passed.

When the pull request resolves a GitHub issue, put a GitHub closing keyword and that issue on its own line in the pull
request body.
Use `Fixes #123` or `Closes #123` for an issue in the same repository.
Use `Fixes owner/repo#123` for an issue in another repository.
Repeat the keyword for every issue the pull request resolves.
GitHub auto-closes a linked issue when that pull request merges into the default branch.
A comma-separated list such as `Closes #1, #2` leaves every issue after the first open.
A bare `#123` bullet does not auto-close the issue.

Do not push `master`.
