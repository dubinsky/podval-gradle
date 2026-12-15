---
name: release
description: >
  Cut a release of one of Leonid's libraries: changelog, version, annotated tag,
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
`includeBuild` runs only when that path is a directory containing `settings.gradle`, so the missing path leaves the published coordinate in place.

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
Request `https://repo1.maven.org/maven2/<group>/<artifactId>/<version>/<artifactId>-<version>.pom`, with each `.` in the group turned into `/`.
HTTP 200 on each of those POMs is the check.
A 404 from a path built out of a directory name is the wrong coordinate.
Run `./gradlew nmcpPublishDeployment -PnmcpDeploymentId=…` only after a release of that deployment is requested.

A build that applies `com.gradle.plugin-publish`, and whose `gradle.properties` has no `podvalCentral=true`, publishes
a Gradle plugin to the Plugin Portal.
It reads `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`.
Publish with `./gradlew publishPlugins` and the same `-P` flags as the gate.
Do not run the nmcp tasks there.

The changelog and the annotated tag are the release record.
After the repo1 check succeeds, set this version in each consumer that pins the previous one.
Commit that on the consumer's local master.
Do not push.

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
Before pushing the tag, `publish-tag.yaml` must be in the release commit and `publish-from-tag.yaml` must be on `origin/master`.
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
Do not tell Leonid to delete it.
Chop that suffix off before comparing.
A body that GitHub appends is not part of the subject.
In the pull request, say that he squash-merges and leaves the ` (#<number>)` GitHub put on the subject.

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

Wait for the run of the workflow named in `publish-from-tag.yaml`.
If the resolve job was skipped, nothing was uploaded, so report the actor login from the tag-push run and stop.
If the run failed, stop.
A Central library (`podvalCentral=true`) is two jobs in that run.
The first runs `nmcpZipAggregation` and `publishAggregationToCentralPortal` and records the deployment id.
The job summary line is `Central deployment id: `.
The second job reads that id and runs `nmcpPublishDeployment`.
A Portal plugin (the `com.gradle.plugin-publish` case above) is one job.
Each of those jobs waits for approval on the `publish` environment.
The agent does not approve.
Reporting that wait is not the end of the release.
The run that reports it is finished.
An approval does not resume that run.
A later message starts a new run in this repository.
The version `x.y.z` is the version that message names.
The prompt names the repository and `x.y.z`.
Use that pair.
Do not look for a tag when the message names the version.
If the message names the repository and not the version, take the version from the newest annotated tag on `origin/master`.
Fetch `origin/master` first.
A tag counts when it is annotated, it is reachable from `origin/master`, and the peeled commit's first line, after chopping a trailing ` (#<number>)`, is `- release: <that version>;`.
The version inside that subject is the version of that tag.
Newest means the peeled commit that is the latest on `origin/master`.
Every other such commit is its ancestor.
`master` is a straight line, so that commit is the one closest to the tip.
Stop if there is no such tag.
Do not stop because the repository has more than one annotated tag.
xml has `v0.1.0` through `v0.10.0`.
That set is not a reason to stop.
That run does not cut another version, push another tag, or upload again.
It does not dispatch a workflow.
It does not approve.
Read the run of the workflow named in `publish-from-tag.yaml` before any GET.
If the `resolve` job was skipped, nothing was uploaded.
Stop.
A skipped `resolve` can still leave the workflow conclusion green.
That conclusion is not the check.
If the run failed, stop.
A Central library's caller jobs in that workflow are `upload` and `publish`.
`xml/.github/workflows/publish-from-tag.yaml` is that shape.
A Portal plugin's caller job is `portal`.
`scalajs-gradle/.github/workflows/publish-from-tag.yaml` has `resolve` and `portal`.
The called `publish-library.yaml` job id is also `publish`.
Do not look for a job named `publish` on the Portal caller.
If a caller job this library has is still waiting on the `publish` environment, stop.
Do not poll.
A Central library requires `upload` and `publish` both succeeded.
A Portal plugin requires `portal` succeeded.
Do not require a job the caller workflow does not have.

The secrets live on the GitHub environment `publish`.
That environment allows the default branch only.
A Central library's secrets are the four `ORG_GRADLE_PROJECT_*` names above.
A Portal plugin's secrets are `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET`.
The values are the ones the group `.envrc` exports for that checkout.
The workflow does not select a key file.

The release commit does not change a consumer's pin.
Do not run the desktop upload tasks.
Do not use Upload for this check.
Upload does not apply on a Cloud Agent.
A Central library (`podvalCentral=true`) is on Maven Central only when each POM below returns HTTP 200.
The Actions run succeeding is not that check.
Read the coordinates from the build files, not from the README, and not by running Gradle.
`gradle.properties` `version` is the version.
`build.gradle` `group` is the group.
`settings.gradle` `rootProject.name` and `project(...).name` are the project names.
A Maven publication that does not set `artifactId` uses the project name.
Each `gradlePlugin` plugin id adds the marker `<id>:<id>.gradle.plugin:<version>`.
Request `https://repo1.maven.org/maven2/<group>/<artifactId>/<version>/<artifactId>-<version>.pom`, with each `.` in the group turned into `/`.
A 404 from a path built out of a directory name is the wrong coordinate.
Stop and correct the path.
Do not wait on that 404.
A 404 on the correct coordinate is a wait.
GET each POM URL at most 120 times.
Sleep 60 seconds between attempts.
Do not sleep after the last attempt.
A failed request counts as one attempt.
Stop if any POM is not 200 after its 120th attempt, and report that URL and the last status.
Do not start a watcher, a background sleep, or another process.
A later message runs this check again.
It does not republish.
A Portal plugin (the `com.gradle.plugin-publish` case above, with no `podvalCentral=true`) has no repo1 POM.
The caller job `portal` succeeding, and `resolve` not skipped, means `publishPlugins` finished.
Do not call that job `publish`.
Do not GET repo1 for that plugin.
The Plugin Portal serving each marker is the check.
Read each plugin id from the `gradlePlugin` block in the build files.
Do not read it from the README, and do not run Gradle.
The version is the version property.
The marker is `<id>:<id>.gradle.plugin:<version>`.
The group is the plugin id.
`build.gradle` `group` is the library module.
The artifact id is `<id>.gradle.plugin`.
Request `https://plugins.gradle.org/m2/<group>/<artifactId>/<version>/<artifactId>-<version>.pom`, with each `.` in the group turned into `/`.
A 404 from a path built out of a directory name, or out of `build.gradle` `group`, is the wrong coordinate.
Stop and correct the path.
Do not wait on that 404.
A 404 on the correct coordinate is a wait.
GET each POM URL at most 120 times.
Sleep 60 seconds between attempts.
Do not sleep after the last attempt.
A failed request counts as one attempt.
Stop if any POM is not 200 after its 120th attempt, and report that URL and the last status.
Do not start a watcher, a background sleep, or another process.
A later message runs this check again.
It does not republish.
HTTP 200 on each of those POMs is the check.
Then open its pin pull requests the same way as a Central library.

The previous version is the next `## [a.b.c]` heading after `## [x.y.z]` in `CHANGELOG.md`.
Ignore `## [Unreleased]`.
In file order that heading is below the release just cut.
`## [Unreleased]` is the heading above it, and it is not a version.
Do not read the previous version from the README.
Search `*.gradle` files in the clones for a same-line hit.
A hit is one line whose coordinate is a Maven `group:artifactId` from the POM list, or a plugin id from that list, and whose version on that same line is the previous version.
The plugin-id line is `id '<id>' version '<previous>'` in `settings.gradle` or `build.gradle`.
Do not search for the marker artifact `<id>.gradle.plugin`.
A line with no version, such as `id 'org.podval.conventions'` with the version only on the settings plugin, is not a hit.
Ignore changelog prose and README examples.
`opentorah.org/CHANGELOG.md` still has old `Pin xml` bullets under `## [Unreleased]`.
Those are not hits.
These trees have no version-catalog pin and no `gradle.properties` indirection for these coordinates.
Same-line version only.
Do not invent a catalog lookup.
The search reads the working tree after the start pull.
Update stale builds is on and the threshold is 0, so that pull moves each clone to the current default-branch tip before this search.
Do not read the Build snapshot SHA.
The clones are the checkouts under `/agent/repos`.
Do not clone a repository that is not already there.
Do not run the consumer's Gradle.
Do not search the library repository being released.
For xml `0.9.1` the hits were `implementation 'org.podval:org.podval.xml:0.9.1'` in `dubinsky/site-publisher` `publisher/build.gradle` and `api 'org.podval:org.podval.xml:0.9.1'` in `opentorah/opentorah` `core/build.gradle`.
That pair is one shape.
Another shape is `id 'org.podval.conventions.settings' version '0.6.0'` and `id 'org.podval.tools.site-publisher' version '0.13.0'`.
`podval-gradle` publishes plugin ids and no consumer pins its Maven module the way xml is pinned.
A pin of a different library is not this release.
One pull request per consumer repository may change every hit in that repository.

Podval infra, OpenTorah infra, and CognoMath infra are consumers when they have a hit, and they are not consumers when they do not.
Do not skip them only because the library is not `org.podval.tools.pulumi`.
Do not open an infra pull request when the post-pull tree has no hit.
An xml release has no hit there.
A pulumi release does: `implementation 'org.podval.tools:org.podval.tools.pulumi:0.7.0'` in each infra `build.gradle`.
A podval-gradle release does: `id 'org.podval.conventions.settings' version '0.6.0'` in each infra `settings.gradle`.
Open one pull request per infra repository that has a hit.
Do not merge it.
Merging one of those repositories runs `pulumi up --yes`.
That pull request's CI does not run `pulumi preview`.
`pulumi/domain-infra/besom` is inside the pulumi repository.
`pulumi/settings.gradle` does not `include` that sample.
The only besom exception is a line for `org.podval.tools.pulumi` inside the pulumi repository.
The search already skips the library repository, so a pulumi release does not edit that line and does not edit any other file under `besom`.
Do not change it in the release commit.
The release commit does not change a consumer's pin.
A pin pull request in any other repository still changes every same-line hit, including under `besom`.
A podval-gradle release changes `id 'org.podval.conventions.settings' version '0.6.0'` in `pulumi/domain-infra/besom/settings.gradle` and the same line in `pulumi/settings.gradle`.

Naming the consumers is not the end.
For each other repository whose post-pull default branch still has a hit, set this version on every such line.
If the line is already this version, skip it.
If every hit in that repository is already this version, do not open a pull request.
That is the duplicate guard.
An open pull request that already sets this version is a second reason not to open another.
It is not what protects xml `0.10.0`.
Those two pull requests are merged, and `origin` already has `0.10.0`.
If that consumer has `## [Unreleased]` in `CHANGELOG.md`, add one bullet `Pin <rootProject.name> x.y.z.` under it.
Do not change the consumer's own version.
`<rootProject.name>` is `settings.gradle` `rootProject.name` of the library being released, not each artifact id.
One subject covers every line the pull request changes.
The commit subject is exactly `- chore: pin <rootProject.name> x.y.z;`.
For xml, `rootProject.name` is `org.podval.xml`, so the subject is `- chore: pin org.podval.xml 0.10.0;`.
For site-publisher it is `site-publisher`, and that one subject covers both `org.podval.tools.publisher` and `org.podval.tools.site-publisher`.
For podval-gradle it is `org.podval.conventions`, and that one subject covers the three plugin ids.
The branch is `pin-<rootProject.name>-x.y.z` in that consumer repository only.
The same branch name in two consumer repositories is fine.
Do not create that branch in the library repository.
This is not one includeBuild change, so it is not one shared feature branch across the library and the consumers.
Open a pull request in that consumer.
The pull request title is the commit subject.
Do not merge it.
Do not push that repository's `master`.
