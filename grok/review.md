# Implementation review

This file is not a rule.
It is not in `grok/rules/`.
`Implement <task>.` is the whole prompt.
The person does not paste a review paragraph, and the prompt does not include "and open the pull request".

Decide from the rules already injected into this conversation.
If those injected rules already contain the desktop finish rule, do not open a pull request and do not restate that
rule.
Otherwise open a pull request and do not push `master`.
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

This is a Cloud Agent or Grok Web.
Open a pull request.
Do not push `master`.

### Semantic library change

Before `/review`, when the library change alters the runtime semantics or contract of an existing API without changing
its signature, check that every consumer call site and wrapper was found, including thin wrappers and forwarding
overloads.
Check that callers that relied on the old behavior were migrated.
Check that consumer tests assert the new behavior directly.
A missing wrapper caller is a bug for `/review`.
A consumer test that only asserts `!contains` of an old rendered value is a bug for `/review`.

### Convenience helper or replacement API

Before `/review`, when the change adds a convenience helper or a replacement API, check sibling API symmetry and that
consumers adopted the replacement API.

### Leftover noted as "still…"

Before `/review`, a leftover noted as "still…" in a pull request is finished, or opened as an issue.
It is not left only in the pull request body.

Before opening the pull request, run `/review` so a separate review agent reads the diff.
When `/review` reports bugs, fix those bugs and run `/review` again.
Repeat until a `/review` reports no bugs or four `/review` runs are done.
Do not run `/review` a fifth time.
Do not fix the bugs the fourth `/review` reports.
A nit, a style note, or a residual risk is not a bug.
List it in the pull request body.
Leave it unfixed.
Do not run another `/review` because of one.
When a `/review` reports no bugs, open the pull request.
When four `/review` runs are done and bugs are still open, open the pull request anyway.
State at the top of its body that open bugs remain, and list them.
After the pull request is open, watch it with `/subscribe` and address later review comments and CI on that same agent.
Opening the pull request does not subscribe by itself.
Do not push `master`.

## Finish rule present

This is the desktop.
Do not open a pull request.
The finish rule already applies.
Do not copy `finished-on-master.md` into this file.
Do not restate how landing on local `master` works.

A release is not this file.
The release skill says not to run `/review` for a release commit and not to write a review section in that pull request.
`grok/bootstrap.md` keeps the release row from reading this file.
