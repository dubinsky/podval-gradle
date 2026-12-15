## Cloud Agent result

A Cloud Agent opens a pull request.
It does not push `master`.
Pushing an annotated tag is not pushing `master`.
The VM is ephemeral, so a commit that stays only on that VM is discarded.
The desktop procedure that lands a finished change on local `master` is not in this file.
Do not follow that procedure on a Cloud Agent.
