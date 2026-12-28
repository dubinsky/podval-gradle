package org.podval.conventions;

import groovy.json.JsonSlurper;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.jar.JarOutputStream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsSettingsPluginTest extends PluginTestSupport {

  @Test
  void settingsAppliesFoojayAndMavenCentral() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert pluginManager.hasPlugin('org.gradle.toolchains.foojay-resolver-convention')
      assert pluginManager.hasPlugin('org.podval.conventions.settings')
      assert pluginManager.hasPlugin('io.github.ben-manes.versions.settings')
      assert !pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      gradle.settingsEvaluated { evaluated ->
        def repositories = evaluated.dependencyResolutionManagement.repositories
        assert repositories.size() == 1
        assert repositories[0].name == 'MavenRepo'
        assert repositories[0].url.toString() == 'https://repo.maven.apache.org/maven2/'
      }
      rootProject.name = 'settings-test'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void configurationCacheReusesMavenCentralWhenHandlerEmpty() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert pluginManager.hasPlugin('org.gradle.toolchains.foojay-resolver-convention')
      assert pluginManager.hasPlugin('org.podval.conventions.settings')
      assert pluginManager.hasPlugin('io.github.ben-manes.versions.settings')
      assert !pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      gradle.settingsEvaluated { evaluated ->
        def repositories = evaluated.dependencyResolutionManagement.repositories
        assert repositories.size() == 1
        assert repositories[0].name == 'MavenRepo'
        assert repositories[0].url.toString() == 'https://repo.maven.apache.org/maven2/'
      }
      rootProject.name = 'settings-test'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void declaredRepositoriesAreNotPrepended() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      dependencyResolutionManagement {
        repositories {
          maven {
            url = 'https://maven-central.storage-download.googleapis.com/maven2/'
          }
          mavenCentral()
        }
      }
      gradle.settingsEvaluated { evaluated ->
        def repositories = evaluated.dependencyResolutionManagement.repositories
        assert repositories*.name == ['maven', 'MavenRepo']
        assert repositories[0].name != 'MavenRepo'
        assert !repositories*.name.contains('MavenRepo2')
        assert repositories*.url*.toString() == [
          'https://maven-central.storage-download.googleapis.com/maven2/',
          'https://repo.maven.apache.org/maven2/'
        ]
      }
      rootProject.name = 'declared-repos'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void nonEmptyHandlerWithoutMavenCentralIsLeftAlone() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      dependencyResolutionManagement {
        repositories {
          mavenLocal()
        }
      }
      gradle.settingsEvaluated { evaluated ->
        def repositories = evaluated.dependencyResolutionManagement.repositories
        assert repositories*.name == ['MavenLocal']
      }
      rootProject.name = 'maven-local-only'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void centralPortalWhenPodvalCentralIsTrue() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      """
      podvalCentral=true
      mavenCentralUsername=the-user
      mavenCentralPassword=the-password
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      def portal = [:]
      nmcpSettings.centralPortal { options ->
        portal.type = options.publishingType.get()
        portal.username = options.username.get()
        portal.password = options.password.get()
      }
      assert portal.type == 'USER_MANAGED'
      assert portal.username == 'the-user'
      assert portal.password == 'the-password'
      rootProject.name = 'central-test'
      """
    );
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      assert pluginManager.hasPlugin('com.gradleup.nmcp.aggregation')
      assert pluginManager.hasPlugin('com.gradleup.nmcp')
      """
    );
    BuildResult result = runner(
      "help",
      "--configuration-cache",
      "-PmavenCentralUsername=the-user",
      "-PmavenCentralPassword=the-password"
    ).build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void centralPortalStaysOffUnlessPropertyIsTrue() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "podvalCentral=false\n",
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert !pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      rootProject.name = 'central-off'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void centralPortalWhenPodvalCentralIsTrueIgnoringCase() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      """
      podvalCentral=TRUE
      mavenCentralUsername=the-user
      mavenCentralPassword=the-password
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      rootProject.name = 'central-true-case'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void centralPortalStaysOffWhenPodvalCentralIsFalseIgnoringCase() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "podvalCentral=FALSE\n",
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert !pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      rootProject.name = 'central-false-case'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void centralPortalStaysOffWhenPodvalCentralIsBlank() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "podvalCentral=   \n",
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      assert !pluginManager.hasPlugin('com.gradleup.nmcp.settings')
      rootProject.name = 'central-blank'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void centralPortalRejectsUnknownPodvalCentralValue() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "podvalCentral=yes\n",
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      rootProject.name = 'central-invalid'
      """
    );
    writeBuild("plugins { id 'org.podval.conventions' }\n");
    BuildResult result = runner("help", "--configuration-cache").buildAndFail();
    assertTrue(result.getOutput().contains("podvalCentral"), result.getOutput());
    assertTrue(result.getOutput().contains("yes"), result.getOutput());
  }

  @Test
  void versionsReportIsRootOnly() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'lib'
      rootProject.name = 'versions-layout'
      """
    );
    writeBuild(
      """
      plugins {
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert rootProject.tasks.names.contains('dependencyUpdates')
        def lib = rootProject.project(':lib')
        assert !lib.tasks.names.contains('dependencyUpdates')
        assert lib.tasks.names.contains('partialDependencyUpdates')
      }
      """
    );
    Files.createDirectories(projectDir.resolve("lib"));
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void acceptHookOnSubprojectReport() throws IOException {
    writeFakeWidgetRepo();
    Files.createDirectories(projectDir.resolve("lib"));
    writeBuild("");
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
      }
      dependencies {
        implementation 'com.example.fake:widget:9.0.0-core.0.4'
      }
      """,
      StandardCharsets.UTF_8
    );
    writeAcceptHookSettings(true);
    BuildResult withHook = dependencyUpdates();
    assertTrue(withHook.getOutput().contains("BUILD SUCCESSFUL"), withHook.getOutput());
    Path report = projectDir.resolve("build/dependencyUpdates/report.json");
    assertTrue(Files.isRegularFile(report), withHook.getOutput());
    assertEquals(
      "9.0.0-core.0.5",
      availableRelease(report, "com.example.fake", "widget"),
      Files.readString(report)
    );
    // The weekly workflow passes no --revision. The default is milestone, which files the same
    // candidate under available.milestone and leaves available.release null.
    BuildResult defaultRevision = runner("dependencyUpdates", "--output-formatter=json").build();
    assertTrue(defaultRevision.getOutput().contains("BUILD SUCCESSFUL"), defaultRevision.getOutput());
    assertEquals(
      "9.0.0-core.0.5",
      outdatedAvailable(report, "com.example.fake", "widget"),
      Files.readString(report)
    );

    runner("help", "--configuration-cache").build();
    BuildResult cached = runner("help", "--configuration-cache").build();
    assertTrue(cached.getOutput().contains("Reusing configuration cache."), cached.getOutput());

    writeAcceptHookSettings(false);
    BuildResult withoutHook = dependencyUpdates();
    assertTrue(withoutHook.getOutput().contains("BUILD SUCCESSFUL"), withoutHook.getOutput());
    assertNull(
      availableRelease(report, "com.example.fake", "widget"),
      Files.readString(report)
    );
  }

  @Test
  void acceptBesomCoreVersionsOnSubprojectReport() throws IOException {
    writeFakeWidgetRepo();
    writeFakeCoreModule("org.virtuslab", "besom-gcp_3");
    Files.createDirectories(projectDir.resolve("lib"));
    writeBuild("");
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
      }
      dependencies {
        implementation 'org.virtuslab:besom-gcp_3:9.0.0-core.0.4'
        implementation 'com.example.fake:widget:9.0.0-core.0.4'
      }
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      podvalSettings {
        acceptBesomCoreVersions()
      }
      def widgetRepo = uri('repo')
      dependencyResolutionManagement {
        repositories {
          exclusiveContent {
            forRepository {
              maven { url = widgetRepo }
            }
            filter {
              includeModule('org.virtuslab', 'besom-gcp_3')
              includeModule('com.example.fake', 'widget')
            }
          }
        }
      }
      include 'lib'
      rootProject.name = 'besom-core-hook'
      """
    );
    BuildResult withHook = dependencyUpdates();
    assertTrue(withHook.getOutput().contains("BUILD SUCCESSFUL"), withHook.getOutput());
    Path report = projectDir.resolve("build/dependencyUpdates/report.json");
    assertTrue(Files.isRegularFile(report), withHook.getOutput());
    assertEquals(
      "9.0.0-core.0.5",
      availableRelease(report, "org.virtuslab", "besom-gcp_3"),
      Files.readString(report)
    );
    assertNull(
      availableRelease(report, "com.example.fake", "widget"),
      Files.readString(report)
    );
  }

  @Test
  void acceptVersionIfCoordinateScoped() throws IOException {
    writeFakeWidgetRepo();
    writeFakeCoreModule("org.virtuslab", "besom-gcp_3");
    Files.createDirectories(projectDir.resolve("lib"));
    writeBuild("");
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
      }
      dependencies {
        implementation 'org.virtuslab:besom-gcp_3:9.0.0-core.0.4'
        implementation 'com.example.fake:widget:9.0.0-core.0.4'
      }
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      podvalSettings {
        acceptVersionIf('com.example.fake', 'wid') { it.contains('-core.') }
      }
      def widgetRepo = uri('repo')
      dependencyResolutionManagement {
        repositories {
          exclusiveContent {
            forRepository {
              maven { url = widgetRepo }
            }
            filter {
              includeModule('org.virtuslab', 'besom-gcp_3')
              includeModule('com.example.fake', 'widget')
            }
          }
        }
      }
      include 'lib'
      rootProject.name = 'scoped-hook'
      """
    );
    BuildResult withHook = dependencyUpdates();
    assertTrue(withHook.getOutput().contains("BUILD SUCCESSFUL"), withHook.getOutput());
    Path report = projectDir.resolve("build/dependencyUpdates/report.json");
    assertEquals(
      "9.0.0-core.0.5",
      availableRelease(report, "com.example.fake", "widget"),
      Files.readString(report)
    );
    assertNull(
      availableRelease(report, "org.virtuslab", "besom-gcp_3"),
      Files.readString(report)
    );
  }

  @Test
  void newerZincStaysCurrentOnDependencyUpdates() throws IOException {
    writeScalaSbtRepo();
    Files.createDirectories(projectDir.resolve("lib"));
    writeBuild("");
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
      }
      dependencies {
        implementation 'org.scala-sbt:zinc_2.13:1.12.0'
        implementation 'org.scala-sbt:compiler-bridge_2.13:1.12.0'
      }
      """,
      StandardCharsets.UTF_8
    );
    writeZincFilterSettings();
    // current rows have no available object, so --info is what shows 1.13.1 was rejected.
    BuildResult result = runner(
      "dependencyUpdates",
      "--output-formatter=json",
      "--revision=release",
      "--no-check-for-gradle-update",
      "--info"
    ).build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    Path report = projectDir.resolve("build/dependencyUpdates/report.json");
    assertTrue(Files.isRegularFile(report), result.getOutput());
    String reportText = Files.readString(report);
    Map<?, ?> zinc = reportDependency(report, "current", "org.scala-sbt", "zinc_2.13");
    assertNotNull(zinc, reportText);
    assertEquals("1.12.0", zinc.get("version"), reportText);
    assertNull(reportDependency(report, "outdated", "org.scala-sbt", "zinc_2.13"), reportText);
    assertNull(reportDependency(report, "unresolved", "org.scala-sbt", "zinc_2.13"), reportText);
    assertEquals(
      "1.13.1",
      outdatedAvailable(report, "org.scala-sbt", "compiler-bridge_2.13"),
      reportText
    );
    String output = result.getOutput();
    assertTrue(
      output.contains(
        "Selection of org.scala-sbt:zinc_2.13:1.13.1 rejected by component selection rule: Rejected by rejectVersionIf "
      ),
      output
    );
    assertFalse(
      output.contains(
        "Selection of org.scala-sbt:zinc_2.13:1.12.0 rejected by component selection rule: Rejected by rejectVersionIf "
      ),
      output
    );
    assertTrue(
      output.contains(
        "Selection of org.scala-sbt:zinc_2.13:1.12.0 rejected by component selection rule: Recorded as a fact; rejected so the walk records every candidate"
      ),
      output
    );
  }

  @Test
  void acceptVersionIfAnySpecKeepsTheVersion() {
    ConventionsSettingsExtension extension = new ConventionsSettingsExtension();
    assertFalse(extension.accepted("com.example", "widget", "1.0.0-RC1"));
    extension.acceptVersionIf(version -> version.contains("-core."));
    extension.acceptVersionIf(version -> version.contains("RC"));
    assertTrue(extension.accepted("com.example", "widget", "9.0.0-core.0.5"));
    assertTrue(extension.accepted("com.example", "widget", "1.0.0-RC1"));
    assertFalse(extension.accepted("com.example", "widget", "1.0.0-legacy"));
  }

  @Test
  void acceptBesomCoreVersionsKeepsTheBesomLineOnly() {
    ConventionsSettingsExtension extension = new ConventionsSettingsExtension();
    extension.acceptBesomCoreVersions();
    assertTrue(extension.accepted("org.virtuslab", "besom-gcp_3", "9.0.0-core.0.5"));
    assertTrue(extension.accepted("org.virtuslab", "besom-cloudflare_3", "6.20.0-core.0.5"));
    assertTrue(extension.accepted("org.virtuslab", "besom-random_3", "4.18.2-core.0.5"));
    assertFalse(extension.accepted("com.example", "widget", "9.0.0-core.0.5"));
    assertFalse(extension.accepted("org.virtuslab", "besom-gcp_3", "1.0.0-legacy"));
    assertFalse(extension.accepted("org.virtuslab", "besom-gcp_3", "0.017"));
    assertFalse(extension.accepted("org.virtuslab", "besom-gcp_3", "widget-core.1"));
    assertFalse(extension.accepted("org.virtuslab", "besom-gcp_3", "9.0.0-core."));
    assertFalse(extension.accepted("org.virtuslab", "besom-gcp_3", "9.0.0-core.0.5-SNAPSHOT"));
  }

  @Test
  void rejectNewerZincKeepsTheSelectedVersion() {
    assertTrue(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "zinc_2.13", "1.13.1", "1.12.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "zinc_2.13", "1.12.0", "1.12.0"
    ));
    assertTrue(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "zinc_2.12", "1.13.1", "1.12.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "zinc", "1.1.0", "1.0.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "compiler-bridge_2.13", "2.1.1", "1.12.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "compiler-interface", "2.1.1", "1.12.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "com.example", "zinc_2.13", "1.13.1", "1.12.0"
    ));
    assertFalse(ConventionsSettingsPlugin.rejectNewerZinc(
      "org.scala-sbt", "zinc_2.13", "1.13.1", null
    ));
  }

  private void writeFakeWidgetRepo() throws IOException {
    writeFakeCoreModule("com.example.fake", "widget");
  }

  private void writeFakeCoreModule(String group, String artifact) throws IOException {
    Path module = projectDir.resolve("repo/" + group.replace('.', '/') + "/" + artifact);
    for (String version : new String[] {"9.0.0-core.0.4", "9.0.0-core.0.5"}) {
      Path versionDir = module.resolve(version);
      Files.createDirectories(versionDir);
      Files.writeString(
        versionDir.resolve(artifact + "-" + version + ".pom"),
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <project>
          <modelVersion>4.0.0</modelVersion>
          <groupId>%s</groupId>
          <artifactId>%s</artifactId>
          <version>%s</version>
        </project>
        """.formatted(group, artifact, version),
        StandardCharsets.UTF_8
      );
      try (JarOutputStream ignored = new JarOutputStream(
        Files.newOutputStream(versionDir.resolve(artifact + "-" + version + ".jar"))
      )) {
        // Manifest only. The versions plugin resolves the jar.
      }
    }
    Files.writeString(
      module.resolve("maven-metadata.xml"),
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <metadata>
        <groupId>%s</groupId>
        <artifactId>%s</artifactId>
        <versioning>
          <latest>9.0.0-core.0.5</latest>
          <release>9.0.0-core.0.5</release>
          <versions>
            <version>9.0.0-core.0.4</version>
            <version>9.0.0-core.0.5</version>
          </versions>
          <lastUpdated>20261109000000</lastUpdated>
        </versioning>
      </metadata>
      """.formatted(group, artifact),
      StandardCharsets.UTF_8
    );
  }

  private void writeScalaSbtRepo() throws IOException {
    for (String artifact : new String[] {"zinc_2.13", "compiler-bridge_2.13"}) {
      Path module = projectDir.resolve("repo/org/scala-sbt").resolve(artifact);
      for (String version : new String[] {"1.12.0", "1.13.1"}) {
        Path versionDir = module.resolve(version);
        Files.createDirectories(versionDir);
        Files.writeString(
          versionDir.resolve(artifact + "-" + version + ".pom"),
          """
          <?xml version="1.0" encoding="UTF-8"?>
          <project>
            <modelVersion>4.0.0</modelVersion>
            <groupId>org.scala-sbt</groupId>
            <artifactId>%s</artifactId>
            <version>%s</version>
          </project>
          """.formatted(artifact, version),
          StandardCharsets.UTF_8
        );
        try (JarOutputStream ignored = new JarOutputStream(
          Files.newOutputStream(versionDir.resolve(artifact + "-" + version + ".jar"))
        )) {
          // Manifest only. The versions plugin resolves the jar.
        }
      }
      Files.writeString(
        module.resolve("maven-metadata.xml"),
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <metadata>
          <groupId>org.scala-sbt</groupId>
          <artifactId>%s</artifactId>
          <versioning>
            <latest>1.13.1</latest>
            <release>1.13.1</release>
            <versions>
              <version>1.12.0</version>
              <version>1.13.1</version>
            </versions>
            <lastUpdated>20261206041759</lastUpdated>
          </versioning>
        </metadata>
        """.formatted(artifact),
        StandardCharsets.UTF_8
      );
    }
  }

  private void writeZincFilterSettings() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      def scalaSbtRepo = uri('repo')
      dependencyResolutionManagement {
        repositories {
          exclusiveContent {
            forRepository {
              maven { url = scalaSbtRepo }
            }
            filter {
              includeModule('org.scala-sbt', 'zinc_2.13')
              includeModule('org.scala-sbt', 'compiler-bridge_2.13')
            }
          }
        }
      }
      include 'lib'
      rootProject.name = 'zinc-filter'
      """
    );
  }

  private void writeAcceptHookSettings(boolean acceptCore) throws IOException {
    String hook = acceptCore
      ? """
        podvalSettings {
          acceptVersionIf { it.contains('-core.') }
        }
        """
      : "";
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      """
      + hook
      + """
      def widgetRepo = uri('repo')
      dependencyResolutionManagement {
        repositories {
          exclusiveContent {
            forRepository {
              maven { url = widgetRepo }
            }
            filter {
              includeModule('com.example.fake', 'widget')
            }
          }
        }
      }
      include 'lib'
      rootProject.name = 'accept-hook'
      """
    );
  }

  private BuildResult dependencyUpdates() {
    // Default revision is milestone, which leaves available.release null.
    return runner(
      "dependencyUpdates",
      "--output-formatter=json",
      "--revision=release",
      "--no-check-for-gradle-update"
    ).build();
  }

  private static Map<?, ?> reportDependency(
    Path reportFile,
    String section,
    String group,
    String name
  ) {
    Object parsed = new JsonSlurper().parse(reportFile.toFile());
    if (!(parsed instanceof Map<?, ?> report)) {
      return null;
    }
    Object groupNode = report.get(section);
    if (!(groupNode instanceof Map<?, ?> sectionGroup)) {
      return null;
    }
    Object dependencies = sectionGroup.get("dependencies");
    if (!(dependencies instanceof Iterable<?> rows)) {
      return null;
    }
    for (Object row : rows) {
      if (!(row instanceof Map<?, ?> dependency)) {
        continue;
      }
      if (group.equals(dependency.get("group")) && name.equals(dependency.get("name"))) {
        return dependency;
      }
    }
    return null;
  }

  private static String availableRelease(Path reportFile, String group, String name) {
    Map<?, ?> versions = availableVersions(reportFile, group, name);
    if (versions == null) {
      return null;
    }
    Object release = versions.get("release");
    return release == null ? null : release.toString();
  }

  private static String outdatedAvailable(Path reportFile, String group, String name) {
    Map<?, ?> versions = availableVersions(reportFile, group, name);
    if (versions == null) {
      return null;
    }
    Object release = versions.get("release");
    if (release != null) {
      return release.toString();
    }
    Object milestone = versions.get("milestone");
    return milestone == null ? null : milestone.toString();
  }

  private static Map<?, ?> availableVersions(Path reportFile, String group, String name) {
    Object parsed = new JsonSlurper().parse(reportFile.toFile());
    if (!(parsed instanceof Map<?, ?> report)) {
      return null;
    }
    Object outdated = report.get("outdated");
    if (!(outdated instanceof Map<?, ?> outdatedGroup)) {
      return null;
    }
    Object dependencies = outdatedGroup.get("dependencies");
    if (!(dependencies instanceof Iterable<?> rows)) {
      return null;
    }
    for (Object row : rows) {
      if (!(row instanceof Map<?, ?> dependency)) {
        continue;
      }
      if (!group.equals(dependency.get("group")) || !name.equals(dependency.get("name"))) {
        continue;
      }
      Object available = dependency.get("available");
      if (!(available instanceof Map<?, ?> versions)) {
        return null;
      }
      return versions;
    }
    return null;
  }
}
