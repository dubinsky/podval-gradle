# Review loop limits

This file is not a rule.
It is not in `agents/rules/`.
`agents/plan.md` and `agents/review.md` point here.
A Plan run does not read `agents/review.md`.
An Implement run does not read `agents/plan.md`.

Stop when a review reports no bugs or after four reviews.
Do not run a fifth review.
Do not fix the bugs the fourth review reports.
A nit, a style note, or a residual risk is not a bug.
List it.
Leave it unfixed.
Do not run another review because of one.
When four reviews are done and bugs are still open, state that at the top of the report and list them.
