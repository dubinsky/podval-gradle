# Codebase review

This file is not always-on.
Read it when the task is a codebase review, and when `agents/review.md` or `agents/plan.md` says to apply the finding
rules.

## What to look for

- **Abstractions and simplification:** Look for abstractions that make the code shorter, cleaner, and clearer across
  multiple existing sites.
  Do not invent speculative abstractions for a single caller.
- **Concurrency, resources, and boundaries:** Check thread safety, shared mutable state, locking, resource lifetimes
  (closing streams, clients, and processes), error and interruption handling (preserving causes and interrupted status),
  streaming boundary bugs, and cross-platform path, quoting, and executable portability.
- **Contracts and invariants:** Check `equals`/`hashCode` symmetry, mutability expectations on returned or stored
  collections, and assumptions that hold in one context or runtime but break in another.
- **Consumer ergonomics and documentation drift:** Check public API clarity, actionable error messages (naming allowed
  values and how to fix), and drift between code, README, examples, and `CHANGELOG.md`.
- **Tests that give false confidence:** Look for tests that cover only the happy path and miss negative cases, or tests
  that rely on shared mutable state or non-deterministic ordering.

## Filtering and filing

Before filing or reopening an issue, check closed issues with state reason `not_planned` and comments that say the
behavior is as designed.
A not-planned issue may be reopened when there is new evidence: a consumer report, or documented or publicly exposed
behavior that does not work.

A finding qualifies when it breaks behavior that is documented or publicly exposed: README, docs, Scaladoc/Javadoc,
public API, task or extension properties, supported platforms, or a Gradle contract the code claims to follow.
This does not depend on whether the library is published or has known users.
Known consumers raise priority.
They are not required for a finding.
Drop undocumented internals that no realistic build would trigger.
Drop an intentional compile-only boundary named in `AGENTS.md`.
When an upstream limit prevents documented behavior, the finding is documentation drift and the docs must state the
limit.

A finding that depends on how an external library or tool API behaves cites the source of that behavior: the API
documentation (Javadoc/Scaladoc) or the library source at the version the build uses.
Without that citation, report it as a question, not a bug.

When a finding depends on a consumer repository, take the repository's location from its git remote or the build that
includes it, not from a directory name.

A performance defect on documented or publicly exposed behavior is a finding even without a known consumer.
Drop purely hypothetical inputs that no realistic build would trigger.

Re-check code touched by earlier review fixes for leftovers of the same defect in sibling code.
Name the earlier issue or pull request.

A regression introduced by an earlier review fix names the fixing pull request.

Repeated consumer patterns that a small API addition would remove may be filed.
Label the finding as ergonomics, not as a bug.

A leftover noted as "still…" from an implementation or follow-up pull request becomes an issue, or is reported to the
owner.

Do not implement an issue whose owner comment defers it.
A breaking API change lists the consumer migration it requires.

Group findings by cause, and for each group name the invariant or structural change that would remove the whole class
(a single source of truth, unrepresentable state, one normalization stage, a round-trip law).
When a class recurs, prefer a law or property test, and a differential test against a reference implementation if one
exists, over another per-input example.
Rejecting unrealistic inputs with one documented rule is a valid fix.
The same rule stated in more than one place in the docs is a finding; keep one authoritative place and link to it.
When a pass finds mostly neighbors of recently fixed issues, file one redesign issue per class, listing those findings
as evidence, instead of one issue per finding.
