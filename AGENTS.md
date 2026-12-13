# podval-gradle

This repo's gate is `./gradlew check`.
It runs the tests and `checkReadmeVersion`.
A change to plugin code, plugin application order, or the plugin jar is not done until the checked-out consumers have
been tested too.
That procedure is the README section "Verify this repo and checked-out consumers".
A docs-only change does not need these runs.

## Release

After the annotated tag `vx.y.z`, and before any push, record the workflow pins on the desktop.
A Cloud Agent does not add this commit.
That path creates the tag later and does not push `master`.

```
PIN=$(git rev-parse "vx.y.z^{}")
test "$(git rev-parse "vx.y.z^{commit}")" = "$PIN"
git tag --points-at "$PIN" | grep -qx "vx.y.z"
```

`HEAD` is still the tagged commit.
Do not run `git diff --name-only vx.y.z^{} HEAD` before this commit.
That compares the tag to itself.

Under the changelog heading just cut, add a paragraph and a yaml fence.
The fence keeps pretty-print from wrapping the `uses` lines.
Order is publish, then dependency-updates, then composite-checkout.
The paragraph is: Workflow pins for tag `vx.y.z`.
The commit is `vx.y.z^{}` = `<PIN>`.
Copy these lines.
Do not pin a later commit that only updated this changelog.
The fence holds:

```
uses: dubinsky/podval-gradle/.github/workflows/publish-library.yaml@<PIN> # vx.y.z
uses: dubinsky/podval-gradle/.github/workflows/dependency-updates.yml@<PIN> # vx.y.z
uses: dubinsky/podval-gradle/.github/actions/composite-checkout@<PIN> # vx.y.z
```

In `README.adoc`, the first follow-up is the one whose pinning section still starts a block with "Until that changelog
block exists".
Delete that block, including its single dependency-updates example, through the end of that example.
It ends before "The shape of those three lines".
Replace it with the same three lines.
Add one sentence that the comment is valid only when the SHA is `vx.y.z^{}`.
Add one sentence that the README inside the tag still shows the previous pin, so copy from `master`, not from
`git checkout vx.y.z`.
On the weekly caller skeleton, change only the `dependency-updates.yml` `uses` line to `<PIN> # vx.y.z`.
Leave that skeleton as one job.

A later release does not search for the `v0.6.0` block.
Replace the three pinning-section lines whose comment is the previous tag, and that one skeleton line.
Leave the `<peeled>` shape example as written.
The changelog fence replaces the previous three changelog lines the same way.
Keep the sentence that `master` is the page to copy.

Do not add another `id 'org.podval.conventions…' version '…'` line.
The plugin-id lines stay on the version the release commit set.

Pretty-print `CHANGELOG.md` and `README.adoc` with `/home/dub/Podval/site-publisher/bin/pretty-print`.
Run `./gradlew checkReadmeVersion` once.

Before the commit, `git diff --name-only vx.y.z^{}` and `git status --porcelain` may name only `CHANGELOG.md` and
`README.adoc`.
The commit subject is `- release: x.y.z pins;`.
After the commit, the worktree is clean, and `git diff --name-only vx.y.z^{} HEAD` prints exactly those two names.
Desktop upload builds `HEAD`.
The GitHub workflow builds the tag.
This commit must not change anything the jar, the POM, or the plugin marker contains.
The release push sends the release commit, this commit, and the tag together.

After that tag is on `origin`, update the callers.
That change is not part of the release commit.
Use branch `workflow-pin-x.y.z` in the caller repositories.
Do not create that branch in this repository.
Move every `uses` line for `dubinsky/podval-gradle/.github` under `/home/dub/Podval`, `/home/dub/OpenTorah`, and
`/home/dub/CognoMath` onto `<PIN> # vx.y.z`.
Add `.github/dependabot.yml` here and in each of those repositories only after every such line in that repository is
already that peeled SHA with that comment:

```
version: 2
updates:
  - package-ecosystem: github-actions
    directory: /
    schedule:
      interval: weekly
      day: monday
```

`Podval/infra`, `OpenTorah/infra`, and `CognoMath/infra` add this ignore.
Do not ignore `dubinsky/podval-gradle`.

```
    ignore:
      - dependency-name: "dubinsky/pulumi/.github/workflows/pulumi-up.yaml"
```

If the first infra pull request still names that workflow, use the name from the pull request title.
Do not merge that pull request until the ignore matches it.
Do not change `src/`, `build.gradle`, or `gradle.properties` in the caller change.
