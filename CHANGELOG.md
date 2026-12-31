# Changelog
All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/), and this project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.12.0] - 2026-12-31

- Git-only tag. Maven Central remains at 0.6.0.
- `org.podval.conventions` sets `scala.scalaVersion` from the `scalaVersion` Gradle property only when that property is present, so an earlier convention survives when the property is absent.

## [0.11.0] - 2026-12-28

- Git-only tag. Maven Central remains at 0.6.0.
- `org.podval.conventions.publish` uses `.convention(...)` for `gradlePlugin` `website`/`vcsUrl` and inherits
  `podvalPublish.gitHubRepository` from root `podvalPublish` in multi-project builds.
- `ConventionsExtension` matches exact or separator-delimited Java-output flags and validates
  `scalaCompilerParameters` atomically (rejecting `null` elements); `ConventionsSettingsExtension.acceptVersionIf`
  validates arguments eagerly; `CompositesManifest` uses `HashSet`s and a shared `Segments` helper.
- `org.podval.conventions` defers the `compileJavaEnabled` check to `afterEvaluate`, `ScalafmtConf` treats a
  blank `podvalGradleDir` as unset, and `MainJavaSources` tracks real paths to stop on symlink cycles.
- `composites.py` enforces workspace symlink-escape containment when reading the primary scratch manifest, and
  `composite_drift.py` / `dependency_updates.py` filter open tracking issues by title via `gh issue list --search`.
- `podvalPublish` identity fields fall back to the root project's `podvalPublish` extension and then to
  `podvalPublish.<field>` Gradle properties; `validatePodvalPublish` runs as part of `check`.
- `podval.jvmLanguageVersion(int)` and `addScalaCompilerParameters(String...)` /
  `removeScalaCompilerParameters(String...)` are added; `ScalaCompilerParameters` enforces Java-output flag
  rejection across all `List` mutation paths via `AbstractList`.
- `podvalSettings.acceptVersionIf` adds group- and module-prefix-scoped overloads, and `acceptBesomCoreVersions()`
  scopes to `org.virtuslab`.
- `ScalafmtConf` anchors on `settingsDirectory` and syncs `.scalafmt.conf` / `.gitignore` once per root project,
  `CompositesManifest` parses `repo` and `path` into typed records, `composites.py edges` emits derived relative
  paths for `bin/layout-composites`, `allowJdkRestrictedAccess()` is wired once from `ConventionsPlugin`, and
  `MainJavaSources` / `JavadocJarCopySpec` are extracted into package-private classes.
- Shared workflow tool checkout lives in `.github/actions/checkout-workflow-tools` (invoked via
  `$/.github/actions/checkout-workflow-tools`), `publish-library.yaml` reuses that checkout for POM polling,
  and `composite-integration.yml` pins `actions/checkout` to `v7.0.1`.
- `composite_drift.py` formats markers through a typed `Marker` dataclass and removes redundant comment fetches.
- `dependency_updates.py` and `composites.py` use typed `HookResult` and `PreflightState` dataclasses internally.
- `org.podval.conventions.publish` tracks `Implementation-Title`, `Implementation-Version`, and
  `Implementation-Vendor` as `jar` task inputs so changing `podvalPublish.name` or `podvalPublish.orgName`
  invalidates `jar`, rejects blank required `podvalPublish` fields, and uses `.convention(...)` across POM fields.
- `org.podval.conventions` strips the value argument of two-token `-release`, `--release`, and `-java-output-version`
  Scala compiler flags when merging `additionalParameters`, and `podval.scalaCompilerParameters` rejects `--release`.
- `org.podval.conventions.settings` logs a warning and skips `includeBuild` when a `*Dir` override property is blank.
- `dependency_updates.py` unquotes renamed paths after splitting on ` -> `, rejects caller-hook file edits on
  `none-applied` reports as well as `clean` reports, and updates `current.count` when restoring an up-to-date
  settings plugin marker.
- `ci.yml` strips trailing CR characters from `gradle-environment` lines.
- `composite_drift_test.py` checks that `composite-integration.yml` pins `actions/checkout` to a 40-character SHA
  instead of hard-coding the `v6.1.0` commit.
- `publish_poll.py` follows up to two redirects and counts a `200` only from the expected host.
  Plugin Portal main-artifact POMs, which redirect to `plugins-artifacts.gradle.org`, no longer poll for two hours.
  A Portal POM that redirects to Maven Central and answers `200` there is still not found on the Portal.
- `ConventionsExtension.NATIVE_ACCESS`, `UNSAFE_ACCESS`, and `restrictedAccessJvmArgs()` are public.
  `allowJdkRestrictedAccess()` still adds those two flags.
- The weekly dependency-updates hook runs when the Gradle report is clean.
  A caller hook may apply a leftover row, and it may also apply a version the Gradle report does not list.
- `composite-checkout` accepts `fetch-depth` for the primary checkouts. The default stays `1`.
  Dependency checkouts stay at `1`.
- README uses a live Maven Central badge and `<version>` in plugin snippets.
  `check` no longer runs `checkReadmeVersion`.

## [0.10.0] - 2026-12-23
- Git-only tag. Maven Central remains at 0.6.0.
- README documents that workflow pins track the latest annotated `v*` tag, including a git-only tag, even when Maven Central is a different version.
- `org.podval.conventions.settings` `includeBuild`s a present `scalajsGradleDir` checkout.
  It still skips `podvalGradleDir`.
  `pluginManagement` `includeBuild` of `scalajs-gradle` stays in `settings.gradle`.
- The README, the reusable drift reporter, and `composite_drift.py` name this closure's
  Composite build drift board: issue writes stay on `dubinsky/podval-gradle`, and the
  markers stay `public`, `podval-infra`, `opentorah-infra`, and `cognomath-infra`.
- The README `CI.yaml` paragraph names `./gradlew build`, the default `ci.yml` argument.
  `check` still runs as part of `build` and still runs the script tests.
- `bin/layout-composites` fails when a layout line is not empty, whitespace-only, a comment,
  or `owner/name` plus an absolute path.
  The error names the file and the line number.
- This repository's `podvalPublish` sets `orgName`, `orgUrl`, and `developerEmail`.
  `developerId`, `developerName`, `developerUrl`, and `developerTimezone` are set when the applied plugin has those
  properties.
  Published `0.6.0` does not.
  The `includeBuild` consumer test applies `org.podval.conventions.publish` and runs `jar` and
  `generatePomFileForLibraryPublication` against the in-tree plugin.
- When `podval.formatScala` is true and `podvalGradleDir` is unset, the shared `.scalafmt.conf` comes from the
  `podvalGradleDir` include in the settings directory's `.podval/composites.yml`, or from the file packaged in the
  plugin.
  The plugin no longer tries `../podval-gradle` or `../../../podval-gradle`.
- `.podval/composites.yml` parsers share a fixture corpus run by `./gradlew check`.
  Line breaks are CR, LF, and CRLF.
  `composites.py` no longer treats Unicode line separators as line breaks.
  Python blank lines, comments, indent, and scalar trim now follow the Java parser's whitespace rules.
- `dependency-updates.yml` edits Gradle coordinates, plugin pins, variables, and the wrapper.
  A caller can add executable `.podval/dependency-updates` for any remaining report rows.
  The hook receives the report and the generic result, and returns applied rows, remaining rows,
  extra allowed paths, and optional pull-request notes.
  The reusable workflow no longer contains caller-specific version editors.
- `./gradlew check` runs one TestKit consumer that `includeBuild`s this checkout and applies
  the in-tree `org.podval.conventions.settings` plugin the way a consumer does.
  That consumer also applies `org.podval.conventions.publish` and runs `jar` and
  `generatePomFileForLibraryPublication`.
- Offer reusable workflow `composite-integration-report.yml` for the weekly infra drift markers.
  The public weekly report job and that workflow share `composite_drift.py`.
  Callers pin the reusable workflow by peeled tag SHA after the next tag.
- README plugin coordinates name the last Maven Central release.
  `checkReadmeVersion` compares those coordinates and the consumer-pin sentence to the
  `settings.gradle` pin.
- `dependency-updates.yml` checks out the caller composite in `weekly` mode.
  `settings.gradle` can `includeBuild` `podval-gradle` `master` during the weekly job.
  The pull request still edits published coordinates in the caller.
  When `includeBuild` leaves the settings plugin marker out of the versions report, the job restores that pin from
  `settings.gradle` and Maven Central.
- `ci.yml` drops the unused `additional-gradle-arguments` input.
  Each non-blank `gradle-arguments` line is one `./gradlew` invocation, run sequentially in the same job.
  The job stops on the first failure, skips blank lines, keeps globbing off, and passes the input through `env`.
- `podvalSettings.acceptBesomCoreVersions()` registers the Besom `-core.` version predicate on `acceptVersionIf`.
- `bin/layout-composites` writes `$HOME/.gradle/gradle.properties` only when `PODVAL_CLOUD_ROOT` is set
  or `/agent` is a directory.
  `bin/cloud-install` refuses to run unless `/agent` is a directory.
- The README zinc sentence names Gradle 9.9.4, matching the wrapper.
- The README composite-checkout section documents the eight-repository checkout limit.
- `./gradlew check` runs the Python and shell script tests.
  `CI.yaml` no longer has a `Scripts` job.
- `ci.yml` checks out the composite with `$/.github/actions/composite-checkout`.
  `uses_pins.py` allows that self-repository reference.
- `configurationCacheOnHelp` runs `help --configuration-cache` twice and requires the second
  invocation to reuse the stored configuration cache.
- `publish-library.yaml` writes the Central deployment id, the Portal deployments URL, and the
  `publish.yaml` re-dispatch sentence to the step summary when `nmcpPublishDeployment` fails.
- `publish-library.yaml` runs one shared guard script from `job.workflow_sha` in both the guard job
  and the publish job.
- `publish-library.yaml` keeps `action` as `type: string`.
  `workflow_call` inputs cannot use `type: choice`; `choice` is `workflow_dispatch`-only.
  The shared guard still rejects any other value.
- `publish-library.yaml` and `dependency-updates.yml` take optional `java-version` (default `25`).
  `composite-integration.yml` stays Java 25.
- When `podval.formatScala` is true, the shared `.scalafmt.conf` comes from a local checkout or from the file packaged
  in the plugin.
  A set `podvalGradleDir` that is not a checkout with that file fails and names the property and the resolved path.
  The plugin no longer downloads the conf from `master`.
  When `formatScala` is true, a set `podvalScalafmtConfUrl` fails.
- `org.podval.conventions.settings` logs a skipped library `includeBuild` with the property name and resolved path.
  A derived missing path logs at `info`.
  A set `*Dir` property whose path is missing logs at `warn`.
- `podval.scalaCompilerParameters` rejects a `-release` or `-java-output-version` entry when the list is edited.
  `add` and `remove` still work.
- A `javadocJar` that `com.gradle.plugin-publish` already created is still switched to ScalaDoc.
  The internal CopySpec retarget stays the fallback when that task already exists.
- `podvalPublish` requires `orgName`, `orgUrl`, `developerId`, `developerName`, `developerEmail`, and `developerUrl`.
  `developerTimezone` is optional and is omitted from the POM when unset.
  The plugin no longer defaults organization or developer identity.
  The jar manifest still takes `Implementation-Vendor` from `orgName`.
- `podvalPublish.gitHubRepository` must be exact `owner/name`.
  Each segment matches `[A-Za-z0-9._-]+` and is not `.` or `..`.
  URLs, extra slashes, empty segments, and surrounding whitespace fail.
- `podvalCentral` is trimmed.
  Unset, blank, and `false` (any case) leave Central publishing off.
  `true` (any case) turns it on.
  Any other non-empty value fails and names `podvalCentral` and the value.
- Third-party `uses:` lines in this repository's workflows and in `composite-checkout` are pinned to commit SHAs.
  Dependabot updates those pins in workflows and in `.github/actions/*` together.
  `./gradlew check` fails when an external `uses:` is not a 40-character commit SHA.
- `CI.yaml` grants `contents: read` on the workflow and on the Build job.
- `composite-checkout` sets `persist-credentials: false` on every checkout, including the scratch tree.
- `ci.yml` splits `gradle-arguments` on whitespace into a bash array.
  Each non-blank `gradle-environment` line must match `KEY=VALUE`.
- Pushing a `v*` tag no longer starts Maven Central or the Gradle Plugin Portal.
  `publish.yaml` (`workflow_dispatch` on `master`) is the publishing entry.
  Central keeps separate `upload` and `publish` dispatches, each with the `publish` environment approval.
  A git-only `v*` tag can mark a workflow change without publishing those artifacts.
- Reusable workflow `.github/workflows/ci.yml` checks out the composite, sets up Temurin Java
  and Gradle, and runs `./gradlew`.
  Inputs are `java-version` (default `25`), `gradle-arguments` (default `build`),
  and `gradle-environment` (default empty, `KEY=VALUE` lines).
  This repository's `CI.yaml` calls that workflow from `build`.
  Script tests run under `./gradlew check`.
- Callers look up the peeled commit of a `v*` tag.
  A post-tag commit no longer records workflow pin SHAs in this file or in `README.adoc`.
- `podvalPublish.name` defaults to `base.archivesName`.
  `base.archivesName` defaults to the project name.
  An explicit `podvalPublish.name` still wins.
  The composite job for `cross-compile-example` runs `./gradlew build`.

## [0.8.0] - 2026-12-16
- `org.podval.conventions.settings` skips `includeBuild` only when the include `property` is `podvalGradleDir` or
  `scalajsGradleDir`.
  The GitHub coordinates are not a skip list.
- When `podval.formatScala` is true and `podvalGradleDir` is unset, the shared `.scalafmt.conf` is taken from the
  checkout named by the `podvalGradleDir` include in the settings directory's `.podval/composites.yml`.
  A build with no manifest, or no such include, tries `../podval-gradle` and then `../../../podval-gradle`, both
  relative to that settings directory.
- `bin/layout-composites` accepts a derived relative of `../<segment>` or `../../<segment>/<segment>`.
  A segment matches `[A-Za-z0-9._-]+` and is not `.` or `..`.
  `Podval`, `OpenTorah`, and `CognoMath` are not an allow-list.

## [0.7.0] - 2026-12-15
- Callers pin `dependency-updates.yml`, `publish-library.yaml`, and `composite-checkout` to the peeled commit of the
  annotated tag.
  The dependency-updates issue names that tag when a newer `org.podval.conventions` coordinate is in the report.
  The SHA lines for a release are added to that version's changelog after the tag is created.
- chore: dependency updates
- Self-apply published `0.6.0`.
- After `nmcpPublishDeployment` (`action: publish`) and `publishPlugins` (`action: portal`), the publish job checks out
  `job.workflow_sha` and runs that SHA's `publish_poll.py`.
  The poll is not the copy of the script on the caller, and it is not whatever `master` says at run time.
  `action: upload` does not run the step.
- `dependency-updates.yml` opens or updates one pull request on branch `dependency-updates` and does not merge.
  A caller that wants that pull request grants `contents: write`, `pull-requests: write`, and `issues: write` on the
  workflow and on the calling job.
- `.podval/composites.yml` accepts any owner and any repository name, and any two-segment path, when each segment
  matches `[A-Za-z0-9._-]+` and is not `.` or `..`.
  The owner is no longer limited to `dubinsky`, `opentorah`, and `cognomath`.
  The path root is no longer limited to `Podval`, `OpenTorah`, and `CognoMath`.
  Commit `439c9f9`.

Workflow pins for tag `v0.7.0`.
The commit is `v0.7.0^{}` = `0fc3eeb397f3a1e9b14e6e9d910cd5a9609b4140`.

```yaml
uses: dubinsky/podval-gradle/.github/workflows/publish-library.yaml@0fc3eeb397f3a1e9b14e6e9d910cd5a9609b4140 # v0.7.0
uses: dubinsky/podval-gradle/.github/workflows/dependency-updates.yml@0fc3eeb397f3a1e9b14e6e9d910cd5a9609b4140 # v0.7.0
uses: dubinsky/podval-gradle/.github/actions/composite-checkout@0fc3eeb397f3a1e9b14e6e9d910cd5a9609b4140 # v0.7.0
```

## [0.6.0] - 2026-12-09
- `org.podval.conventions.settings` reads `.podval/composites.yml` from the settings directory and `includeBuild`s
  present library checkouts.
  It skips `podvalGradleDir` and `scalajsGradleDir`.
  `pluginManagement` includes stay in `settings.gradle`.
- `podval.formatScala` defaults to false.
  `podval { formatScala = true }` applies Spotless on that project.
  The root `.scalafmt.conf` is written and gitignored when a project opts in.
  If no Scala project opts in, the conf is not written and `.gitignore` is not changed.
- When `scala` is applied and `podval.formatScala` is true, Spotless 8.12.0 formats Scala with the shared
  `.scalafmt.conf`.
  A local `podval-gradle` checkout supplies the file.
  Otherwise the build downloads it from `master`.
  The plugin writes it to the repository root and gitignores it.
- `org.podval.conventions` does not set `scala.zincVersion`.
  Gradle's default applies (`1.12.0` on Gradle 9.9.3, `ScalaBasePlugin.DEFAULT_ZINC_VERSION`).
- `dependencyUpdates` rejects newer candidates of `org.scala-sbt` modules whose names start with `zinc_`.
  The selected version stays.
  The coordinate is omitted from `outdated.count`.
- Self-apply published `0.5.0`.
- When `java-gradle-plugin` is applied and `podval.compileJavaEnabled` is unset, `compileJava` stays enabled even if
  `sourceSets.main.java` is empty.
  `scalajs-gradle` schedules an empty `compileJava`, and `site-publisher/plugin` is covered.
  Explicit true or false still wins.
  Only the task named `compileJava` changes.
- The non-plugin check lists directory children and matches `getFilter()`'s `**/*.java`.
  Adding a `.java` file under an existing empty `src/main/java` invalidates a cached disable.

## [0.5.0] - 2026-11-24
- A `javadocJar` that `withJavadocJar()` already created is switched to ScalaDoc.
- Scala 2 compiles get `-feature` and `-release:N`.
  `-new-syntax`, `-language:strictEquality`, `-source:future`, and `-java-output-version` stay on Scala 3.
- Self-apply published `0.4.0`.
- chore: Gradle 9.9.1
- chore: Gradle 9.9.2
- The README `includeBuild` snippet has no `gradle.parent == null` guard.
  Nested checkouts keep their own `getOrElse` (`../../Podval/podval-gradle` and `../../../podval-gradle`).
- `org.podval.conventions.settings` adds `mavenCentral()` at `settingsEvaluated` only when the repository handler is
  still empty.
  A declared list keeps its order.
- `org.podval.conventions.publish` configures the ScalaDoc `javadocJar`, `withJavadocJar()`, and the `library`
  publication in `afterEvaluate`.
  `scala` or `java-gradle-plugin` and this plugin work in either order in the same build script.
  Applying `java-gradle-plugin` from a later `afterEvaluate` still fails with
  `Apply java-gradle-plugin or com.gradle.plugin-publish before org.podval.conventions.publish`.
- `compileJava` is disabled when `sourceSets.main.java` is empty.
  The convention is read when `compileJava` is configured.
  Explicit `podval.compileJavaEnabled` true or false wins.
  `compileTestJava` is not affected.
  Generated directories count only when their files are visible before `compileJava` is realized.
- `podvalPublish.gitHubRepository` may be the Gradle property `gitHubRepository`.
  An extension assignment wins.
  When both are absent, configuration still throws `podvalPublish.gitHubRepository is required (e.g. 'dubinsky/xml')`.

## [0.4.0] - 2026-11-09
- Self-apply published `0.3.0`.
- `io.github.ben-manes:gradle-versions-plugin` 0.67.0 and the Gradle wrapper 9.9.0.
- `podval.javaOutputVersion` is the Java platform version, emitted as `-java-output-version:N`, conventioned from
  `jvmLanguageVersion` until set.
  The compiler-parameter list no longer contains `-release`.
- Applying `org.podval.conventions.publish` before `scala` fails, so `javadocJar` is built from ScalaDoc.
- Stable keywords `RELEASE`, `FINAL`, and `GA` match a whole `.` or `-` component, so `1.0.0-legacy` is rejected.
  `podvalSettings.acceptVersionIf` keeps a non-stable version any hook accepts.
  The hook does not override a padded component such as `0.017` and does not change `available.preRelease`.
- `podval.compileJavaEnabled` defaults to true.
  Setting it to `false` disables that project's `compileJava` only, not `compileTestJava` and not the build's
  excluded-task list.
- `allowJdkRestrictedAccess()` replaces the JDK 25 restricted-access helper, with no alias.
  Flags still go on `JavaExec` (except `run`) and `Test`, and are merged into `applicationDefaultJvmArgs` so `run` and
  the start script see them.
- Jar manifest `Implementation-Title` comes from `podvalPublish.name`, which defaults to the project name.
- `useInMemoryPgpKeys` is still `String` on Gradle 9.9, so the key is stored in the configuration cache, and that is an
  accepted risk.

## [0.3.0] - 2026-10-20
- Self-apply published `0.2.0` and drop the explicit `com.gradleup.nmcp.settings`, `maven-publish`, and `signing` lines.
- `io.github.ben-manes:gradle-versions-plugin` 0.66.0 and the Gradle wrapper 9.8.2.
- `podval` extension: read `jvmLanguageVersion`, and add or remove `scalaCompilerParameters`.
- Zinc `1.12.1` is a convention on `scala.zincVersion`.
- The Java toolchain language version is installed with `convention` from `podval.jvmLanguageVersion`.
- **Breaking:** apply `java-gradle-plugin` or `com.gradle.plugin-publish` before `org.podval.conventions.publish` (`scalajs-gradle`).
  `library` is created for Java libraries and not for Gradle plugin projects.
- `allowJdk25RestrictedAccess()` opts this project into JDK 25 restricted-access JVM arguments on `JavaExec` and `Test`.

## [0.2.0] - 2026-10-07
- `org.podval.conventions.publish` applies `maven-publish` and `signing`.
- `org.podval.conventions.settings` applies `com.gradleup.nmcp.settings` 1.6.2 and the USER_MANAGED Central Portal block
  when `podvalCentral=true`.
- `org.podval.conventions.settings` applies `io.github.ben-manes.versions.settings` and the shared `rejectVersionIf`.
  The root project owns `dependencyUpdates`; other projects contribute partial results.
  `org.podval.conventions` no longer applies `io.github.ben-manes.versions`.
- Reusable workflow `.github/workflows/dependency-updates.yml` runs `dependencyUpdates` and keeps one GitHub issue,
  "Dependency updates available", open while a dependency update or a current-channel Gradle update exists.
  This repository calls it weekly from `dependency-updates-check.yml`.
- Consumers pin `org.podval.conventions.settings` `0.2.0` so CI works without `includeBuild`.
- Self-apply published `0.1.0` (pin on settings; conventions + publish from the same artifact); drop duplicated
  Foojay/DRM, versions filter, toolchain, POM, and signing.

## [0.1.0] - 2026-09-16
- First Maven Central publication (`org.podval.conventions:org.podval.conventions`; plugin markers for the three ids).
- Gradle plugins `org.podval.conventions.settings`, `org.podval.conventions`, and `org.podval.conventions.publish` (`org.podval.conventions`;
  plugin markers on Maven Central, not the Gradle Plugin Portal).
- `org.podval.conventions.settings`: Foojay toolchain resolver;
  `dependencyResolutionManagement { repositories { mavenCentral() } }`.
  Does not apply `com.gradleup.nmcp.settings`.
- `org.podval.conventions`: applies `io.github.ben-manes.versions` and shared `rejectVersionIf` (non-stable + padded
  numeric `0.017`).
  Java 25 toolchain when `java` is present.
  Scala 3 flags when `scala` is present (`-release:25`, `-new-syntax`, `-feature`, `-language:strictEquality`,
  `-source:future`); `scala.scalaVersion` from the `scalaVersion` Gradle property when set.
  Does not apply `java` or `scala`; does not skip `compileJava`.
- `org.podval.conventions.publish`: `javadocJar` from ScalaDoc before `withJavadocJar()`; `withSourcesJar()`; jar
  `duplicatesStrategy = EXCLUDE` and Implementation-* manifest; Maven publication POM (SCM, issues, CI, Apache-2.0,
  developer) and in-memory signing from `signingKey` / `signingPassword`.
  Creates a `library` publication unless `java-gradle-plugin` is applied.
  Sets `gradlePlugin.website` / `vcsUrl` from `gitHubRepository`.
  `podvalPublish { }` extension for per-repo POM fields.
- Dogfood with `pluginManagement { includeBuild }`, not `mavenLocal()`.
