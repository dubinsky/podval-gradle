# Bootstrap

## Compaction

A read of this file counts only if it happened after the last compaction in this conversation.
A summary, a memory entry, or a quote of this file from before that compaction does not count.
The same test applies to every file this file names: if the conversation does not contain a read of that file from after
the last compaction, read it again before the git or Gradle command that depends on it.
The injected paragraph only names this file.
This file names the rest, because those tool results are not pinned either.
One read of this file after the last compaction satisfies every injected copy of the paragraph.
There is no harness feature that puts the file back.
Do not add a hook, a cache, or a pin.
If a fetch of this file from raw `master` returns 404, stop and say the file is not on `master` yet.
Do not invent the rules from a compaction summary.

## Always-on rules

Read every file in this list before any git or Gradle command.
Those are the always-on rules.
Read the list.
Do not scan the directory.
`readdir` order is not the list.

1. `docs/rules/ask-before-implementing.md`
2. `docs/rules/comments.md`
3. `docs/rules/scala.md`
4. `docs/rules/gradle.md`
5. `docs/rules/default-branch.md`
6. `docs/rules/history.md`
7. `docs/rules/cloud-agent.md`
8. `docs/rules/composite-builds.md`
9. `docs/rules/filesystem.md`

`docs/rules/` is not auto-loaded by being that directory.

Also read the `AGENTS.md` of the repository the command runs in.
That is the existing per-repo gate, not a new paragraph.
No `AGENTS.md` receives the injected paragraph.
A design, a plan, a compaction summary, or workspace memory does not replace that file.

## Operations

The person does not add a stop sentence.
The stop is the file the row names.
`docs/bot.md` is not in this table.
The Bot reads it.
An implementation agent does not.

| Prompt the person uses | Also read | Do not read | Stop |
|---|---|---|---|
| `Plan <task>.` | the rules and the repository `AGENTS.md` | `docs/review.md`, the release skill | When the plan is written. Do not implement. |
| `Implement <task>.` | `docs/review.md` | the release skill | As `docs/review.md` says. The prompt does not include "and open the pull request". |
| `Release <repository>'s next version.` | `docs/skills/release/SKILL.md` | `docs/review.md` | As the skill says. |
| `Continue the release of <repository> <x.y.z>.` | the release skill, from the GitHub section's post-approval check | `docs/review.md` | As that section says. This row is deleted later, under the precondition in `docs/manual.adoc`, section "What a workflow pin does". It is present in the first landing because callers do not poll yet. |

## Checkout

Identify the checkout the same way for this file and for every file this file names.
"The workspace has it" means a checkout whose `origin` URL is `github.com/dubinsky/podval-gradle`, either
`git@github.com:dubinsky/podval-gradle.git` or `https://github.com/dubinsky/podval-gradle.git`, with or without the
`.git` suffix.
A directory that is merely named `podval-gradle` does not count.

This read is not a git command.
Do not run `git remote get-url`, `git fetch`, or `git pull`, and do not move a ref.
Read git config as a file and take the `url` under `[remote "origin"]`.

When `<checkout>/.git` is a directory, that file is `<checkout>/.git/config`.
When `<checkout>/.git` is a file, it is a linked worktree: the file's `gitdir:` line names the worktree git directory,
and that directory's `commondir` file names the common git directory, which holds `config`.
A relative `gitdir:` is relative to the checkout.
A relative `commondir` is relative to the directory `gitdir:` names.
Read `config` there.
Do not run git to resolve either path.
If the `gitdir:` line or `commondir` cannot be read, the checkout does not count.

Look in this order:

1. `~/Podval/podval-gradle`, if that directory's config, read as above, matches.
2. `/agent/repos/podval-gradle`, if that directory's config, read as above, matches.
3. Any other workspace checkout whose config, read as above, matches, including a one-repository session whose workspace
   root is this repository, a linked worktree, and a cloud directory Grok Build renamed.
   Grok Build renames the two `infra` clones.
   It does not rename this one.
   The config read still covers a renamed directory.
4. Otherwise the raw `master` URL below.

When that checkout is present, read the file from it.
Do not fetch `master` over it.
Do not `git pull` over a present checkout.
A stale checkout is the person's update, stated in `docs/manual.adoc`.
The cloud start with staleness threshold 0 has already pulled the default branch.

When the checkout is absent, fetch the file.
The harness does not load that URL, and it does not load a file outside the clones.
The URL prefix is `https://raw.githubusercontent.com/dubinsky/podval-gradle/master/`.
This file is `https://raw.githubusercontent.com/dubinsky/podval-gradle/master/docs/bootstrap.md`.
The same prefix is how you read a file this file names when the checkout is absent.
Do not clone the repository in order to read the file.
A private repository that was not cloned is not readable.
`dubinsky/podval-gradle` is public, so the fetch works in a one-repository session that did not clone it.

The paragraph is injected in two places only: Customize → Rules, and `~/.grok/rules/account-rules.md`.
The harness injects the paragraph.
It does not inject this file.
