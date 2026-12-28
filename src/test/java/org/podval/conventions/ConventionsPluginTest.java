package org.podval.conventions;

import groovy.json.JsonSlurper;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.io.InputStream;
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
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsPluginTest {
  @TempDir
  Path projectDir;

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
  void javaToolchain25AndVersionsTask() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      tasks.register('assertConventions') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(25)
          assert tasks.findByName('dependencyUpdates') != null
          assert !gradle.startParameter.excludedTaskNames.contains('compileJava')
          assert !pluginManager.hasPlugin('scala')
        }
      }
      """
    );
    BuildResult result = runner("assertConventions").build();
    assertNotNull(result.task(":assertConventions"));
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertConventions").getOutcome());
  }

  @Test
  void compileJavaDisabledWhenMainSourceSetEmpty() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
        assert tasks.named('compileTestJava').get().enabled
        assert !gradle.startParameter.excludedTaskNames.contains('compileJava')
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaHandlesSymlinkCycleInMainJavaSources() throws IOException {
    Path sub = projectDir.resolve("src/main/java/a");
    Files.createDirectories(sub);
    Files.createSymbolicLink(sub.resolve("loop"), sub.getParent());
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaStaysEnabledWhenMainSourceHasFiles() throws IOException {
    writeSettingsWithConventions();
    writeJavaSource("src/main/java/Hello.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaExplicitTrueOverridesEmptySourceSet() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      podval.compileJavaEnabled = true
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaExplicitTrueWinsEvenWhenCompileJavaRealizedEarlier() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      tasks.named('compileJava').get()
      podval {
        compileJavaEnabled = true
      }
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaExplicitFalseOverridesPresentSources() throws IOException {
    writeSettingsWithConventions();
    writeJavaSource("src/main/java/Hello.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      podval.compileJavaEnabled = false
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
        assert tasks.named('compileTestJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void javaGradlePluginKeepsCompileJavaEnabledWhenMainJavaEmpty() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'org.podval.conventions'
      }
      gradlePlugin {
        plugins {
          example {
            id = 'conventions.test.example'
            implementationClass = 'com.example.ExamplePlugin'
          }
        }
      }
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
        assert tasks.named('compileTestJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaExplicitFalseDisablesPluginProject() throws IOException {
    writeSettingsWithConventions();
    writeExamplePlugin();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'org.podval.conventions'
      }
      podval.compileJavaEnabled = false
      gradlePlugin {
        plugins {
          example {
            id = 'conventions.test.example'
            implementationClass = 'com.example.ExamplePlugin'
          }
        }
      }
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
        assert tasks.named('compileTestJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void compileJavaExplicitTrueEnablesEmptyPluginProject() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'org.podval.conventions'
      }
      podval.compileJavaEnabled = true
      gradlePlugin {
        plugins {
          example {
            id = 'conventions.test.example'
            implementationClass = 'com.example.ExamplePlugin'
          }
        }
      }
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void pluginJarContainsDescriptorImplementationClass() throws IOException {
    writeSettingsWithConventions();
    writeExamplePlugin();
    writeBuild(
      """
      plugins {
        id 'java-gradle-plugin'
        id 'org.podval.conventions'
      }
      version = '0.0.1'
      gradlePlugin {
        plugins {
          example {
            id = 'conventions.test.example'
            implementationClass = 'com.example.ExamplePlugin'
          }
        }
      }
      """
    );
    BuildResult result = runner("jar").build();
    assertNotNull(result.task(":compileJava"));
    assertEquals(TaskOutcome.SUCCESS, result.task(":compileJava").getOutcome());
    Path jar = projectDir.resolve("build/libs/conventions-test-0.0.1.jar");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      List<String> descriptorNames = jarFile.stream()
        .map(JarEntry::getName)
        .filter(name -> name.startsWith("META-INF/gradle-plugins/") && name.endsWith(".properties"))
        .toList();
      assertTrue(
        descriptorNames.contains("META-INF/gradle-plugins/conventions.test.example.properties"),
        descriptorNames.toString()
      );
      for (String name : descriptorNames) {
        Properties properties = new Properties();
        try (InputStream in = jarFile.getInputStream(jarFile.getJarEntry(name))) {
          properties.load(in);
        }
        String implementationClass = properties.getProperty("implementation-class");
        assertNotNull(implementationClass, name);
        assertFalse(implementationClass.isEmpty(), name);
      }
      JarEntry pluginClass = jarFile.getJarEntry("com/example/ExamplePlugin.class");
      assertNotNull(pluginClass);
      assertTrue(pluginClass.getSize() > 0);
    }
  }

  @Test
  void compileJavaEnabledIsPerProject() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'lib'
      rootProject.name = 'compile-java-per-project'
      """
    );
    writeJavaSource("src/main/java/Hello.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert rootProject.tasks.named('compileJava').get().enabled
        assert rootProject.tasks.named('compileTestJava').get().enabled
        def lib = rootProject.project(':lib')
        assert !lib.tasks.named('compileJava').get().enabled
        assert lib.tasks.named('compileTestJava').get().enabled
      }
      """
    );
    Files.createDirectories(projectDir.resolve("lib"));
    Files.writeString(
      projectDir.resolve("lib/build.gradle"),
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      """,
      StandardCharsets.UTF_8
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void generatedJavaSrcDirPresentBeforeCompileJavaCounts() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      file('gen').mkdirs()
      file('gen/Gen.java').text = 'class Gen {}'
      sourceSets.main.java.srcDir 'gen'
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void configurationCacheReusesCompileJavaEnabled() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      tasks.register('assertCompileJava') {
        def compileJavaEnabled = tasks.named('compileJava').get().enabled
        def compileTestJavaEnabled = tasks.named('compileTestJava').get().enabled
        doLast {
          assert !compileJavaEnabled
          assert compileTestJavaEnabled
        }
      }
      """
    );
    BuildResult emptyFirst = runner("assertCompileJava", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, emptyFirst.task(":assertCompileJava").getOutcome());
    BuildResult emptySecond = runner("assertCompileJava", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, emptySecond.task(":assertCompileJava").getOutcome());
    assertTrue(emptySecond.getOutput().contains("Reusing configuration cache."), emptySecond.getOutput());

    writeJavaSource("src/main/java/Hello.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      tasks.register('assertCompileJava') {
        def compileJavaEnabled = tasks.named('compileJava').get().enabled
        doLast {
          assert compileJavaEnabled
        }
      }
      """
    );
    BuildResult presentFirst = runner("assertCompileJava", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, presentFirst.task(":assertCompileJava").getOutcome());
    BuildResult presentSecond = runner("assertCompileJava", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, presentSecond.task(":assertCompileJava").getOutcome());
    assertTrue(presentSecond.getOutput().contains("Reusing configuration cache."), presentSecond.getOutput());
  }

  @Test
  void nonJavaFileInMainJavaTreeDoesNotEnableCompileJava() throws IOException {
    writeSettingsWithConventions();
    Path note = projectDir.resolve("src/main/java/note.txt");
    Files.createDirectories(note.getParent());
    Files.writeString(note, "note\n", StandardCharsets.UTF_8);
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void javaIncludeIgnoresNonMatchingFile() throws IOException {
    writeSettingsWithConventions();
    writeJavaSource("src/main/java/Drop.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      sourceSets.main.java.include('**/*Keep.java')
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult dropped = runner("help").build();
    assertTrue(dropped.getOutput().contains("BUILD SUCCESSFUL"), dropped.getOutput());

    writeJavaSource("src/main/java/Keep.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      sourceSets.main.java.include('**/*Keep.java')
      gradle.projectsEvaluated {
        assert tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult kept = runner("help").build();
    assertTrue(kept.getOutput().contains("BUILD SUCCESSFUL"), kept.getOutput());
  }

  @Test
  void javaExcludeDirectoryDoesNotEnableCompileJava() throws IOException {
    writeSettingsWithConventions();
    writeJavaSource("src/main/java/generated/Foo.java");
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      sourceSets.main.java.exclude('generated')
      gradle.projectsEvaluated {
        assert !tasks.named('compileJava').get().enabled
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  // configurationCacheReusesCompileJavaEnabled rewrites build.gradle between its runs.
  @Test
  void configurationCacheInvalidatesWhenJavaFileAddedToExistingEmptyDir() throws IOException {
    writeSettingsWithConventions();
    Files.createDirectories(projectDir.resolve("src/main/java"));
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      tasks.register('printEnabled') {
        def compileJavaEnabled = tasks.named('compileJava').get().enabled
        doLast {
          println 'COMPILE_JAVA_ENABLED=' + compileJavaEnabled
        }
      }
      """
    );
    BuildResult first = runner("printEnabled", "--configuration-cache").build();
    assertTrue(first.getOutput().contains("COMPILE_JAVA_ENABLED=false"), first.getOutput());
    writeJavaSource("src/main/java/Hello.java");
    BuildResult second = runner("printEnabled", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("COMPILE_JAVA_ENABLED=true"), second.getOutput());
  }

  @Test
  void scalaFlagsWhenScalaPresent() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      tasks.register('assertScala') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(25)
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params[0] == '-java-output-version:25'
          assert params.contains('-java-output-version:25')
          assert !params.any { it.startsWith('-release') }
          assert params.contains('-new-syntax')
          assert params.contains('-feature')
          assert params.contains('-language:strictEquality')
          assert params.contains('-source:future')
        }
      }
      """
    );
    BuildResult result = runner("assertScala").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertScala").getOutcome());
  }

  @Test
  void scala2FlagsOmitScala3Options() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '2.13.18'
      podval.javaOutputVersion = 17
      tasks.named('compileScala').configure {
        scalaCompileOptions.additionalParameters = ['-Ytasty-reader', '-release:21']
      }
      tasks.register('assertScala2') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params[0] == '-release:17'
          assert params.contains('-Ytasty-reader')
          assert params.contains('-feature')
          assert !params.any { it.startsWith('-java-output-version') }
          assert !params.contains('-new-syntax')
          assert !params.contains('-language:strictEquality')
          assert !params.contains('-source:future')
          assert params.count { it.startsWith('-release') || it.startsWith('--release') } == 1
        }
      }
      """
    );
    BuildResult result = runner("assertScala2").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertScala2").getOutcome());
  }

  @Test
  void conventionsWithoutJavaDoesNotApplyJava() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'org.podval.conventions'
      }
      tasks.register('assertNoJava') {
        doLast {
          assert !pluginManager.hasPlugin('java')
          assert !pluginManager.hasPlugin('scala')
          assert tasks.findByName('dependencyUpdates') != null
        }
      }
      """
    );
    BuildResult result = runner("assertNoJava").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertNoJava").getOutcome());
  }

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
  void scalaVersionFromGradleProperties() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "scalaVersion=3.9.0\n",
      StandardCharsets.UTF_8
    );
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      tasks.register('assertScalaVersion') {
        doLast {
          assert scala.scalaVersion.get() == '3.9.0'
        }
      }
      """
    );
    BuildResult result = runner("assertScalaVersion").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertScalaVersion").getOutcome());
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
  void configurationCacheOnHelp() throws IOException {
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
    runner("help", "--configuration-cache").build();
    BuildResult second = runner("help", "--configuration-cache").build();
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void zincConventionFromPlugin() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      tasks.register('assertZinc') {
        doLast {
          assert scala.zincVersion.get() == org.gradle.api.plugins.scala.ScalaBasePlugin.DEFAULT_ZINC_VERSION
          assert org.gradle.api.plugins.scala.ScalaBasePlugin.DEFAULT_ZINC_VERSION == '1.12.0'
        }
      }
      """
    );
    BuildResult result = runner("assertZinc").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertZinc").getOutcome());
  }

  @Test
  void zincConventionYieldsToBuildScriptSet() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.zincVersion = '1.13.1'
      tasks.register('assertZinc') {
        doLast {
          assert scala.zincVersion.get() == '1.13.1'
        }
      }
      """
    );
    BuildResult later = runner("assertZinc").build();
    assertEquals(TaskOutcome.SUCCESS, later.task(":assertZinc").getOutcome());

    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.zincVersion = '1.13.1'
      pluginManager.apply 'org.podval.conventions'
      tasks.register('assertZinc') {
        doLast {
          assert scala.zincVersion.get() == '1.13.1'
        }
      }
      """
    );
    BuildResult prior = runner("assertZinc").build();
    assertEquals(TaskOutcome.SUCCESS, prior.task(":assertZinc").getOutcome());
  }

  @Test
  void scalaFlagRemovalWhenCompileScalaAlreadyRealized() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
      tasks.named('compileScala').get()
      pluginManager.apply 'org.podval.conventions'
      podval.scalaCompilerParameters.remove('-source:future')
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-java-output-version:25')
          assert !params.any { it.startsWith('-release') }
          assert params.contains('-new-syntax')
          assert params.contains('-feature')
          assert params.contains('-language:strictEquality')
          assert !params.contains('-source:future')
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void scalaFlagRemovalWhenPluginAppliedFirst() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.scalaCompilerParameters.remove('-source:future')
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-java-output-version:25')
          assert !params.any { it.startsWith('-release') }
          assert params.contains('-new-syntax')
          assert params.contains('-feature')
          assert params.contains('-language:strictEquality')
          assert !params.contains('-source:future')
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void scalaFlagAppendFromLaterAfterEvaluate() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      afterEvaluate {
        def compileScala = tasks.named('compileScala').get()
        def params = new ArrayList(compileScala.scalaCompileOptions.additionalParameters)
        if (!params.contains('-extra-token')) {
          params.add('-extra-token')
        }
        compileScala.scalaCompileOptions.additionalParameters = params
      }
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-java-output-version:25')
          assert !params.any { it.startsWith('-release') }
          assert params.contains('-new-syntax')
          assert params.contains('-feature')
          assert params.contains('-language:strictEquality')
          assert params.contains('-source:future')
          assert params.contains('-extra-token')
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void javaOutputVersionFollowsJvmLanguageVersionUntilSet() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.jvmLanguageVersion.set(JavaLanguageVersion.of(21))
      tasks.register('assertFlags') {
        doLast {
          assert podval.javaOutputVersion.get() == 21
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-java-output-version:21')
          assert !params.any { it.startsWith('-release') }
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
        }
      }
      """
    );
    BuildResult followed = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, followed.task(":assertFlags").getOutcome());

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval {
        jvmLanguageVersion.set(JavaLanguageVersion.of(21))
        javaOutputVersion = 17
      }
      tasks.register('assertFlags') {
        doLast {
          assert podval.javaOutputVersion.get() == 17
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-java-output-version:17')
          assert !params.any { it.startsWith('-release') }
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
        }
      }
      """
    );
    BuildResult overridden = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, overridden.task(":assertFlags").getOutcome());
  }

  @Test
  void javaOutputVersionFlagInExtensionListFails() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.scalaCompilerParameters.add('-release:17')
      """
    );
    BuildResult release = runner("help").buildAndFail();
    assertTrue(
      release.getOutput().contains(
        "podval.scalaCompilerParameters contains '-release:17'; set podval.javaOutputVersion instead"
      ),
      release.getOutput()
    );

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.scalaCompilerParameters.add('-java-output-version:17')
      """
    );
    BuildResult outputVersion = runner("help").buildAndFail();
    assertTrue(
      outputVersion.getOutput().contains(
        "podval.scalaCompilerParameters contains '-java-output-version:17'; set podval.javaOutputVersion instead"
      ),
      outputVersion.getOutput()
    );

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.scalaCompilerParameters = ['-new-syntax', '-release:17']
      """
    );
    BuildResult assigned = runner("help").buildAndFail();
    assertTrue(
      assigned.getOutput().contains(
        "podval.scalaCompilerParameters contains '-release:17'; set podval.javaOutputVersion instead"
      ),
      assigned.getOutput()
    );

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval.scalaCompilerParameters.add('--release')
      """
    );
    BuildResult doubleDashRelease = runner("help").buildAndFail();
    assertTrue(
      doubleDashRelease.getOutput().contains(
        "podval.scalaCompilerParameters contains '--release'; set podval.javaOutputVersion instead"
      ),
      doubleDashRelease.getOutput()
    );

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      def it = podval.scalaCompilerParameters.listIterator()
      it.next()
      it.set('-release:17')
      """
    );
    BuildResult viaIterator = runner("help").buildAndFail();
    assertTrue(
      viaIterator.getOutput().contains(
        "podval.scalaCompilerParameters contains '-release:17'; set podval.javaOutputVersion instead"
      ),
      viaIterator.getOutput()
    );

    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval.scalaCompilerParameters.subList(0, 1).set(0, '--release')
      """
    );
    BuildResult viaSubList = runner("help").buildAndFail();
    assertTrue(
      viaSubList.getOutput().contains(
        "podval.scalaCompilerParameters contains '--release'; set podval.javaOutputVersion instead"
      ),
      viaSubList.getOutput()
    );
  }

  @Test
  void scalaCompilerParametersVarargsHelpersAddAndRemove() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      scala.scalaVersion = '3.9.0'
      podval {
        addScalaCompilerParameters('-Xfatal-warnings', '-Wunused:all')
        removeScalaCompilerParameters('-source:future')
      }
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-Xfatal-warnings')
          assert params.contains('-Wunused:all')
          assert !params.contains('-source:future')
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void twoTokenJavaOutputFlagValueIsStrippedOnMerge() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
      def compileScala = tasks.named('compileScala').get()
      compileScala.scalaCompileOptions.additionalParameters = [
        '-release', '17',
        '-java-output-version', '21',
        '--release', '11',
        '-scalajs'
      ]
      pluginManager.apply 'org.podval.conventions'
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-scalajs')
          assert params.contains('-java-output-version:25')
          assert !params.contains('17')
          assert !params.contains('21')
          assert !params.contains('11')
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void foreignScalaFlagSurvivesMerge() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.scalaVersion = '3.9.0'
      def compileScala = tasks.named('compileScala').get()
      compileScala.scalaCompileOptions.additionalParameters = ['-release:17', '-scalajs']
      pluginManager.apply 'org.podval.conventions'
      tasks.register('assertFlags') {
        doLast {
          def params = tasks.named('compileScala').get().scalaCompileOptions.additionalParameters
          assert params.contains('-scalajs')
          assert params.contains('-new-syntax')
          assert params.contains('-java-output-version:25')
          assert params.count {
            it.startsWith('-java-output-version') || it.startsWith('-release') || it.startsWith('--release')
          } == 1
          assert !params.any { it.startsWith('-release') }
        }
      }
      """
    );
    BuildResult result = runner("assertFlags").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertFlags").getOutcome());
  }

  @Test
  void javaToolchainConventionKeepsPriorSet() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
      }
      java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))
      pluginManager.apply 'org.podval.conventions'
      tasks.register('assertToolchain') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
        }
      }
      """
    );
    BuildResult result = runner("assertToolchain").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertToolchain").getOutcome());
  }

  @Test
  void javaToolchainLaterSetWins() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      java.toolchain.languageVersion.set(JavaLanguageVersion.of(21))
      tasks.register('assertToolchain') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
        }
      }
      """
    );
    BuildResult result = runner("assertToolchain").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertToolchain").getOutcome());
  }

  @Test
  void jvmLanguageVersionConventionFollowsExtension() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      podval.jvmLanguageVersion.set(JavaLanguageVersion.of(21))
      tasks.register('assertToolchain') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
          assert podval.jvmLanguageVersion.get() == JavaLanguageVersion.of(21)
        }
      }
      """
    );
    BuildResult result = runner("assertToolchain").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertToolchain").getOutcome());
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
  void jdkRestrictedAccessArgsOnlyWhenHelperCalled() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java'
        id 'org.podval.conventions'
      }
      tasks.register('assertNoFlags') {
        doLast {
          def args = tasks.named('test', Test).get().jvmArgs ?: []
          assert !args.contains('--enable-native-access=ALL-UNNAMED')
          assert !args.contains('--sun-misc-unsafe-memory-access=allow')
        }
      }
      """
    );
    BuildResult absent = runner("assertNoFlags").build();
    assertEquals(TaskOutcome.SUCCESS, absent.task(":assertNoFlags").getOutcome());

    writeBuild(
      """
      plugins {
        id 'application'
        id 'org.podval.conventions'
      }
      podval.allowJdkRestrictedAccess()
      podval.allowJdkRestrictedAccess()
      application {
        mainClass = 'example.Main'
        applicationDefaultJvmArgs = ['-Xss8m']
      }
      tasks.register('app', JavaExec) {
        classpath = sourceSets.main.runtimeClasspath
        mainClass = 'example.Main'
      }
      tasks.register('assertFlags') {
        def nativeAccess = '--enable-native-access=ALL-UNNAMED'
        def unsafeAccess = '--sun-misc-unsafe-memory-access=allow'
        def applicationArgs = application.applicationDefaultJvmArgs.toList()
        def startScriptsOpts = tasks.named('startScripts', CreateStartScripts).get().defaultJvmOpts.toList()
        def runArgs = (tasks.named('run', JavaExec).get().jvmArgs ?: []).toList()
        def testArgs = (tasks.named('test', Test).get().jvmArgs ?: []).toList()
        def appArgs = (tasks.named('app', JavaExec).get().jvmArgs ?: []).toList()
        doLast {
          def once = { args ->
            assert args.count { it == nativeAccess } == 1
            assert args.count { it == unsafeAccess } == 1
          }
          def withStack = { args ->
            assert args.contains('-Xss8m')
            once(args)
          }
          withStack(applicationArgs)
          withStack(startScriptsOpts)
          withStack(runArgs)
          once(testArgs)
          once(appArgs)
          assert !appArgs.contains('-Xss8m')
        }
      }
      """
    );
    BuildResult first = runner("assertFlags", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, first.task(":assertFlags").getOutcome());
    BuildResult second = runner("assertFlags", "--configuration-cache").build();
    assertEquals(TaskOutcome.SUCCESS, second.task(":assertFlags").getOutcome());
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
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
  void jvmLanguageVersionIntOverloadSetsToolchainAndOutputVersion() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
      }
      podval {
        jvmLanguageVersion(21)
      }
      tasks.register('assertJvm') {
        doLast {
          assert java.toolchain.languageVersion.get() == JavaLanguageVersion.of(21)
          assert podval.javaOutputVersion.get() == 21
        }
      }
      """
    );
    BuildResult result = runner("assertJvm").build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertJvm").getOutcome());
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
  void javaProjectDoesNotApplySpotless() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(projectDir.resolve(".gitignore"), "build/\n", StandardCharsets.UTF_8);
    writeBuild(
      """
      plugins {
        id 'java'
        id 'org.podval.conventions'
      }
      assert !pluginManager.hasPlugin('com.diffplug.spotless')
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertFalse(Files.exists(projectDir.resolve(".scalafmt.conf")));
    assertEquals("build/\n", Files.readString(projectDir.resolve(".gitignore")));
  }

  @Test
  void spotlessChecksScalaAgainstSharedConf() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'publisher'
      rootProject.name = 'site'
      """
    );
    writeBuild("plugins { id 'java' }\n");
    Path publisher = projectDir.resolve("publisher");
    Files.createDirectories(publisher);
    Files.writeString(
      publisher.resolve("build.gradle"),
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      scala.scalaVersion = '3.9.0'
      repositories {
        mavenCentral()
      }
      """,
      StandardCharsets.UTF_8
    );
    Path source = publisher.resolve("src/main/scala/Demo.scala");
    Files.createDirectories(source.getParent());
    Files.writeString(
      source,
      "object   Demo { def add( x:Int,y:Int ) = x + y }\n",
      StandardCharsets.UTF_8
    );

    BuildResult failed = runner(":publisher:spotlessCheck").buildAndFail();
    assertEquals(TaskOutcome.FAILED, failed.task(":publisher:spotlessScalaCheck").getOutcome());
    assertEquals(
      Files.readString(repoRoot().resolve(".scalafmt.conf")),
      Files.readString(projectDir.resolve(".scalafmt.conf"))
    );
    assertTrue(
      Files.readString(projectDir.resolve(".gitignore")).lines().anyMatch(".scalafmt.conf"::equals),
      Files.readString(projectDir.resolve(".gitignore"))
    );

    BuildResult applied = runner(":publisher:spotlessApply").build();
    assertEquals(TaskOutcome.SUCCESS, applied.task(":publisher:spotlessScalaApply").getOutcome());
    String formatted = Files.readString(source);
    assertFalse(formatted.contains("object   Demo"), formatted);
    assertFalse(formatted.contains("x:Int"), formatted);

    BuildResult passed = runner(":publisher:spotlessCheck").build();
    assertEquals(TaskOutcome.SUCCESS, passed.task(":publisher:spotlessScalaCheck").getOutcome());
  }

  @Test
  void packagedScalafmtConfWhenCheckoutIsAbsent() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(projectDir.resolve(".gitignore"), "build/\n", StandardCharsets.UTF_8);
    Files.writeString(projectDir.resolve(".scalafmt.conf"), "version = 0\n", StandardCharsets.UTF_8);
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      """
    );
    GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help")
      .forwardOutput()
      .build();
    GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help")
      .forwardOutput()
      .build();
    assertEquals(
      Files.readString(repoRoot().resolve(".scalafmt.conf")),
      Files.readString(projectDir.resolve(".scalafmt.conf"))
    );
    String gitignore = Files.readString(projectDir.resolve(".gitignore"));
    assertEquals(1, gitignore.lines().filter(".scalafmt.conf"::equals).count(), gitignore);

    BuildResult cached = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help", "--configuration-cache")
      .forwardOutput()
      .build();
    assertTrue(cached.getOutput().contains("BUILD SUCCESSFUL"), cached.getOutput());
    BuildResult reused = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help", "--configuration-cache")
      .forwardOutput()
      .build();
    assertTrue(reused.getOutput().contains("Reusing configuration cache."), reused.getOutput());
  }

  @Test
  void removedScalafmtConfUrlFails() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      """
    );
    BuildResult failed = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help", "-PpodvalScalafmtConfUrl=https://example.invalid/.scalafmt.conf")
      .forwardOutput()
      .buildAndFail();
    assertTrue(
      failed.getOutput().contains("podvalScalafmtConfUrl is no longer supported"),
      failed.getOutput()
    );
  }

  @Test
  void unusedScalafmtPropertiesAreIgnoredWhenFormatScalaIsOff() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      """
    );
    BuildResult result = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments(
        "help",
        "-PpodvalGradleDir=" + projectDir.resolve("missing-checkout"),
        "-PpodvalScalafmtConfUrl=https://example.invalid/.scalafmt.conf"
      )
      .forwardOutput()
      .build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertFalse(Files.exists(projectDir.resolve(".scalafmt.conf")));
  }

  @Test
  void missingConfiguredCheckoutFails() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      """
    );
    Path missing = projectDir.resolve("missing-checkout");
    BuildResult failed = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help", "-PpodvalGradleDir=" + missing)
      .forwardOutput()
      .buildAndFail();
    assertTrue(failed.getOutput().contains("podvalGradleDir is set to " + missing.toAbsolutePath()), failed.getOutput());
    assertTrue(failed.getOutput().contains(".scalafmt.conf"), failed.getOutput());
  }

  @Test
  void blankConfiguredCheckoutFallsBackToPackagedConf() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      """
    );
    Files.writeString(projectDir.resolve(".scalafmt.conf"), "version = 0\n", StandardCharsets.UTF_8);
    BuildResult result = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments("help", "-PpodvalGradleDir=   ")
      .forwardOutput()
      .build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertEquals(
      Files.readString(repoRoot().resolve(".scalafmt.conf")),
      Files.readString(projectDir.resolve(".scalafmt.conf"))
    );
  }

  @Test
  void manifestRelativeSuppliesScalafmtConf() throws IOException {
    Path root = projectDir.resolve("OpenTorah/app");
    Files.createDirectories(root);
    writeManifest(root, "opentorah/opentorah", "OpenTorah/opentorah.org", """
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
      """);
    Path checkout = confCheckout(projectDir.resolve("Podval/podval-gradle"), "maxColumn = 77\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    assertEquals(confText("maxColumn = 77\n"), Files.readString(root.resolve(".scalafmt.conf")));
    assertTrue(Files.isRegularFile(checkout.resolve(".scalafmt.conf")));
  }

  @Test
  void sameGroupManifestRelativeSuppliesScalafmtConf() throws IOException {
    Path root = projectDir.resolve("Podval/site");
    Files.createDirectories(root);
    writeManifest(root, "dubinsky/www.podval.org", "Podval/www.podval.org", """
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
      """);
    confCheckout(projectDir.resolve("Podval/podval-gradle"), "maxColumn = 66\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    assertEquals(confText("maxColumn = 66\n"), Files.readString(root.resolve(".scalafmt.conf")));
  }

  @Test
  void besomShapeWithoutManifestUsesPackagedConf() throws IOException {
    Path root = projectDir.resolve("group/repo/nested/besom");
    Files.createDirectories(root);
    confCheckout(projectDir.resolve("group/podval-gradle"), "maxColumn = 55\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    String written = Files.readString(root.resolve(".scalafmt.conf"));
    assertEquals(Files.readString(repoRoot().resolve(".scalafmt.conf")), written);
    assertFalse(written.contains("maxColumn = 55"), written);
  }

  @Test
  void emptyIncludesUsesPackagedConf() throws IOException {
    Path root = projectDir.resolve("a/b/c/site");
    Files.createDirectories(root);
    writeManifest(root, "example/site", "Example/site", "");
    confCheckout(projectDir.resolve("a/b/c/podval-gradle"), "maxColumn = 33\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    String written = Files.readString(root.resolve(".scalafmt.conf"));
    assertEquals(Files.readString(repoRoot().resolve(".scalafmt.conf")), written);
    assertFalse(written.contains("maxColumn = 33"), written);
  }

  @Test
  void siblingCheckoutWithoutManifestUsesPackagedConf() throws IOException {
    Path root = projectDir.resolve("a/b/c/site");
    Files.createDirectories(root);
    confCheckout(projectDir.resolve("a/b/c/podval-gradle"), "maxColumn = 22\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    String written = Files.readString(root.resolve(".scalafmt.conf"));
    assertEquals(Files.readString(repoRoot().resolve(".scalafmt.conf")), written);
    assertFalse(written.contains("maxColumn = 22"), written);
  }

  @Test
  void openTorahShapeWithoutManifestUsesPackagedConf() throws IOException {
    Path root = projectDir.resolve("OpenTorah/alter-rebbe.org");
    Files.createDirectories(root);
    confCheckout(projectDir.resolve("Podval/podval-gradle"), "maxColumn = 11\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    String written = Files.readString(root.resolve(".scalafmt.conf"));
    assertEquals(Files.readString(repoRoot().resolve(".scalafmt.conf")), written);
    assertFalse(written.contains("maxColumn = 11"), written);
  }

  @Test
  void manifestMissUsesPackagedConf() throws IOException {
    Path root = projectDir.resolve("a/b/site");
    Files.createDirectories(root);
    writeManifest(root, "example/site", "Example/site", """
        - repo: example/missing
          path: Example/missing
          property: podvalGradleDir
      """);
    confCheckout(projectDir.resolve("a/b/podval-gradle"), "maxColumn = 99\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help").build();
    String written = Files.readString(root.resolve(".scalafmt.conf"));
    assertEquals(Files.readString(repoRoot().resolve(".scalafmt.conf")), written);
    assertFalse(written.contains("maxColumn = 99"), written);
  }

  @Test
  void propertyWinsOverManifest() throws IOException {
    Path root = projectDir.resolve("OpenTorah/app");
    Files.createDirectories(root);
    writeManifest(root, "opentorah/opentorah", "OpenTorah/opentorah.org", """
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
      """);
    confCheckout(projectDir.resolve("Podval/podval-gradle"), "maxColumn = 77\n");
    Path other = confCheckout(projectDir.resolve("other"), "maxColumn = 88\n");
    writeScalaFormatBuild(root);
    bareRunner(root, "help", "-PpodvalGradleDir=" + other).build();
    assertEquals(confText("maxColumn = 88\n"), Files.readString(root.resolve(".scalafmt.conf")));
  }

  @Test
  void malformedManifestFailsBeforeWritingConf() throws IOException {
    Path root = projectDir.resolve("OpenTorah/app");
    Files.createDirectories(root);
    Path manifest = root.resolve(".podval/composites.yml");
    Files.createDirectories(manifest.getParent());
    Files.writeString(manifest, "repo:\texample/site\nself: Example/site\nincludes: []\n", StandardCharsets.UTF_8);
    writeScalaFormatBuild(root);
    BuildResult failed = bareRunner(root, "help").buildAndFail();
    String output = failed.getOutput();
    assertTrue(output.contains(manifest.toAbsolutePath().toString()), output);
    assertTrue(output.contains("tabs are not allowed"), output);
    assertFalse(Files.exists(root.resolve(".scalafmt.conf")), output);
  }

  @Test
  void formatScalaUnsetSkipsSpotless() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(projectDir.resolve(".gitignore"), "build/\n", StandardCharsets.UTF_8);
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      gradle.projectsEvaluated {
        assert !rootProject.pluginManager.hasPlugin('com.diffplug.spotless')
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertFalse(Files.exists(projectDir.resolve(".scalafmt.conf")));
    assertEquals("build/\n", Files.readString(projectDir.resolve(".gitignore")));
  }

  @Test
  void formatScalaFalseSkipsSpotless() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(projectDir.resolve(".gitignore"), "build/\n", StandardCharsets.UTF_8);
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = false
      }
      gradle.projectsEvaluated {
        assert !rootProject.pluginManager.hasPlugin('com.diffplug.spotless')
      }
      """
    );
    BuildResult result = runner("help").build();
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertFalse(Files.exists(projectDir.resolve(".scalafmt.conf")));
    assertEquals("build/\n", Files.readString(projectDir.resolve(".gitignore")));
  }

  @Test
  void formatScalaFalseOnOneProjectStillFormatsTheOther() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      include 'skipped', 'formatted'
      rootProject.name = 'site'
      """
    );
    writeBuild(
      """
      gradle.projectsEvaluated {
        assert !rootProject.project(':skipped').pluginManager.hasPlugin('com.diffplug.spotless')
        assert rootProject.project(':formatted').pluginManager.hasPlugin('com.diffplug.spotless')
      }
      """
    );
    Path skipped = projectDir.resolve("skipped");
    Files.createDirectories(skipped);
    Files.writeString(
      skipped.resolve("build.gradle"),
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = false
      }
      """,
      StandardCharsets.UTF_8
    );
    Path formatted = projectDir.resolve("formatted");
    Files.createDirectories(formatted);
    Files.writeString(
      formatted.resolve("build.gradle"),
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      scala.scalaVersion = '3.9.0'
      repositories {
        mavenCentral()
      }
      """,
      StandardCharsets.UTF_8
    );
    Path source = formatted.resolve("src/main/scala/Demo.scala");
    Files.createDirectories(source.getParent());
    Files.writeString(
      source,
      "object   Demo { def add( x:Int,y:Int ) = x + y }\n",
      StandardCharsets.UTF_8
    );

    BuildResult failed = runner(":formatted:spotlessCheck").buildAndFail();
    assertEquals(TaskOutcome.FAILED, failed.task(":formatted:spotlessScalaCheck").getOutcome());
    assertEquals(
      Files.readString(repoRoot().resolve(".scalafmt.conf")),
      Files.readString(projectDir.resolve(".scalafmt.conf"))
    );
    assertTrue(
      Files.readString(projectDir.resolve(".gitignore")).lines().anyMatch(".scalafmt.conf"::equals),
      Files.readString(projectDir.resolve(".gitignore"))
    );

    BuildResult applied = runner(":formatted:spotlessApply").build();
    assertEquals(TaskOutcome.SUCCESS, applied.task(":formatted:spotlessScalaApply").getOutcome());
    String formattedSource = Files.readString(source);
    assertFalse(formattedSource.contains("object   Demo"), formattedSource);
    assertFalse(formattedSource.contains("x:Int"), formattedSource);

    BuildResult passed = runner(":formatted:spotlessCheck").build();
    assertEquals(TaskOutcome.SUCCESS, passed.task(":formatted:spotlessScalaCheck").getOutcome());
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

  private void writeSettingsWithConventions() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      rootProject.name = 'conventions-test'
      """
    );
  }

  private void writeSettings(String settingsGradle) throws IOException {
    Files.writeString(
      projectDir.resolve("settings.gradle"),
      settingsGradle,
      StandardCharsets.UTF_8
    );
  }

  private void writeBuild(String buildGradle) throws IOException {
    Files.writeString(projectDir.resolve("build.gradle"), buildGradle, StandardCharsets.UTF_8);
  }

  private void writeJavaSource(String relativePath) throws IOException {
    Path source = projectDir.resolve(relativePath);
    Files.createDirectories(source.getParent());
    Files.writeString(source, "class Hello {}\n", StandardCharsets.UTF_8);
  }

  private void writeExamplePlugin() throws IOException {
    Path source = projectDir.resolve("src/main/java/com/example/ExamplePlugin.java");
    Files.createDirectories(source.getParent());
    Files.writeString(
      source,
      """
      package com.example;

      import org.gradle.api.Plugin;
      import org.gradle.api.Project;

      public class ExamplePlugin implements Plugin<Project> {
        @Override
        public void apply(Project project) {
        }
      }
      """,
      StandardCharsets.UTF_8
    );
  }

  private static String confText(String maxColumnLine) {
    return "version = 3.11.5\nrunner.dialect = scala3\n" + maxColumnLine;
  }

  private static void writeManifest(Path root, String repo, String self, String includes) throws IOException {
    String items = includes.isBlank() ? " []" : "\n" + includes.stripTrailing();
    Path manifest = root.resolve(".podval/composites.yml");
    Files.createDirectories(manifest.getParent());
    Files.writeString(
      manifest,
      "repo: " + repo + "\nself: " + self + "\nincludes:" + items + "\n",
      StandardCharsets.UTF_8
    );
  }

  private static Path confCheckout(Path dir, String maxColumnLine) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("settings.gradle"), "rootProject.name = 'conf'\n", StandardCharsets.UTF_8);
    Files.writeString(dir.resolve(".scalafmt.conf"), confText(maxColumnLine), StandardCharsets.UTF_8);
    return dir;
  }

  private static void writeScalaFormatBuild(Path root) throws IOException {
    Files.writeString(root.resolve("settings.gradle"), "rootProject.name = 'format-test'\n", StandardCharsets.UTF_8);
    Files.writeString(
      root.resolve("build.gradle"),
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      podval {
        formatScala = true
      }
      """,
      StandardCharsets.UTF_8
    );
  }

  private static GradleRunner bareRunner(Path dir, String... arguments) {
    return GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments(arguments)
      .forwardOutput();
  }

  private GradleRunner runner(String... arguments) {
    String[] withConf = new String[arguments.length + 1];
    withConf[0] = "-PpodvalGradleDir=" + repoRoot();
    System.arraycopy(arguments, 0, withConf, 1, arguments.length);
    return GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments(withConf)
      .forwardOutput();
  }

  private static Path repoRoot() {
    try {
      Path dir = Path.of(
        ConventionsPluginTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()
      );
      while (dir != null && !Files.isRegularFile(dir.resolve("settings.gradle"))) {
        dir = dir.getParent();
      }
      if (dir == null) {
        throw new IllegalStateException("settings.gradle not found from the test classes");
      }
      return dir;
    } catch (java.net.URISyntaxException e) {
      throw new IllegalStateException(e);
    }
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
