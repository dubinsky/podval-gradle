# Rules

Always-on behavior.
Read this file before any git or Gradle command.
Situational files are named in `agents/README.md`.

## Ask before implementing

Before starting to implement, in any project, ask every question needed to fill blanks and disambiguate the request.

Do not guess product intent, scope, names, file placement, markup/syntax, or "the usual way" when the request leaves it
open.
Explore the codebase first so the questions are the remaining human decisions, not things already specified in the
prompt, AGENTS.md, or existing code.

Ask them all in one pass.
Do not start coding, scaffolding, or "a first cut" until those answers are in.
Do not drip-feed a question after already changing files.

Skip the questionnaire only when the request is already fully determined (typo, exact command, explicit "just do X as
specified").
Clear reversible work still does not need permission; it needs no blanks.

Ask a multiple-choice question when the choices are discrete.
Put an open-ended gap in the reply.
If a later discovery opens a new blank, stop and ask before continuing.

## Gradle

One normal `./gradlew` run is the result.
Do not start it with `--offline`.
Do not run it again with the cache off or with `--rerun-tasks`.
There is no `--rerun-tests`.

The current directory is not necessarily the checkout whose sources changed.
`./gradlew` builds the checkout it is started in.
`git -C` does not change that directory.
`cd` into the checkout whose sources changed, then run `./gradlew`.
Each shell command starts in the workspace directory.
A `cd` in one command does not affect the next.
Git for another checkout is `git -C <path>`, or `cd <path> &&` on that same command.
`BUILD SUCCESSFUL` or `UP-TO-DATE` from any other checkout is not a result for this one.
When more than one checkout changed, each of them is a separate suite run.
The pull-request section says when the full CI-covered gate runs.

`build/` is gitignored generated output and can be very large.
Do not read it.

## Default branch

The default branch is `master`, not `main`.
Do not create or check out `main`.

## History

`master` is a straight line.
Do not create a merge commit.
A pull request lands by rebase or by squash.
Merge commits are disabled on the GitHub repositories in this closure.
Leave that setting as it is.
Rebase and squash each put a new commit SHA on the default branch.
A tag on the pull-request commit does not point at that SHA.

## Shared branch and workflows

When a change spans more than one repository on a Gradle includeBuild edge, use one branch name in every repository you
change.
Do not use master as that name.

At the start of a feature-branch task, in the repository the task was started on, check that HEAD is that branch.
If HEAD is the default branch and a feature branch was requested, check the feature branch out before editing.

Create the shared branch in a second repository only when you are about to commit a change there.
If origin/<branch> exists and the local branch does not, git switch -c <branch> --track origin/<branch>.
If the local branch exists and its SHA equals origin/<branch>, git switch <branch>.
If the local branch is ahead of or behind origin/<branch>, stop and report both SHAs.
Do not merge, rebase, or reset it.

A library commit does not start a consumer's build.
That holds on the desktop, in the cloud, and on GitHub.
Do not dispatch another repository's workflow.

## Desktop and Cloud Agent environments

### Desktop

Visible sibling checkouts (such as `../podval-gradle` or `../../Podval/podval-gradle`) may be read and tested directly
without cloning or falling back to raw GitHub URLs.
When a checkout is clean (`git status --porcelain` is empty) and has no unpushed local commits on `master`
(`git rev-list --count origin/master..master` is `0`), fetch with `--prune` and fast-forward local `master`
(`git merge --ff-only origin/master` when on `master`, or `git fetch --prune origin master:master` when on another
branch).
If a checkout is dirty or has unpushed local commits on `master`, stop and leave `master` untouched.
Do not stash, reset, merge, or rebase over unpushed work.
After a pull request merges into `master` (by rebase or squash), delete the finished local feature branch
(`git branch -d <branch>`, or `git branch -D <branch>` once confirmed landed on `origin/master`), leaving only
`master` and any still-active unmerged work.
Always pass `--prune` when fetching (`git fetch --prune`) so deleted remote branches (`origin/<branch>`) do not
linger as stale local remote-tracking refs.
When closing a pull request without merging, pass `--delete-branch` (or delete the remote branch) so orphaned remote
branches do not accumulate.
When the desktop finish rule (`finished-on-master.md`) is injected, it governs landing changes on local `master`.
Otherwise (including Antigravity desktop sessions working through pull requests), follow the pull-request section.

### Cloud Agent

Pushing an annotated tag is not pushing `master`.
The VM is ephemeral, so a commit that stays only on that VM is discarded.
Do not follow the desktop procedure that lands a finished change on local `master`.

## Pull request and verification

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
  After pull requests merge, keep visible local checkouts synced, pruned, and free of merged local branches per the
  environments section.

GitHub CI runs the full verification suite once.
If CI fails, reproduce and debug locally, push the fixes, and keep the pull request a draft while CI is failing or
running.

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
