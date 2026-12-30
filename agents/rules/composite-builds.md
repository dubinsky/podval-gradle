## Composite builds

When a change spans more than one repository on a Gradle includeBuild edge, use one branch name in every repository you
change.
Do not use master as that name.

At the start of a feature-branch task, in the repository the task was started on, check that HEAD is that branch.
If HEAD is the default branch and a feature branch was requested, check the feature branch out before editing.

Gradle includeBuild substitutes the checkout that is present and ignores the version.
A dependency this task is not editing must resolve to origin/master, or to the shared branch when that branch exists on
origin.
master is not a join key.
Do not check local master out to mean current source.

A Gradle run in a checkout that includeBuilds a sibling is this task.
That includes the checkout's own gate and a consumer gate.
The checkout whose sources this task changes stays where it is.
Every other included checkout is a dependency this task is not editing.

For each such dependency, stop if git status --porcelain is non-empty.
Report the path and the status.
Do not stash, reset, or clean.
That stop is a hard stop.

git fetch origin +refs/heads/master:refs/remotes/origin/master

That refspec does not move refs/heads/master.
If the shared name is not master, git ls-remote origin refs/heads/<branch>.
A non-zero exit is a failure, not an absent branch.
When ls-remote prints one SHA, fetch +refs/heads/<branch>:refs/remotes/origin/<branch> and the target is origin/<branch>.
Otherwise the target is origin/master.
The local branch of the target is master when the target is origin/master, and <branch> when the target is origin/<branch>.
Report the path, the previous branch or the detached SHA, and the target.
Do that even when HEAD is already the target.
If the previous position is a branch whose tip is the target, leave that branch checked out.
If HEAD is detached and the local branch of the target already points at the same SHA, git switch that branch.
That switch does not move the ref.
If a branch is checked out and its tip is not the target, remember the branch name and git switch --detach <target>
before the Gradle run.
After the Gradle run, git switch the remembered branch.
Do that when the run fails too.
That switch does not move the ref.
If HEAD was already detached at a SHA other than the target, git switch --detach <target> before the Gradle run.
After that run, git switch the local branch of the target if that branch already points at the detached SHA.
If it does not, leave HEAD detached and report the path and the SHA.
Do not run git merge, git reset, or git pull over a checkout that is dirty or has unpushed commits.
Do not run git checkout or git switch to choose the commit includeBuild compiles.
Unpushed commits stay on their branch.
Do not leave a branch, or a local master that differs from origin/master, checked out while includeBuild compiles.
On the desktop, keeping clean checkouts synced with `origin/master` and pruned follows `agents/rules/environments.md`.

Do not run layout-composites on the desktop.
The relative path in settings.gradle already names this checkout.
A second worktree does not contain that relative path.
When a command runs in a second worktree, pass `-P<property>=<absolute path of the sibling checkout>` for every
includeBuild property on that command.
That is the only way that worktree compiles the sibling.
Do not write `~/.gradle/gradle.properties`.
The detach rules above still apply to each sibling that path names.

Create the shared branch in a second repository only when you are about to commit a change there.
If origin/<branch> exists and the local branch does not, git switch -c <branch> --track origin/<branch>.
If the local branch exists and its SHA equals origin/<branch>, git switch <branch>.
If the local branch is ahead of or behind origin/<branch>, stop and report both SHAs.
Do not merge, rebase, or reset it.

Landing a consumer that calls an API present only on the dependency's master is allowed.
GitHub CI of that consumer compiles the source graph.
Publishing that consumer still waits on the pins-only release gate.
The repositories to push are the ones the feature changed.
A dependency that was only compiled against does not need a commit, and does not need a pin bump, before that push.
`agents/rules/pull-request.md` says when to push each branch and open its draft pull request.

A library commit does not start a consumer's build.
That holds on the desktop, in the cloud, and on GitHub.
Do not dispatch another repository's workflow.
Follow that library's AGENTS.md for which checked-out consumers to run.
A design, a plan, a compaction summary, or workspace memory does not replace that file.
That file names the gate and the consumers.
`agents/rules/pull-request.md` says when the full CI-covered gate runs.
A push does not run that walk.

### Semantic change of an existing API

When a library change alters the runtime semantics or contract of an existing API without changing its signature, a
green consumer `./gradlew check` is not enough.
Search every checked-out consumer named by that library's `AGENTS.md` for callers of the changed API, including thin
wrappers and forwarding overloads.
List each caller found and whether it relied on the old behavior.
Migrate callers that did.
Verify that consumer tests assert the new behavior directly.
A test that only asserts `!contains` of an old rendered value does not count.

Do not detach a clone merely to recreate origin/master.
In each other clone, and only when the shared name is not master, stop if git status --porcelain is non-empty.
Report the path and the status.
Do not stash, reset, or clean.
git ls-remote origin refs/heads/<branch>.
A non-zero exit is a failure, not an absent branch.
Empty output means the branch is absent.
Leave the clone on the default branch the platform checked out.
When ls-remote prints one SHA, report the path, the previous branch or detached SHA, and the target origin/<branch>.

git fetch origin +refs/heads/<branch>:refs/remotes/origin/<branch>

git switch --detach origin/<branch>.
Do not git switch the local branch.
Do not merge or reset.
Do not move refs/heads/master.
Do not run layout-composites again.
A one-repository cloud session has no siblings.
includeBuild does not run, and the pins win.
