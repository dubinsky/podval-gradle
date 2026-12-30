## Codebase review

### What to look for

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

### Filtering and filing

Before filing or reopening an issue, check closed issues with state reason `not_planned` and comments that say the
behavior is as designed.
Do not reopen such an issue without new, concrete consumer evidence.

A finding needs a real consumer call site or real content.
Drop a theoretical edge case that exists only as a constructed example.
Drop an intentional compile-only boundary named in `AGENTS.md`.

A regression introduced by an earlier review fix names the fixing pull request.

A leftover noted as "still…" from an implementation or follow-up pull request becomes an issue, or is reported to the
owner.
