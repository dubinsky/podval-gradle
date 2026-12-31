# Plan review

This file is not a rule.
It is not in `agents/rules/`.
`Plan <task>.` is the whole prompt.
The person does not paste a review paragraph.
Do not implement.

Write the plan first.
Do not report it yet.

When the plan contains a decision that would be costly to undo after implementation, review and revise that decision
before reporting the plan.
Such decisions include:

- a decision that depends on how an external library or tool API behaves (for example Gradle task inputs,
  configuration-cache or build-cache semantics)
- a change to documented or publicly exposed behavior or policy that outside users will see
- a new public API, a removed one, or one whose contract changes

A plan with only mechanical changes skips the loop.
The plan report says so in one line.

## Loop

A separate review agent, not the plan's author, reads only those parts of the plan.
Do not run `/review`.
`/review` reads a diff, not a plan.
Start the review agent with the harness facility that starts a separate agent.
On Grok Build that facility is a subagent.
Give that agent only the costly-to-undo parts of the plan, the citations those parts rely on, and the documented and
public behavior they change.
Tell it to read the cited documentation or source, and the files that document the behavior those parts change.
Those reads are the check.
They are not extra parts of the plan.
Tell it that it is reviewing a plan, that it does not edit the plan, and that it does not implement.
The review agent reports bugs, questions, and nits.
It does not revise the plan.

It checks those parts against the cited documentation or source (the external-API citation rule in
`agents/rules/codebase-review.md`) and against the documented and public behavior they change.
A finding that depends on an external API without that citation is a question, not a bug.

The author revises the plan for each bug the reviewer reports, then the reviewer runs again.
Stop when a review reports no bugs or after four reviews.
Do not run a fifth review.
Do not fix the bugs the fourth review reports.
A nit, a style note, or a residual risk is not a bug.
List it in the plan report.
Leave it unfixed.
Do not run another review because of one.

The plan report says which parts were reviewed, what changed, and any bugs still open.
When four reviews are done and bugs are still open, state that at the top of the plan report and list them.

If the harness cannot start a separate review agent, do not review the plan yourself.
Report the plan and say the review did not run.

Then stop.
Do not implement.
