package org.podval.conventions;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsPublishPluginTest extends PluginTestSupport {

  @Test
  void publishPomFromExtension() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'maven-publish'
        id 'signing'
        id 'org.podval.conventions'
        id 'org.podval.conventions.publish'
      }
      description = 'Test library'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Podval XML'
        inceptionYear = '2026'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """
    );
    BuildResult result = runner("generatePomFileForLibraryPublication").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":generatePomFileForLibraryPublication").getOutcome());
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("<name>Podval XML</name>"), pom);
    assertTrue(pom.contains("<url>https://github.com/dubinsky/xml</url>"), pom);
    assertTrue(pom.contains("<inceptionYear>2026</inceptionYear>"), pom);
    assertTrue(pom.contains("<id>dub</id>"), pom);
    assertTrue(pom.contains("<name>Leonid Dubinsky</name>"), pom);
    assertTrue(pom.contains("<email>dub@podval.org</email>"), pom);
    assertTrue(pom.contains("<url>https://dub.podval.org</url>"), pom);
    assertTrue(pom.contains("<organization>Podval Group</organization>"), pom);
    assertTrue(pom.contains("<organizationUrl>https://www.podval.org</organizationUrl>"), pom);
    assertTrue(pom.contains("<timezone>-5</timezone>"), pom);
    assertTrue(pom.contains("<name>Podval Group</name>"), pom);
    assertTrue(pom.contains("<url>https://www.podval.org</url>"), pom);
    assertTrue(pom.contains("Apache-2.0"), pom);
    assertTrue(pom.contains("scm:git:https://github.com/dubinsky/xml.git"), pom);
  }

  @Test
  void publishExtensionOverridesForOpenTorah() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'maven-publish'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'opentorah/opentorah'
        orgName = 'Open Torah Project'
        orgUrl = 'https://www.opentorah.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@opentorah.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
        inceptionYear = '2018'
      }
      """
    );
    runner("generatePomFileForLibraryPublication").build();
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("<id>dub</id>"), pom);
    assertTrue(pom.contains("<name>Leonid Dubinsky</name>"), pom);
    assertTrue(pom.contains("<email>dub@opentorah.org</email>"), pom);
    assertTrue(pom.contains("<url>https://dub.podval.org</url>"), pom);
    assertTrue(pom.contains("<organization>Open Torah Project</organization>"), pom);
    assertTrue(pom.contains("<organizationUrl>https://www.opentorah.org</organizationUrl>"), pom);
    assertTrue(pom.contains("<timezone>-5</timezone>"), pom);
    assertTrue(pom.contains("<name>Open Torah Project</name>"), pom);
    assertTrue(pom.contains("<url>https://www.opentorah.org</url>"), pom);
    assertFalse(pom.contains("dub@podval.org"), pom);
  }

  @Test
  void publishAppliesMavenPublishAndSigning() throws IOException {
    writeSettingsWithConventions();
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
      tasks.register('assertPublishPlugins') {
        doLast {
          assert pluginManager.hasPlugin('maven-publish')
          assert pluginManager.hasPlugin('signing')
          assert publishing.publications.findByName('library') != null
        }
      }
      """
    );
    BuildResult result = runner("assertPublishPlugins").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertPublishPlugins").getOutcome());
  }

  @Test
  void publishRequiresGitHubRepository() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'maven-publish'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
      }
      """
    );
    BuildResult result = runner("generatePomFileForLibraryPublication").buildAndFail();
    assertTrue(
      result.getOutput().contains("podvalPublish.gitHubRepository is required"),
      result.getOutput()
    );
  }

  @Test
  void gitHubRepositoryFromGradleProperty() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "gitHubRepository=dubinsky/xml\n",
      StandardCharsets.UTF_8
    );
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'maven-publish'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """
    );
    BuildResult result = runner("generatePomFileForLibraryPublication").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":generatePomFileForLibraryPublication").getOutcome());
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("https://github.com/dubinsky/xml"), pom);
  }

  @Test
  void gitHubRepositoryExtensionOverridesProperty() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "gitHubRepository=other/repo\n",
      StandardCharsets.UTF_8
    );
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'maven-publish'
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
      """
    );
    BuildResult result = runner("generatePomFileForLibraryPublication").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":generatePomFileForLibraryPublication").getOutcome());
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("https://github.com/dubinsky/xml"), pom);
    assertFalse(pom.contains("other/repo"), pom);
  }

  @Test
  void gitHubRepositoryPropertyVisibleToSubproject() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'lib'
      rootProject.name = 'conventions-test'
      """
    );
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "gitHubRepository=dubinsky/xml\n",
      StandardCharsets.UTF_8
    );
    writeBuild("");
    Files.createDirectories(projectDir.resolve("lib"));
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """,
      StandardCharsets.UTF_8
    );
    BuildResult result = runner(":lib:generatePomFileForLibraryPublication").build();
    assertEquals(
      TaskOutcome.SUCCESS,
      result.task(":lib:generatePomFileForLibraryPublication").getOutcome()
    );
    String pom = Files.readString(
      projectDir.resolve("lib/build/publications/library/pom-default.xml")
    );
    assertTrue(pom.contains("https://github.com/dubinsky/xml"), pom);
  }

  @Test
  void configurationCacheReusesGitHubRepositoryProperty() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "gitHubRepository=dubinsky/xml\n",
      StandardCharsets.UTF_8
    );
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """
    );
    runner("generatePomFileForLibraryPublication", "--configuration-cache").build();
    BuildResult second = runner(
      "generatePomFileForLibraryPublication",
      "--configuration-cache"
    ).build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void publishOmitsTimezoneWhenUnset() throws IOException {
    writeSettingsWithConventions();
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
      }
      """
    );
    runner("generatePomFileForLibraryPublication").build();
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("<id>dub</id>"), pom);
    assertFalse(pom.contains("<timezone>"), pom);
  }

  @Test
  void jarRequiresOrgName() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
      }
      """
    );
    BuildResult result = runner("jar", "--configuration-cache").buildAndFail();
    assertTrue(result.getOutput().contains("podvalPublish.orgName is required"), result.getOutput());
  }

  @Test
  void jarRejectsBlankOrgName() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        orgName = '   '
      }
      """
    );
    BuildResult result = runner("jar").buildAndFail();
    assertTrue(result.getOutput().contains("podvalPublish.orgName is required"), result.getOutput());
  }

  @Test
  void jarRerunsWhenManifestIdentityChanges() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.0.0'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Initial Name'
        orgName = 'Initial Org'
      }
      """
    );
    BuildResult first = runner("jar").build();
    assertEquals(TaskOutcome.SUCCESS, first.task(":jar").getOutcome());
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.0.0'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Updated Name'
        orgName = 'Updated Org'
      }
      """
    );
    BuildResult second = runner("jar").build();
    assertEquals(TaskOutcome.SUCCESS, second.task(":jar").getOutcome());
    Path jar = projectDir.resolve("build/libs/conventions-test-1.0.0.jar");
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      assertEquals("Updated Name", jarFile.getManifest().getMainAttributes().getValue("Implementation-Title"));
      assertEquals("Updated Org", jarFile.getManifest().getMainAttributes().getValue("Implementation-Vendor"));
    }
  }

  @Test
  void pomRequiresOrgName() throws IOException {
    assertPomRequires("orgName", identityWithout("orgName"));
  }

  @Test
  void pomRequiresOrgUrl() throws IOException {
    assertPomRequires("orgUrl", identityWithout("orgUrl"));
  }

  @Test
  void pomRequiresDeveloperId() throws IOException {
    assertPomRequires("developerId", identityWithout("developerId"));
  }

  @Test
  void pomRequiresDeveloperName() throws IOException {
    assertPomRequires("developerName", identityWithout("developerName"));
  }

  @Test
  void pomRequiresDeveloperEmail() throws IOException {
    assertPomRequires("developerEmail", identityWithout("developerEmail"));
  }

  @Test
  void pomRequiresDeveloperUrl() throws IOException {
    assertPomRequires("developerUrl", identityWithout("developerUrl"));
  }

  @Test
  void gitHubRepositoryRejectsInvalidExtensionValue() throws IOException {
    assertInvalidGitHubRepository("not-a-repo", true);
    assertInvalidGitHubRepository("https://github.com/dubinsky/xml", true);
    assertInvalidGitHubRepository("dubinsky/xml/extra", true);
    assertInvalidGitHubRepository("dubinsky/", true);
    assertInvalidGitHubRepository("/xml", true);
    assertInvalidGitHubRepository("./xml", true);
    assertInvalidGitHubRepository("dubinsky/..", true);
    assertInvalidGitHubRepository(" dubinsky/xml", true);
    assertInvalidGitHubRepository("dubinsky/xml ", true);
  }

  @Test
  void gitHubRepositoryRejectsInvalidGradleProperty() throws IOException {
    // gradle.properties trims surrounding whitespace before the plugin sees the value.
    assertInvalidGitHubRepository("not-a-repo", false);
    assertInvalidGitHubRepository("https://github.com/dubinsky/xml", false);
    assertInvalidGitHubRepository("dubinsky/xml/extra", false);
    assertInvalidGitHubRepository("dubinsky/", false);
    assertInvalidGitHubRepository("/xml", false);
    assertInvalidGitHubRepository("./xml", false);
    assertInvalidGitHubRepository("dubinsky/..", false);
  }

  @Test
  void scalaJavadocJarBeforeWithJavadocJar() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'scala'
        id 'maven-publish'
        id 'org.podval.conventions'
        id 'org.podval.conventions.publish'
      }
      scala.scalaVersion = '3.9.0'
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
      tasks.register('assertJavadocJar') {
        doLast {
          def jar = tasks.named('javadocJar', Jar).get()
          assert jar.archiveClassifier.get() == 'javadoc'
          assert jar.taskDependencies.getDependencies(jar).any { it.name == 'scaladoc' }
          def javadocArtifacts = publishing.publications.library.artifacts.findAll { it.classifier == 'javadoc' }
          assert javadocArtifacts.size() == 1
          assert javadocArtifacts[0].buildDependencies.getDependencies(null).any { dep ->
            dep.name == 'scaladoc' || dep.taskDependencies.getDependencies(dep).any { it.name == 'scaladoc' }
          }
        }
      }
      """
    );
    BuildResult result = runner("assertJavadocJar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJavadocJar").getOutcome());
  }

  @Test
  void publishBeforeScalaUsesScalaDoc() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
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
      tasks.register('assertJavadocJar') {
        doLast {
          def jar = tasks.named('javadocJar', Jar).get()
          assert jar.archiveClassifier.get() == 'javadoc'
          assert jar.taskDependencies.getDependencies(jar).any { it.name == 'scaladoc' }
          def javadocArtifacts = publishing.publications.library.artifacts.findAll { it.classifier == 'javadoc' }
          assert javadocArtifacts.size() == 1
          assert javadocArtifacts[0].buildDependencies.getDependencies(null).any { dep ->
            dep.name == 'scaladoc' || dep.taskDependencies.getDependencies(dep).any { it.name == 'scaladoc' }
          }
        }
      }
      """
    );
    BuildResult result = runner("help", "assertJavadocJar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":help").getOutcome());
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJavadocJar").getOutcome());
    assertFalse(
      result.getOutput().contains(
        "Apply scala before org.podval.conventions.publish so javadocJar is built from ScalaDoc"
      ),
      result.getOutput()
    );
  }

  @Test
  void publishBeforeJavaGradlePluginDoesNotCreateLibrary() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'org.podval.conventions.publish'
        id 'java-gradle-plugin'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/scalajs-gradle'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      tasks.register('assertPublications') {
        doLast {
          assert publishing.publications.findByName('library') == null
          assert publishing.publications.findByName('pluginMaven') != null
        }
      }
      """
    );
    BuildResult result = runner("assertPublications").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertPublications").getOutcome());
  }

  @Test
  void userLibraryBesidePluginMavenIsNotConfiguredTwice() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/scalajs-gradle'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      publishing {
        publications {
          library(MavenPublication) {
            from components.java
          }
        }
      }
      tasks.register('assertPublications') {
        doLast {
          assert publishing.publications.findByName('library') != null
          assert publishing.publications.findByName('pluginMaven') != null
        }
      }
      """
    );
    BuildResult result = runner("assertPublications").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertPublications").getOutcome());
  }

  @Test
  void javaGradlePluginDoesNotCreateLibraryPublication() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'maven-publish'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Test Plugin'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      tasks.register('assertPublications') {
        doLast {
          assert publishing.publications.findByName('library') == null
          assert publishing.publications.findByName('pluginMaven') != null
        }
      }
      """
    );
    BuildResult result = runner("assertPublications").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertPublications").getOutcome());
  }

  @Test
  void javaGradlePluginAppliedFromLaterAfterEvaluateStillFails() throws IOException {
    writeSettingsWithConventions();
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
      afterEvaluate {
        apply plugin: 'java-gradle-plugin'
      }
      """
    );
    BuildResult result = runner("help").buildAndFail();
    assertTrue(
      result.getOutput().contains(
        "Apply java-gradle-plugin or com.gradle.plugin-publish before org.podval.conventions.publish"
      ),
      result.getOutput()
    );
  }

  @Test
  void preexistingJavadocJarStillFails() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions.publish'
      }
      tasks.register('javadocJar', Jar)
      """
    );
    BuildResult result = runner("help").buildAndFail();
    assertTrue(
      result.getOutput().contains(
        "Apply scala before org.podval.conventions.publish so javadocJar is built from ScalaDoc"
      ),
      result.getOutput()
    );
  }

  @Test
  void withJavadocJarBeforePublishUsesScalaDoc() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      java.withJavadocJar()
      apply plugin: 'org.podval.conventions.publish'
      scala.scalaVersion = '3.9.0'
      podvalPublish {
        gitHubRepository = 'dubinsky/scalajs-gradle'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      tasks.register('assertJavadocJar') {
        doLast {
          def jar = tasks.named('javadocJar', Jar).get()
          def dependencies = jar.taskDependencies.getDependencies(jar)*.name
          assert jar.archiveClassifier.get() == 'javadoc'
          assert dependencies.contains('scaladoc')
          assert !dependencies.contains('javadoc')
        }
      }
      """
    );
    BuildResult result = runner("assertJavadocJar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJavadocJar").getOutcome());
  }

  @Test
  void pluginPublishBeforePublishUsesScalaDoc() throws IOException {
    writeSettings(
      """
      pluginManagement {
        repositories {
          gradlePluginPortal()
          mavenCentral()
        }
      }
      plugins {
        id 'org.podval.conventions.settings'
      }
      rootProject.name = 'conventions-test'
      """
    );
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'com.gradle.plugin-publish' version '2.2.1'
        id 'org.podval.conventions.publish'
      }
      scala.scalaVersion = '3.9.0'
      podvalPublish {
        gitHubRepository = 'dubinsky/scalajs-gradle'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      tasks.register('assertJavadocJar') {
        doLast {
          def jar = tasks.named('javadocJar', Jar).get()
          def dependencies = jar.taskDependencies.getDependencies(jar)*.name
          assert jar.archiveClassifier.get() == 'javadoc'
          assert dependencies.contains('scaladoc')
          assert !dependencies.contains('javadoc')
        }
      }
      """
    );
    BuildResult result = runner("assertJavadocJar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJavadocJar").getOutcome());
  }

  @Test
  void pluginPublishBeforeScalaUsesScalaDoc() throws IOException {
    writeSettings(
      """
      pluginManagement {
        repositories {
          gradlePluginPortal()
          mavenCentral()
        }
      }
      plugins {
        id 'org.podval.conventions.settings'
      }
      rootProject.name = 'conventions-test'
      """
    );
    writeBuild(
      """
      plugins {
        id 'com.gradle.plugin-publish' version '2.2.1'
        id 'org.podval.conventions.publish'
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
      podvalPublish {
        gitHubRepository = 'dubinsky/scalajs-gradle'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      tasks.register('assertJavadocJar') {
        doLast {
          def jar = tasks.named('javadocJar', Jar).get()
          def dependencies = jar.taskDependencies.getDependencies(jar)*.name
          assert jar.archiveClassifier.get() == 'javadoc'
          assert dependencies.contains('scaladoc')
          assert !dependencies.contains('javadoc')
        }
      }
      """
    );
    BuildResult result = runner("assertJavadocJar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJavadocJar").getOutcome());
  }

  @Test
  void configurationCacheReusesScalaDocJavadocJar() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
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
      tasks.register('assertJavadocJar') {
        def jar = tasks.named('javadocJar', Jar).get()
        def classifier = jar.archiveClassifier.get()
        def jarDependsOnScaladoc = jar.taskDependencies.getDependencies(jar).any { it.name == 'scaladoc' }
        def publicationDependsOnScaladoc = publishing.publications.library.artifacts.any { artifact ->
          artifact.classifier == 'javadoc' && artifact.buildDependencies.getDependencies(null).any { dep ->
            dep.name == 'scaladoc' || dep.taskDependencies.getDependencies(dep).any { it.name == 'scaladoc' }
          }
        }
        doLast {
          assert classifier == 'javadoc'
          assert jarDependsOnScaladoc
          assert publicationDependsOnScaladoc
        }
      }
      """
    );
    BuildResult first = runner("assertJavadocJar", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, first.task(":assertJavadocJar").getOutcome());
    BuildResult second = runner("assertJavadocJar", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, second.task(":assertJavadocJar").getOutcome());
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void javaGradlePluginPomAndWebsiteFromExtension() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'maven-publish'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Test Plugin'
        inceptionYear = '2026'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      gradlePlugin {
        plugins {
          dummy {
            id = 'conventions.test.dummy'
            implementationClass = 'org.gradle.api.plugins.JavaLibraryPlugin'
          }
        }
      }
      """
    );
    BuildResult result = runner("generatePomFileForPluginMavenPublication").build();
    assertEquals(
      TaskOutcome.SUCCESS,
      result.task(":generatePomFileForPluginMavenPublication").getOutcome()
    );
    String pom = Files.readString(
      projectDir.resolve("build/publications/pluginMaven/pom-default.xml")
    );
    assertTrue(pom.contains("<name>Test Plugin</name>"), pom);
    assertTrue(pom.contains("<url>https://github.com/dubinsky/xml</url>"), pom);
  }

  @Test
  void implementationTitleUsesPublishName() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.2.3'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Podval XML'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """
    );
    BuildResult result = runner("jar").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":jar").getOutcome());
    Path jar = projectDir.resolve("build/libs/conventions-test-1.2.3.jar");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      assertEquals(
        "Podval XML",
        jarFile.getManifest().getMainAttributes().getValue("Implementation-Title")
      );
    }
  }

  @Test
  void implementationTitleUsesArchivesName() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.2.3'
      base.archivesName = 'mylib'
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
      """
    );
    BuildResult result = runner("jar", "generatePomFileForLibraryPublication").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":jar").getOutcome());
    Path jar = projectDir.resolve("build/libs/mylib-1.2.3.jar");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      assertEquals(
        "mylib",
        jarFile.getManifest().getMainAttributes().getValue("Implementation-Title")
      );
    }
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("<name>mylib</name>"), pom);
  }

  @Test
  void explicitPublishNameWinsOverArchivesName() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.2.3'
      base.archivesName = 'mylib'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        name = 'Podval XML'
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
        developerTimezone = '-5'
      }
      """
    );
    BuildResult result = runner("jar", "generatePomFileForLibraryPublication").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":jar").getOutcome());
    Path jar = projectDir.resolve("build/libs/mylib-1.2.3.jar");
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      assertEquals(
        "Podval XML",
        jarFile.getManifest().getMainAttributes().getValue("Implementation-Title")
      );
    }
    String pom = Files.readString(projectDir.resolve("build/publications/library/pom-default.xml"));
    assertTrue(pom.contains("<name>Podval XML</name>"), pom);
  }

  @Test
  void configurationCacheReusesJarAndPom() throws IOException {
    writeJarAndPomBuild();
    runner("jar", "generatePomFileForLibraryPublication", "--configuration-cache").build();
    BuildResult second = runner(
      "jar",
      "generatePomFileForLibraryPublication",
      "--configuration-cache"
    ).build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    Path jar = projectDir.resolve("build/libs/conventions-test-1.2.3.jar");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      assertEquals(
        "conventions-test",
        jarFile.getManifest().getMainAttributes().getValue("Implementation-Title")
      );
    }
  }

  @Test
  void configurationCacheReusesJarWithoutSigningKey() throws IOException {
    writeJarAndPomBuild();
    assertFalse(Files.exists(projectDir.resolve("gradle.properties")));
    runner("jar", "generatePomFileForLibraryPublication", "--configuration-cache").build();
    BuildResult second = runner(
      "jar",
      "generatePomFileForLibraryPublication",
      "--configuration-cache"
    ).build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    assertTrue(second.getOutput().contains("BUILD SUCCESSFUL"), second.getOutput());
  }

  @Test
  void configurationCacheSignsWithDummyKey() throws IOException {
    // Throwaway key in its own GNUPGHOME. Do not use the default ~/.gnupg.
    Path gnupgHome = Files.createTempDirectory("podval-signing-gnupg-");
    Files.setPosixFilePermissions(
      gnupgHome,
      Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
    );
    String passphrase = "throwaway-signing-passphrase";
    try {
      String key = exportThrowawaySigningKey(gnupgHome, passphrase);
      writeJarAndPomBuild();
      writeSigningProperties(key, passphrase);
      runSigning(key, passphrase, "signLibraryPublication", "--configuration-cache");
      BuildResult second = runSigning(key, passphrase, "signLibraryPublication", "--configuration-cache");
      String output = redact(second.getOutput(), key, passphrase);
      assertTrue(output.contains("Reusing configuration cache."), output);
      assertSignatureFiles();
      assertSignedByThrowawayKey(gnupgHome);
    } finally {
      killGnupg(gnupgHome);
      deleteTree(gnupgHome);
    }
  }

  @Test
  void podvalPublishFallsBackToGradlePropertiesAndRootExtension() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      """
      gitHubRepository=dubinsky/example
      podvalPublish.inceptionYear=2025
      podvalPublish.orgName=Podval Group
      podvalPublish.orgUrl=https://www.podval.org
      podvalPublish.developerId=dub
      podvalPublish.developerName=Leonid Dubinsky
      podvalPublish.developerEmail=dub@podval.org
      podvalPublish.developerUrl=https://dub.podval.org
      podvalPublish.developerTimezone=-5
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'sub'
      rootProject.name = 'publish-fallback'
      """
    );
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        orgName = 'Root Org Override'
      }
      """
    );
    Files.createDirectories(projectDir.resolve("sub"));
    Files.writeString(
      projectDir.resolve("sub/build.gradle"),
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      group = 'org.example'
      version = '1.0.0'
      podvalPublish {
        name = 'Sub Module'
      }
      """,
      StandardCharsets.UTF_8
    );
    BuildResult first = runner(":sub:check", ":sub:generatePomFileForLibraryPublication", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, first.task(":sub:validatePodvalPublish").getOutcome());
    BuildResult second = runner(":sub:check", ":sub:generatePomFileForLibraryPublication", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    String pom = Files.readString(
      projectDir.resolve("sub/build/publications/library/pom-default.xml"),
      StandardCharsets.UTF_8
    );
    assertTrue(pom.contains("<name>Sub Module</name>"), pom);
    assertTrue(pom.contains("<inceptionYear>2025</inceptionYear>"), pom);
    assertTrue(pom.contains("<name>Root Org Override</name>"), pom);
    assertTrue(pom.contains("<id>dub</id>"), pom);
    assertTrue(pom.contains("<timezone>-5</timezone>"), pom);
  }

  @Test
  void subprojectInheritsGitHubRepositoryFromRootPodvalPublish() throws IOException {
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      """
      podvalPublish.orgName=Podval Group
      podvalPublish.orgUrl=https://www.podval.org
      podvalPublish.developerId=dub
      podvalPublish.developerName=Leonid Dubinsky
      podvalPublish.developerEmail=dub@podval.org
      podvalPublish.developerUrl=https://dub.podval.org
      """,
      StandardCharsets.UTF_8
    );
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'sub'
      rootProject.name = 'repo-inherit'
      """
    );
    writeBuild(
      """
      plugins {
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/from-root'
      }
      """
    );
    Files.createDirectories(projectDir.resolve("sub"));
    Files.writeString(
      projectDir.resolve("sub/build.gradle"),
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      group = 'org.example'
      version = '1.0.0'
      """,
      StandardCharsets.UTF_8
    );
    BuildResult first = runner(":sub:check", ":sub:generatePomFileForLibraryPublication", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, first.task(":sub:validatePodvalPublish").getOutcome());
    BuildResult second = runner(":sub:check", ":sub:generatePomFileForLibraryPublication", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    String pom = Files.readString(
      projectDir.resolve("sub/build/publications/library/pom-default.xml"),
      StandardCharsets.UTF_8
    );
    assertTrue(pom.contains("<url>https://github.com/dubinsky/from-root</url>"), pom);
  }

  @Test
  void gradlePluginExplicitWebsiteAndVcsUrlWinOverConvention() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
      }
      gradlePlugin {
        website = 'https://docs.example.org'
        vcsUrl = 'https://vcs.example.org/repo.git'
      }
      apply plugin: 'org.podval.conventions.publish'
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
      }
      gradle.projectsEvaluated {
        assert gradlePlugin.website.get() == 'https://docs.example.org'
        assert gradlePlugin.vcsUrl.get() == 'https://vcs.example.org/repo.git'
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void checkFailsWhenPodvalPublishIdentityIsMissing() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
        orgName = 'Podval Group'
      }
      """
    );
    BuildResult result = runner("check").buildAndFail();
    assertTrue(result.getOutput().contains("podvalPublish.orgUrl is required"), result.getOutput());
  }

  private void assertPomRequires(String field, String identity) throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        gitHubRepository = 'dubinsky/xml'
      """
        + identity
        + """
      }
      """
    );
    BuildResult result = runner(
      "generatePomFileForLibraryPublication",
      "--configuration-cache"
    ).buildAndFail();
    assertTrue(
      result.getOutput().contains("podvalPublish." + field + " is required"),
      result.getOutput()
    );
  }

  private void assertInvalidGitHubRepository(String value, boolean extension) throws IOException {
    writeSettingsWithConventions();
    if (!extension) {
      Files.writeString(
        projectDir.resolve("gradle.properties"),
        "gitHubRepository=" + value + "\n",
        StandardCharsets.UTF_8
      );
    }
    String assignment = extension ? "gitHubRepository = '" + value + "'\n        " : "";
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      podvalPublish {
        """
        + assignment
        + """
        orgName = 'Podval Group'
        orgUrl = 'https://www.podval.org'
        developerId = 'dub'
        developerName = 'Leonid Dubinsky'
        developerEmail = 'dub@podval.org'
        developerUrl = 'https://dub.podval.org'
      }
      """
    );
    BuildResult result = runner(
      "generatePomFileForLibraryPublication",
      "--configuration-cache"
    ).buildAndFail();
    assertTrue(
      result.getOutput().contains("podvalPublish.gitHubRepository must be owner/name"),
      result.getOutput()
    );
    assertTrue(result.getOutput().contains(value.trim().isEmpty() ? value : value.trim()), result.getOutput());
  }

  private static String identityWithout(String omitted) {
    StringBuilder identity = new StringBuilder();
    appendIdentity(identity, omitted, "orgName", "Podval Group");
    appendIdentity(identity, omitted, "orgUrl", "https://www.podval.org");
    appendIdentity(identity, omitted, "developerId", "dub");
    appendIdentity(identity, omitted, "developerName", "Leonid Dubinsky");
    appendIdentity(identity, omitted, "developerEmail", "dub@podval.org");
    appendIdentity(identity, omitted, "developerUrl", "https://dub.podval.org");
    return identity.toString();
  }

  private static void appendIdentity(
    StringBuilder identity,
    String omitted,
    String field,
    String value
  ) {
    if (!field.equals(omitted)) {
      identity.append("        ").append(field).append(" = '").append(value).append("'\n");
    }
  }

  private void writeJarAndPomBuild() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions.publish'
      }
      version = '1.2.3'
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
      """
    );
  }

  private void writeSigningProperties(String key, String passphrase) throws IOException {
    Properties properties = new Properties();
    properties.setProperty("signingKey", key);
    properties.setProperty("signingPassword", passphrase);
    try (OutputStream out = Files.newOutputStream(projectDir.resolve("gradle.properties"))) {
      properties.store(out, null);
    }
  }

  private BuildResult runSigning(String key, String passphrase, String... arguments) {
    try {
      return GradleRunner.create()
        .withProjectDir(projectDir.toFile())
        .withPluginClasspath()
        .withArguments(arguments)
        .withEnvironment(signingRunnerEnvironment())
        .build();
    } catch (RuntimeException failure) {
      throw new AssertionError(redact(String.valueOf(failure.getMessage()), key, passphrase));
    }
  }

  private static Map<String, String> signingRunnerEnvironment() {
    // These outrank the temp project's gradle.properties and would sign with another key.
    Map<String, String> environment = new HashMap<>(System.getenv());
    environment.remove("ORG_GRADLE_PROJECT_signingKey");
    environment.remove("ORG_GRADLE_PROJECT_signingPassword");
    environment.remove("org.gradle.project.signingKey");
    environment.remove("org.gradle.project.signingPassword");
    return environment;
  }

  private void assertSignatureFiles() throws IOException {
    List<Path> signatures;
    try (Stream<Path> walk = Files.walk(projectDir.resolve("build"))) {
      signatures = walk
        .filter(Files::isRegularFile)
        .filter(path -> path.getFileName().toString().endsWith(".asc"))
        .toList();
    }
    assertTrue(signatures.size() > 1, signatures.toString());
    for (Path signature : signatures) {
      String text = Files.readString(signature);
      assertTrue(text.contains("-----BEGIN PGP SIGNATURE-----"), signature.toString());
    }
  }

  private void assertSignedByThrowawayKey(Path gnupgHome) throws IOException {
    Path jar = projectDir.resolve("build/libs/conventions-test-1.2.3.jar");
    Path signature = projectDir.resolve("build/libs/conventions-test-1.2.3.jar.asc");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    assertTrue(Files.isRegularFile(signature), signature.toString());
    // Only the public key in this homedir can verify. Do not retrieve any other key.
    runGpg(
      gnupgHome,
      List.of(
        "gpg",
        "--batch",
        "--homedir", gnupgHome.toString(),
        "--trust-model", "always",
        "--no-auto-key-retrieve",
        "--verify",
        signature.toString(),
        jar.toString()
      ),
      false
    );
  }

  private static String exportThrowawaySigningKey(Path gnupgHome, String passphrase) throws IOException {
    runGpg(
      gnupgHome,
      List.of(
        "gpg",
        "--batch",
        "--pinentry-mode", "loopback",
        "--homedir", gnupgHome.toString(),
        "--passphrase", passphrase,
        "--quick-gen-key", "Podval Test <podval-test@example.invalid>",
        "rsa3072", "sign", "never"
      ),
      false
    );
    String armored = runGpg(
      gnupgHome,
      List.of(
        "gpg",
        "--batch",
        "--pinentry-mode", "loopback",
        "--homedir", gnupgHome.toString(),
        "--passphrase", passphrase,
        "--armor",
        "--export-secret-keys"
      ),
      true
    );
    if (!armored.contains("-----BEGIN PGP PRIVATE KEY BLOCK-----")
      || !armored.contains("-----END PGP PRIVATE KEY BLOCK-----")) {
      throw new IOException("gpg did not export an armored secret key");
    }
    return armored;
  }

  private static String runGpg(Path gnupgHome, List<String> command, boolean captureOutput) throws IOException {
    Path stdoutFile = gnupgHome.resolve(captureOutput ? "export-stdout" : "gpg-stdout");
    Path stderrFile = gnupgHome.resolve(captureOutput ? "export-stderr" : "gpg-stderr");
    ProcessBuilder builder = new ProcessBuilder(command);
    builder.environment().put("GNUPGHOME", gnupgHome.toString());
    builder.redirectOutput(stdoutFile.toFile());
    builder.redirectError(stderrFile.toFile());
    try {
      Process process = builder.start();
      if (!process.waitFor(60, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new IOException("gpg timed out");
      }
      if (process.exitValue() != 0) {
        throw new IOException("gpg exited " + process.exitValue());
      }
      return captureOutput ? Files.readString(stdoutFile) : "";
    } catch (InterruptedException exception) {
      Thread.currentThread().interrupt();
      throw new IOException("gpg interrupted", exception);
    } finally {
      Files.deleteIfExists(stdoutFile);
      Files.deleteIfExists(stderrFile);
    }
  }

  private static void killGnupg(Path gnupgHome) {
    ProcessBuilder builder = new ProcessBuilder(
      "gpgconf", "--homedir", gnupgHome.toString(), "--kill", "all"
    );
    builder.environment().put("GNUPGHOME", gnupgHome.toString());
    builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
    builder.redirectError(ProcessBuilder.Redirect.DISCARD);
    try {
      Process process = builder.start();
      if (!process.waitFor(30, TimeUnit.SECONDS)) {
        process.destroyForcibly();
      }
    } catch (IOException | InterruptedException exception) {
      if (exception instanceof InterruptedException) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private static void deleteTree(Path root) throws IOException {
    if (!Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      List<Path> paths = walk.sorted(Comparator.reverseOrder()).toList();
      for (Path path : paths) {
        Files.deleteIfExists(path);
      }
    }
  }

  private static String redact(String text, String key, String passphrase) {
    String redacted = text.replace(passphrase, "[redacted]");
    redacted = redacted.replace(key, "[redacted]");
    redacted = redacted.replace(key.replace("\r\n", "\n").replace("\n", "\\n"), "[redacted]");
    for (String line : key.split("\\R")) {
      String trimmed = line.trim();
      if (trimmed.length() >= 16 && !trimmed.startsWith("-----")) {
        redacted = redacted.replace(trimmed, "[redacted]");
      }
    }
    return redacted;
  }
}
