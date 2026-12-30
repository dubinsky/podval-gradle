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

A finding that depends on how an external library or tool API behaves cites the source of that behavior: the API
documentation (Javadoc/Scaladoc) or the library source at the version the build uses.
Without that citation, report it as a question, not a bug.

When a finding depends on a consumer repository, take the repository's location from its git remote or the build that
includes it, not from a directory name.

A performance defect on a path that consumers actually run is a finding even without a new call site.
The constructed-example rule still applies to purely hypothetical inputs.

Re-check code touched by earlier review fixes for leftovers of the same defect in sibling code.
Name the earlier issue or pull request.

A regression introduced by an earlier review fix names the fixing pull request.

Repeated consumer patterns that a small API addition would remove may be filed.
Label the finding as ergonomics, not as a bug.

A leftover noted as "still…" from an implementation or follow-up pull request becomes an issue, or is reported to the
owner.

Do not implement an issue whose owner comment defers it.
A breaking API change lists the consumer migration it requires.
