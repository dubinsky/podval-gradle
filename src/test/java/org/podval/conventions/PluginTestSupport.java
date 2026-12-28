package org.podval.conventions;

import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

abstract class PluginTestSupport {
  @TempDir
  Path projectDir;

  void writeSettingsWithConventions() throws IOException {
    writeSettings(
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      rootProject.name = 'conventions-test'
      """
    );
  }

  void writeSettings(String settingsGradle) throws IOException {
    Files.writeString(
      projectDir.resolve("settings.gradle"),
      settingsGradle,
      StandardCharsets.UTF_8
    );
  }

  void writeBuild(String buildGradle) throws IOException {
    Files.writeString(projectDir.resolve("build.gradle"), buildGradle, StandardCharsets.UTF_8);
  }

  void writeJavaSource(String relativePath) throws IOException {
    Path source = projectDir.resolve(relativePath);
    Files.createDirectories(source.getParent());
    Files.writeString(source, "class Hello {}\n", StandardCharsets.UTF_8);
  }

  void writeExamplePlugin() throws IOException {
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

  static GradleRunner bareRunner(Path dir, String... arguments) {
    return GradleRunner.create()
      .withProjectDir(dir.toFile())
      .withPluginClasspath()
      .withArguments(arguments)
      .forwardOutput();
  }

  GradleRunner runner(String... arguments) {
    String[] withConf = new String[arguments.length + 1];
    withConf[0] = "-PpodvalGradleDir=" + repoRoot();
    System.arraycopy(arguments, 0, withConf, 1, arguments.length);
    return GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withPluginClasspath()
      .withArguments(withConf)
      .forwardOutput();
  }

  static Path repoRoot() {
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
}
