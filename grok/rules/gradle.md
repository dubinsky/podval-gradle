## Gradle

One normal `./gradlew` run is the result.
Do not start it with `--offline`.
Do not run it again with the cache off or with `--rerun-tasks`.
There is no `--rerun-tests`.

The current directory is not necessarily the checkout whose sources changed.
`./gradlew` builds the checkout it is started in.
`git -C` does not change that directory.
`cd` into the checkout whose sources changed, then run `./gradlew`.
Each shell command starts in the workspace directory.
A `cd` in one command does not affect the next.
Git for another checkout is `git -C <path>`, or `cd <path> &&` on that same command.
`BUILD SUCCESSFUL` or `UP-TO-DATE` from any other checkout is not a result for this one.
When more than one checkout changed, run the suite in each of them.
`grok/rules/pull-request.md` says when that suite is the full CI-covered gate.

`build/` is gitignored generated output and can be very large.
Do not read it.
