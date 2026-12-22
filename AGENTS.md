# podval-gradle

This repo's gate is `./gradlew check`.
It runs the tests, the script tests, and `checkReadmeVersion`.
A change to plugin code, plugin application order, or the plugin jar is not done until the checked-out consumers have
been tested too.
That procedure is the README section "Verify this repo and checked-out consumers".
A docs-only change does not need these runs.
