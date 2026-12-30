## Codebase review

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
