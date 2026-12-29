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
Push the release commit and the tag together.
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
Publication starts when `publish.yaml` is dispatched on `master`.
Read its `name`.
Pushing the annotated tag does not publish.
Before dispatching, `publish.yaml` must be on `origin/master`.
If that file is missing, remote publication is not set up.
Do not invent a workflow file, and do not run the desktop upload tasks.
The dispatched build checks out this repository only.
It does not include sibling checkouts, so that build is already pins-only.
Do not add `-P` flags.

The release commit is one commit on a branch.
Its subject is `- release: x.y.z;`.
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

Pushing the tag does not start publication.
Dispatch `publish.yaml` on `master`.
A Central caller takes `tag`, `action` `upload`, and an empty `deployment_id`.
A Portal caller takes `tag`.
A 403 from `workflow_dispatch` is a failed release.
Do not hand the release back as commands for a person to run.

The default Cloud Agent GitHub credential can lack `actions: write`, which `workflow_dispatch` needs.
The person can provide a dispatch token as a runtime secret.
Its name is `PODVAL_GRADLE_DISPATCH_TOKEN_<OWNER>`.
`<OWNER>` is the owner in this checkout's `origin` URL (`github.com/<owner>/<repo>`), upper-cased, with each character
that is not a letter or a digit replaced by `_`.
The `origin` URL can carry credentials.
Take the owner from the path and do not print the URL.
When that variable is set and non-empty, put `GH_TOKEN="$PODVAL_GRADLE_DISPATCH_TOKEN_<OWNER>"` in front of each
`gh workflow run` below, on that command only.
Do not `export` it, do not use it for `git push` or for any other command, and do not print it, echo it, or write it to
a file.
When the variable is not set, run the commands as written.
After a 403, report whether the variable was set, never its value.
Say that the repository's Actions permission is missing, either on the Cloud Agent GitHub App or on the dispatch token.
`Grok.adoc`, section "Cloud agent secrets", is the person's setup.

```
gh workflow run publish.yaml --ref master -f tag=vx.y.z -f action=upload
gh workflow run publish.yaml --ref master -f tag=vx.y.z
```

Use the first command when `publish.yaml` has an `action` input.
Use the second command when it does not.

A Portal dispatch is the whole publication.
Skip the upload wait.

A Central upload is not a release.
Stay up for that upload run.
The person still approves the `publish` environment.
Do not approve.
Find the upload run with a public GET of
`/repos/{owner}/{repo}/actions/workflows/publish.yaml/runs`.
The upload run is the earliest `workflow_dispatch` whose `head_branch` is `master` and whose display title is
`Publish vx.y.z upload`.
Poll `/repos/{owner}/{repo}/actions/runs/{run_id}` until `status` is `completed`.
The gap is about one minute.
Stop if `conclusion` is not `success`.
GET `/repos/{owner}/{repo}/actions/runs/{run_id}/jobs`, then read that Publish job log.
The deployment id is the UUID in `Nmcp: deployment bundle '<id>' uploaded.`
Stop if that line is missing or not unique.
Then dispatch `publish.yaml` on `master` with `tag`, `action` `publish`, and that `deployment_id`.
That command takes the same dispatch-token prefix.

```
gh workflow run publish.yaml --ref master -f tag=vx.y.z -f action=publish -f deployment_id=<id>
```

The last message names the workflow in `publish.yaml`, names the tag `vx.y.z`, and links to that workflow file.

```
https://github.com/<owner>/<repo>/actions/workflows/publish.yaml
```

After the last dispatch, do not wait for that run id.
Do not say the approval sentence.
The agent does not approve the `publish` environment.
Do not resume.
Do not start a second agent.
Do not keep the cloud VM up across the last `publish` approval.

The release does not search `/agent/repos`, does not open a pin pull request, and does not dispatch the weekly job.
The poll in the pinned workflow is the POM check.
This procedure does not run that poll.

`Plan`, `Implement`, and `Release` stay the three prompts.
This section is the release path for Grok Web and for a Cloud Agent, including a start from the dashboard with no Bot.
GitHub's email to the required reviewer, and the Actions page for that workflow, are the alerts for each `publish`
approval.
A cloud agent stays up for a Central upload approval so it can read the deployment id.
It does not stay up across the later Central `publish` approval, or across a Portal approval.
The procedure ends with the workflow link.
