## Desktop and Cloud Agent environments

Rules here separate desktop sessions (Grok TUI/GUI, Antigravity, local shells) from ephemeral Cloud Agent VMs.

### Desktop

- Visible sibling checkouts (such as `../podval-gradle` or `../../Podval/podval-gradle`) may be read and tested directly
  without cloning or falling back to raw GitHub URLs.
- Keep visible local checkouts clean and up to date:
  - When a checkout is clean (`git status --porcelain` is empty) and has no unpushed local commits on `master`
    (`git rev-list --count origin/master..master` is `0`), fetch with `--prune` and fast-forward local `master`
    (`git merge --ff-only origin/master` when on `master`, or `git fetch --prune origin master:master` when on another
    branch).
  - If a checkout is dirty or has unpushed local commits on `master`, stop and leave `master` untouched.
    Do not stash, reset, merge, or rebase over unpushed work.
- After a pull request merges into `master` (by rebase or squash), delete the finished local feature branch
  (`git branch -d <branch>`, or `git branch -D <branch>` once confirmed landed on `origin/master`), leaving only
  `master` and any still-active unmerged work.
- Always pass `--prune` when fetching (`git fetch --prune`) so deleted remote branches (`origin/<branch>`) do not
  linger as stale local remote-tracking refs.
- When closing a pull request without merging, pass `--delete-branch` (or delete the remote branch) so orphaned remote
  branches do not accumulate.
- When the desktop finish rule (`finished-on-master.md`) is injected, it governs landing changes on local `master`.
  Otherwise (including Antigravity desktop sessions working through pull requests), follow `agents/rules/pull-request.md`.

### Cloud Agent

- Pushing an annotated tag is not pushing `master`.
- The VM is ephemeral, so a commit that stays only on that VM is discarded.
- The desktop procedure that lands a finished change on local `master` is not in this file.
  Do not follow that procedure on a Cloud Agent.
