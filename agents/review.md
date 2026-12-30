# Implementation review

This file is not a rule.
It is not in `agents/rules/`.
`Implement <task>.` is the whole prompt.
The person does not paste a review paragraph, and the prompt does not include "and open the pull request".

Decide from the rules already injected into this conversation.
If those injected rules already contain the desktop finish rule, do not open a pull request and do not restate that
rule.
The desktop finish rule is `finished-on-master.md`.
The desktop TUI and the desktop GUI inject it from yadm, so it is present there even though the GUI also loads the
paste.
Grok Web and a Cloud Agent load the paste and the repository's `AGENTS.md`.
They do not load yadm, so the finish rule is absent and the cloud branch applies.
The `AGENTS.md` they load is whatever that repository already has.
Do not stat `~/.grok` to decide.
Do not check a hostname.
A cloud session must not go look for the file.

## Finish rule absent

This is a Cloud Agent, Grok Web, or a desktop agent working via pull requests (such as Antigravity).

### Semantic library change

Before reviewing, when the library change alters the runtime semantics or contract of an existing API without changing
its signature, check that every consumer call site and wrapper was found, including thin wrappers and forwarding
overloads.
Check that callers that relied on the old behavior were migrated.
Check that consumer tests assert the new behavior directly.
A missing wrapper caller is a bug.
A consumer test that only asserts `!contains` of an old rendered value is a bug.

### Convenience helper or replacement API

Before reviewing, when the change adds a convenience helper or a replacement API, check sibling API symmetry and that
consumers adopted the replacement API.

### Leftover noted as "still…"

Before reviewing, a leftover noted as "still…" in a pull request is finished, or opened as an issue.
It is not left only in the pull request body.

### External API and consumer repository

Before reviewing, a finding that depends on how an external library or tool API behaves cites the source of that
behavior: the API documentation (Javadoc/Scaladoc) or the library source at the version the build uses.
Without that citation, report it as a question, not a bug.

When a finding depends on a consumer repository, take the repository's location from its git remote or the build that
includes it, not from a directory name.

On Grok Build, run `/review` so a separate review agent reads the diff.
When `/review` reports bugs, fix those bugs and run `/review` again.
Repeat until a `/review` reports no bugs or four `/review` runs are done.
Do not run `/review` a fifth time.
Do not fix the bugs the fourth `/review` reports.
A nit, a style note, or a residual risk is not a bug.
List it in the pull request body.
Leave it unfixed.
Do not run another `/review` because of one.
When four `/review` runs are done and bugs are still open, state at the top of the pull request body that open bugs
remain, and list them.
After the pull request is open, watch it with `/subscribe` and address later review comments and CI on that same agent.
Opening the pull request does not subscribe by itself.
On a harness without `/review` or `/subscribe` (such as Antigravity), review the diff directly against the checklist
above before marking the pull request ready.

## Finish rule present

This is the desktop.
Do not open a pull request.
The finish rule already applies.
Do not copy `finished-on-master.md` into this file.
Do not restate how landing on local `master` works.

A release is not this file.
The release skill says not to run `/review` for a release commit and not to write a review section in that pull request.
`agents/bootstrap.md` keeps the release row from reading this file.
