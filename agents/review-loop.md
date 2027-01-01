# Review loop limits

This file is not a rule.
It is not in `agents/rules/`.
`agents/plan.md` and `agents/review.md` point here.

The report is the plan report on a Plan run, and the pull request body on an Implement run.

When the loop requires a separate reviewer and the agent cannot start one, the agent stops.
It asks whoever started it — the person or the Bot, whichever is driving it — to launch a separate reviewer with the plan or the diff.
It then continues this loop with that reviewer's findings as if it had launched the reviewer itself.
It does not substitute a self-review for that separate review.

Stop when a review reports no bugs or when the review limit is reached.
The review limit is four, or the shorter limit `agents/plan.md` sets.
Do not run a review past that limit.
Do not fix the bugs the last allowed review reports.
A nit, a style note, or a residual risk is not a bug.
List it in the report.
Leave it unfixed.
Do not run another review because of one.
When the limit is reached and bugs are still open, state that at the top of the report and list them.
