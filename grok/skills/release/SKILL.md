---
name: release
description: >
  Cut a release of one of the person's libraries: changelog, version, annotated tag,
  push, and Maven Central or the Gradle Plugin Portal. Then delete branches
  already contained in that commit or in master.
  Use when a release is requested in a library checkout, or /release is run.
metadata:
  short-description: "Cut a library release"
---

# Release a library

This applies when a release is requested in a library checkout.
Run it in that checkout.
A library has `CHANGELOG.md` and `podvalCentral=true` in `gradle.properties`, or it applies `com.gradle.plugin-publish`.
If neither is true, stop and say this checkout has no release path.

Leave existing tags and release commits as they are.
Leave older changelog headings as written.
This procedure is the next release only.

## Before editing

Read `CHANGELOG.md`, the version property, `git status`, and the publish notes in this repo's README or
`settings.gradle`.

Stop if `## [Unreleased]` has no bullets.
Stop if the worktree is dirty.

Fetch `master` from `origin` and rebase the local commits onto it.

```
git fetch origin master:refs/remotes/origin/master
git rebase origin/master
```

If the fetch is not a fast-forward, or the rebase conflicts, stop.

A sibling checkout ahead of the coordinate this repo declares is not a reason to stop.
The pins-only gate is the compatibility test.

Propose the next minor version and quote any `Breaking:` lines.
Wait for the version before editing.
On the desktop, also wait for a yes on the push and the upload.
On Grok Web or a Cloud Agent, also wait for a yes on the pull request.

## Cut

Set the version property.
That is `version` in `gradle.properties`, unless the build assigns `version = version_plugin`, in which case set
`version_plugin`.

Insert a blank line and `## [x.y.z] - YYYY-MM-DD` under `## [Unreleased]`.
The date is the calendar day in America/New_York.
The clock on a cloud VM is not that day.
Leave `## [Unreleased]` with no bullets.
The bullets that were under it belong to the new heading.

Bump every README coordinate or plugin id that this repo's readme-version check requires.
Read that check task.

Run the gate named in this repository's `AGENTS.md` with composite substitution off.
When that file names another checkout, run that command from that checkout.
Collect the includeBuild properties from the checkout where the command runs.
Read its `settings.gradle` and its `.podval/composites.yml`.
Each `gradleProperty` name that chooses an includeBuild directory, and each `property` in the manifest, is one of them.
Pass every such property as `-P<property>=/pins-only-absent`.
Do not create `/pins-only-absent`.
A command-line property overrides `gradle.properties` and `~/.gradle/gradle.properties`.
`includeBuild` runs only when that path is a directory containing `settings.gradle`, so the missing path leaves the
published coordinate in place.

When `AGENTS.md` names how long to wait for a command, block the shell for that long.
That bound is the whole command, not each shell call.
A shell that returns at 10 minutes or at 15 minutes while the command is still running is not the result.
Wait again for the remainder of that bound.
Do not start the next step until the command has finished.

When at least one such property is passed, the gate is a single `./gradlew clean <gate>` invocation with those flags.
`clean` discards class files already compiled against a sibling checkout.
When the checkout has no includeBuild property, run the gate as named.

If the gate fails, stop and report the failure.
Do not publish.

Commit subject, exactly:

```
- release: x.y.z;
```

On the desktop, that commit is the one that will be on `master`.
Create the annotated tag on it now.
The tag name is `vx.y.z`.
The tag message is `x.y.z` and nothing else.

```
git tag -a vx.y.z -m x.y.z
```

On Grok Web or a Cloud Agent, do not create the tag in this step.
Rebase and squash each land a new SHA.
A tag on the pull-request commit is not an ancestor of `master`.
The GitHub section creates the tag after the release commit is on the default branch.

## Publish

This section applies on the desktop.
Read this repository's `AGENTS.md` before the push.
When it describes a commit that follows the annotated tag, make that commit first.
Push the release commit, that commit when it exists, and the tag, together.
Otherwise push the release commit and the tag.
Do not push the tag before that later commit.
Do not move the tag onto it.
Do not amend the tagged commit.
A Cloud Agent does not push `master`.
The GitHub section is that path.

## Branches

After that push, delete every branch whose tip is already in the pushed commit or in `master`.

A tip is contained when `git merge-base --is-ancestor <tip> <commit>` succeeds.
Check `HEAD` and `master`.
On `origin`, check the pushed `HEAD` and `origin/master` only.
A local `master` that has not been pushed does not make an `origin` branch safe.
A squash, or GitHub's rebase-and-merge, does not contain the pull-request tip.
The GitHub section deletes the release branch anyway.

Never delete the current branch, `master`, or `origin/HEAD`.

Local: `git branch -d <name>`.
When the tip is in `master` but not in `HEAD`, `-d` can refuse.
`git branch -D <name>` is then allowed for that proven ancestor only.
When the branch is checked out in another worktree, leave it and report the path.

On `origin`: `git push origin --delete <name>` for each safe name that exists there.
When that name is also a tag, that command fails because the destination matches both.
Delete the branch with `git push origin :refs/heads/<name>`.
Skip a missing name.

## Upload

This section applies on the desktop.
direnv has loaded the group `.envrc`, and that file has exported the secrets.
Use those variables.
Do not open a key file and do not choose among keys.
Do not run these tasks in a Cloud Agent VM or in GitHub Actions.
The GitHub path is the next section.

`gradle.properties` is already read for the version.
`podvalCentral=true` in that file means this checkout publishes a library to Maven Central.
Gradle reads `ORG_GRADLE_PROJECT_mavenCentralUsername`, `ORG_GRADLE_PROJECT_mavenCentralPassword`,
`ORG_GRADLE_PROJECT_signingKey`, and `ORG_GRADLE_PROJECT_signingPassword`.
The group `.envrc` is what put the signing key in those variables.
Another group uses the same variable names for its own signing key.

Upload with the same `-P` flags as the gate.
A Gradle invocation without them substitutes a present sibling and can publish jars that require unpublished code.

```
./gradlew nmcpZipAggregation
./gradlew publishAggregationToCentralPortal
```

Publishing type is `USER_MANAGED`.
The upload is not yet a Central release.
Stop and report the deployment id.
A Central status of `Deployment components info not found` while the deployment is `PUBLISHING` or `PUBLISHED` is
normal, including when `purls` is empty.
Report the deployment state.
repo1 returning the artifacts is the check that the version is on Maven Central.
Read the coordinates from the build, not from the README.
`gradle.properties` `version` is the version.
`build.gradle` `group` is the group.
`settings.gradle` `rootProject.name` and `project(...).name` are the project names.
A Maven publication that does not set `artifactId` uses the project name.
Each `gradlePlugin` plugin id adds the marker `<id>:<id>.gradle.plugin:<version>`.
Request `https://repo1.maven.org/maven2/<group>/<artifactId>/<version>/<artifactId>-<version>.pom`, with each `.` in the
group turned into `/`.
HTTP 200 on each of those POMs is the check.
A 404 from a path built out of a directory name is the wrong coordinate.
Run `./gradlew nmcpPublishDeployment -PnmcpDeploymentId=…` only after a release of that deployment is requested.

A build that applies `com.gradle.plugin-publish`, and whose `gradle.properties` has no `podvalCentral=true`, publishes a
Gradle plugin to the Plugin Portal.
It reads `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`.
Publish with `./gradlew publishPlugins` and the same `-P` flags as the gate.
Do not run the nmcp tasks there.

The changelog and the annotated tag are the release record.

## GitHub

This section applies to Grok Web and to a Cloud Agent.
It does not apply on the desktop.
The desktop path is the previous section.

Look in this checkout's `.github/workflows`.
Publication starts when the annotated tag is pushed.
`publish-tag.yaml` runs on that push.
Read its `name`.
That file checks nothing out and holds no secrets.
`publish-from-tag.yaml` runs when that workflow completes.
Read its `name`.
GitHub loads `publish-from-tag.yaml` from the default branch.
Before pushing the tag, `publish-tag.yaml` must be in the release commit and `publish-from-tag.yaml` must be on
`origin/master`.
If either file is missing, remote publication is not set up.
Do not invent a workflow file, and do not run the desktop upload tasks.
`publish.yaml` stays `workflow_dispatch` for a person to retry by hand.
The agent does not call it.
`publish-from-tag.yaml` checks out this repository only.
It does not include sibling checkouts, so that build is already pins-only.
Do not add `-P` flags.

The release commit is one commit on a branch.
Its subject is `- release: x.y.z;`.
A follow-up commit on that branch may have another subject.
Open a pull request.
Do not push `master`.
Do not merge the pull request.
Do not run `/review`.
Do not write a review section in the pull request.
A release commit is not an implementation change.
The implementation-review paragraph does not apply.

`master` is a straight line.
Merge commits are disabled.
When the branch has one commit, rebase or squash lands that subject on a new SHA.
When the branch has more than one commit, the merge is a squash.
A rebase would put every commit on `master`.
The commit whose subject is `- release: x.y.z;` would then lack the follow-up, and that is the commit the tag points at.
The first line of the squash message is `- release: x.y.z;`.
GitHub appends ` (#<number>)` to that line in the squash dialog.
Leave that suffix.
Do not tell the person to delete it.
Chop that suffix off before comparing.
A body that GitHub appends is not part of the subject.
In the pull request, say that the person squash-merges and leaves the ` (#<number>)` GitHub put on the subject.

Wait until that commit is on `origin/master`.
Fetch `master` with `git fetch origin master:refs/remotes/origin/master`.
That does not move `refs/heads/master`.
Find the commit on `origin/master` whose first line, after chopping a trailing ` (#<number>)`, is `- release: x.y.z;`.
Stop if there is not exactly one.
Read the version property on that commit and stop if it is not `x.y.z`.
Create the annotated tag on that commit.
The tag name is `vx.y.z`.
The tag message is `x.y.z` and nothing else.
Push the tag.
Do not push `master`.
Do not move a tag that already exists.
Delete the branch this release opened, on origin.
A squash does not contain that tip.
The release commit on `origin/master` is that branch.
Delete it with `git push origin :refs/heads/<name>`.
Skip the name if it is already gone.
Do not delete any other branch.

```
git fetch origin master:refs/remotes/origin/master
git tag -a vx.y.z <sha> -m x.y.z
git push origin vx.y.z
git push origin :refs/heads/<name>
```

Pushing the tag starts the workflow named in `publish-tag.yaml`.
Do not dispatch a workflow.
A 403 from `workflow_dispatch` is not the result of the release.
Do not hand the release back as commands for a person to run.

Wait for the run of the workflow file `publish-from-tag.yaml`.
The event is `workflow_run`.
The run is the one this tag push started.
That run id is the caller run id used below.
The tag SHA is the wrong filter for this caller run.
It selects `publish-tag.yaml`.
Do not use the tag SHA to select this caller run.
The tag SHA is the right filter for the `publish-tag.yaml` run whose actor login is reported below.
That wait GETs `/repos/{owner}/{repo}/actions/runs/{run_id}` on an interval.
The gap is short.
It is not the length of the approval.
Do not use `gh run watch`.
That command waits until the run completes and would hold the VM through the approval click.
After each such GET, read `status` and `conclusion`.
The run object has no jobs.
If that GET is not HTTP 200, it is not `waiting` and it is not `completed`.
Do not print that body.
Wait the gap and GET the run object again.
Do not read the rest of this tail on that response.
If `status` is `queued`, `in_progress`, `requested`, or `pending`, wait the gap and GET the run object again.
Do not read the rest of this tail on that response.
If `status` is `waiting`, stop the interval.
Stopping the interval is not the end of this procedure.
Do not continue until the run leaves `waiting`.
Do not GET jobs on this exit.
The pending-deployments read is only this exit.
It is the read under "If the interval stopped because `status` is `waiting`" below.
Do not end the procedure on this exit before that read.
If `status` is `completed`, stop the interval and read `conclusion`.
If `conclusion` is `failure`, `cancelled`, `timed_out`, or `startup_failure`, the run has failed: do not say the
approval line, do not GET pending deployments, and stop.
If `conclusion` is `success` or `skipped`, one GET of `/repos/{owner}/{repo}/actions/runs/{run_id}/jobs` is allowed.
Do not retry that jobs GET.
Do not print that response body.
If `conclusion` is `success` or `skipped` and that jobs GET is not HTTP 200, report the run status, the conclusion, and
the HTTP status, do not say the approval line, do not GET pending deployments, and stop.
If `conclusion` is `success` or `skipped` and job `resolve` has `conclusion` `skipped`, nothing was uploaded, so report
the actor login from the `publish-tag.yaml` run selected by the tag SHA, do not say the approval line, do not GET
pending deployments, and stop.
If `conclusion` is `success` or `skipped` and job `resolve` does not have `conclusion` `skipped`, report the run status
and the conclusion, do not say the approval line, do not GET pending deployments, and stop.
If `status` is `completed` and `conclusion` is not `failure`, `cancelled`, `timed_out`, `startup_failure`, `success`, or
`skipped`, report the run status and the conclusion, do not say the approval line, do not GET pending deployments, and
stop.
A Central library (`podvalCentral=true`) is two jobs in that run.
The first runs `nmcpZipAggregation` and `publishAggregationToCentralPortal` and records the deployment id.
The job summary line is `Central deployment id: `.
The second job reads that id and runs `nmcpPublishDeployment`.
A Portal plugin (the `com.gradle.plugin-publish` case above) is one job.
Each of those jobs waits for approval on the `publish` environment.
The agent does not approve.
If the interval stopped because `status` is `waiting`, read pending deployments once.
That read is `GET /repos/{owner}/{repo}/actions/runs/{run_id}/pending_deployments` for that same caller run id.
Do not retry that GET.
Do not print the response body.
Do not read `wait_timer`.
Do not POST the pending-deployment approval, even when `current_user_can_approve` is true, and do not pass a comment.
If the HTTP status is not 200, that is not an empty list and that is not approval, so report the run status and the HTTP
status, do not say the approval line, and stop.
If the HTTP status is 200 and an entry has `environment.name` `publish`, the last message is the following sentence and
nothing else.

```
Approval is needed on the `publish` environment: https://github.com/<owner>/<repo>/actions/runs/<run_id>.
```

That page has Review deployments.
The URL in that sentence uses that same caller run id.
Do not put a deployment id in that sentence.
Do not print environment secrets.
If the HTTP status is 200 and the list is empty, that is not a failed run and is not the approval line, so report the
run status and the HTTP status, do not classify it as `guard` or as the concurrency queue, do not invent a second run
id, and stop.
If the HTTP status is 200 and the list is not empty and no entry has `environment.name` `publish`, do not say the
approval line, report the run status and the HTTP status, and stop.
Do not resume after the publish environment wait.
Do not poll until the run leaves `waiting`.
Do not start a second agent.
Do not keep the cloud VM up until the click.
After the click, the workflow continues without the agent.
The forbidden poll is the one that stays up until the click or until the POM check finishes.
The status interval above is not that poll.
The pending-deployments read is not the POM check.
The poll in the pinned workflow is the POM check.
The release does not search `/agent/repos`, does not open a pin pull request, and does not dispatch the weekly job.
GitHub's email to the required reviewer remains the alert when the chat is closed.
The agent and the Bot do not replace that mail.
