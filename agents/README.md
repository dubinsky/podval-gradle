# Agents

This file is the entry the injected paragraph names.
It is not a rule body.
The always-on rules are `agents/rules.md`.

## Compaction

A read of this file, or of a file it names, counts only if it happened after the last compaction in this conversation.
A summary, a memory entry, or a quote from before that compaction does not count.
Re-read this file and every named file the command depends on before that git or Gradle command.
The injected paragraph names this file, or `agents/bootstrap.md`, which redirects here.
One read of this file after the last compaction satisfies every injected copy.
Do not add a hook, a cache, or a pin.
If a fetch of this file from raw `master` returns 404, stop and say the file is not on `master` yet.
Do not invent the rules from a compaction summary.

## Always-on rules

Before any git or Gradle command, read `agents/rules.md`.
Do not scan `agents/` for rules.
`readdir` order is not the list.

Also read the `AGENTS.md` of the repository the command runs in.
That is the existing per-repo gate, not a new paragraph.
No `AGENTS.md` receives the injected paragraph.
A design, a plan, a compaction summary, or workspace memory does not replace that file.

## Situational files

These files are not always-on.

Read `agents/style.md` before editing Scala, comments, or a test that depends on directory order, inode identity, or
timestamp granularity.
Read `agents/composites.md` before creating or checking out a shared feature branch, before a Gradle command that
includeBuilds a sibling, and before implementing a library change that alters the runtime semantics or contract of an
existing API without changing its signature.
Read `agents/codebase-review.md` when the task is a codebase review, and when `agents/review.md` or `agents/plan.md`
says to apply the finding rules.

## Operations

The person does not add a stop sentence.
The stop is the file the row names.
These prompt forms apply to any coding agent (Grok Build, Cursor, Antigravity).
Harness-specific commands inside the referenced files (such as Grok Build's `/review` and `/subscribe`, a Grok Build
subagent, or `agents/bot.md` for the Grok Bot) apply only on that harness.
`agents/bot.md` is not in this table.
The Bot reads it.
An implementation agent does not.

| Prompt the person uses | Also read | Do not read | Stop |
|---|---|---|---|
| `Plan <task>.` | `agents/plan.md`, `agents/rules.md`, and the repository `AGENTS.md` | `agents/review.md`, the release skill | As `agents/plan.md` says. Do not implement. |
| `Implement <task>.` | `agents/review.md` | `agents/plan.md`, the release skill | As `agents/review.md` says. The prompt does not include "and open the pull request". |
| `Release <repository>'s next version.` | `agents/skills/release/SKILL.md` | `agents/plan.md`, `agents/review.md`, `agents/review-loop.md` | As the skill says. |

## Checkout

Identify the checkout the same way for this file and for every file this file names.
"The workspace has it" means a checkout whose `origin` URL is `github.com/dubinsky/podval-gradle`, either
`git@github.com:dubinsky/podval-gradle.git` or `https://github.com/dubinsky/podval-gradle.git`, with or without the
`.git` suffix.
A directory that is merely named `podval-gradle` does not count.
Read that URL with `git -C <checkout> remote get-url origin`.
That command retrieves the URL and does not move a ref.
Do not fetch, pull, or move a ref in order to identify the checkout.
If `origin` cannot be read, the checkout does not count.

Look in this order:

1. `/agent/repos/podval-gradle`, if that directory's origin matches.
2. Any other workspace checkout whose origin matches, including a one-repository session whose workspace root is this
   repository, a linked worktree, and a cloud directory Grok Build renamed.
   Grok Build renames a directory when two selected repositories share a name.
   It does not rename this one.
   The origin read still matches.
3. On the desktop, a sibling checkout reachable from the workspace (for example `../podval-gradle` or
   `../../Podval/podval-gradle`, as declared in `.podval/composites.yml`) whose origin matches.
4. Otherwise the raw `master` URL below.

When that checkout is present, read the file from it.
Do not overwrite a dirty checkout or one with unpushed local commits on `master`.
On the desktop, keeping clean checkouts up to date follows the environments section of `agents/rules.md`.
The cloud start with staleness threshold 0 has already pulled the default branch.

When the checkout is absent, fetch the file.
The harness does not load that URL, and it does not load a file outside the clones.
The URL prefix is `https://raw.githubusercontent.com/dubinsky/podval-gradle/master/`.
This file is `https://raw.githubusercontent.com/dubinsky/podval-gradle/master/agents/README.md`.
The same prefix is how you read a file this file names when the checkout is absent.
Do not clone the repository in order to read the file.
A private repository that was not cloned is not readable.
`dubinsky/podval-gradle` is public, so the fetch works in a one-repository session that did not clone it.

The harness injects the paragraph.
It does not inject this file.
