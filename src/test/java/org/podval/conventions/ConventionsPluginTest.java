package org.podval.conventions;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsPluginTest extends PluginTestSupport {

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
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.9.0'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  @Test
  void scalaVersionFromProjectProperty() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
        id 'org.podval.conventions'
      }
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.9.0'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse("-PscalaVersion=3.9.0");
  }

  @Test
  void conventionsAppliedBeforeScalaUsesProperty() throws IOException {
    writeSettingsWithConventions();
    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "scalaVersion=3.9.0\n",
      StandardCharsets.UTF_8
    );
    writeBuild(
      """
      plugins {
        id 'org.podval.conventions'
        id 'scala'
      }
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.9.0'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  @Test
  void earlierScalaVersionConventionSurvivesWhenConventionsAppliedBeforeScala() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      pluginManager.withPlugin('scala') {
        scala.scalaVersion.convention('3.7.4')
      }
      apply plugin: 'org.podval.conventions'
      apply plugin: 'scala'
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.7.4'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  @Test
  void configurationCacheInvalidatesWhenScalaVersionPresenceOrValueChanges() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.scalaVersion.convention('3.7.4')
      apply plugin: 'org.podval.conventions'
      def version = scala.scalaVersion.get()
      tasks.register('printScalaVersion') {
        doLast {
          println 'SCALA_VERSION=' + version
        }
      }
      """
    );

    BuildResult absent = runner("printScalaVersion", "--configuration-cache").build();
    assertTrue(absent.getOutput().contains("SCALA_VERSION=3.7.4"), absent.getOutput());

    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "scalaVersion=3.9.0\n",
      StandardCharsets.UTF_8
    );
    BuildResult set = runner("printScalaVersion", "--configuration-cache").build();
    assertFalse(set.getOutput().contains("Reusing configuration cache."), set.getOutput());
    assertTrue(set.getOutput().contains("SCALA_VERSION=3.9.0"), set.getOutput());

    Files.writeString(
      projectDir.resolve("gradle.properties"),
      "scalaVersion=2.13.18\n",
      StandardCharsets.UTF_8
    );
    BuildResult changed = runner("printScalaVersion", "--configuration-cache").build();
    assertFalse(changed.getOutput().contains("Reusing configuration cache."), changed.getOutput());
    assertTrue(changed.getOutput().contains("SCALA_VERSION=2.13.18"), changed.getOutput());

    Files.deleteIfExists(projectDir.resolve("gradle.properties"));
    BuildResult cleared = runner("printScalaVersion", "--configuration-cache").build();
    assertFalse(cleared.getOutput().contains("Reusing configuration cache."), cleared.getOutput());
    assertTrue(cleared.getOutput().contains("SCALA_VERSION=3.7.4"), cleared.getOutput());
  }

  @Test
  void earlierScalaVersionConventionSurvivesWhenPropertyAbsent() throws IOException {
    writeSettingsWithConventions();
    writeBuild(
      """
      plugins {
        id 'scala'
      }
      scala.scalaVersion.convention('3.7.4')
      apply plugin: 'org.podval.conventions'
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.7.4'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  @Test
  void scalaVersionPropertyWinsOverEarlierConvention() throws IOException {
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
      }
      scala.scalaVersion.convention('2.13.18')
      apply plugin: 'org.podval.conventions'
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '3.9.0'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  @Test
  void scalaVersionAssignmentWinsOverProperty() throws IOException {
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
      scala.scalaVersion = '2.13.18'
      def version = scala.scalaVersion.get()
      tasks.register('assertScalaVersion') {
        doLast {
          assert version == '2.13.18'
        }
      }
      """
    );
    assertScalaVersionConfigurationCacheReuse();
  }

  private void assertScalaVersionConfigurationCacheReuse(String... extraArgs) {
    BuildResult result = runner(scalaVersionArgs(extraArgs)).build();
    assertEquals(TaskOutcome.SUCCESS, result.task(":assertScalaVersion").getOutcome());
    String[] cachedArgs = scalaVersionArgs(extraArgs, "--configuration-cache");
    BuildResult cachedFirst = runner(cachedArgs).build();
    assertEquals(TaskOutcome.SUCCESS, cachedFirst.task(":assertScalaVersion").getOutcome());
    BuildResult cachedSecond = runner(cachedArgs).build();
    assertEquals(TaskOutcome.SUCCESS, cachedSecond.task(":assertScalaVersion").getOutcome());
    assertTrue(cachedSecond.getOutput().contains("Reusing configuration cache."), cachedSecond.getOutput());
  }

  private static String[] scalaVersionArgs(String... extraArgs) {
    String[] args = new String[extraArgs.length + 1];
    args[0] = "assertScalaVersion";
    System.arraycopy(extraArgs, 0, args, 1, extraArgs.length);
    return args;
  }

  private static String[] scalaVersionArgs(String[] extraArgs, String last) {
    String[] args = new String[extraArgs.length + 2];
    args[0] = "assertScalaVersion";
    System.arraycopy(extraArgs, 0, args, 1, extraArgs.length);
    args[args.length - 1] = last;
    return args;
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
}
