# Plan review

This file is not a rule.
It is not in `agents/rules/`.
`Plan <task>.` is the whole prompt.
The person does not paste a review paragraph.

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

A separate review agent, not the plan's author, reads only the costly-to-undo parts of the plan.
Do not run `/review`.
`/review` reads a diff, not a plan.
Start the review agent with the harness facility that starts a separate agent.
On Grok Build that facility is a subagent.
Give that agent the citations those parts rely on, and the documented and public behavior they change.
Tell it that it is reviewing a plan, that it does not edit the plan, and that it does not implement.
It reports bugs, questions, and nits.

It checks those parts against the cited documentation or source (the external-API citation rule in
`agents/rules/codebase-review.md`) and against the documented and public behavior they change.
A finding that depends on an external API without that citation is a question, not a bug.

The author revises the plan for each bug the reviewer reports, then the reviewer runs again.
Follow `agents/review-loop.md`.
Plan review of a rule-only prose change runs at most two reviews, even when `agents/review-loop.md` allows four.
Leftover questions stay with the reviewer's judgment.

The plan report says which parts were reviewed, what changed, and any bugs still open.

Then stop.
