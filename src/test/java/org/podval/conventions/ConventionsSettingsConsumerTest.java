package org.podval.conventions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsSettingsConsumerTest {
  private static final Pattern SETTINGS_PIN = Pattern.compile(
    "id 'org\\.podval\\.conventions\\.settings' version '([0-9][0-9A-Za-z._-]*)'"
  );

  @TempDir
  Path projectDir;

  @Test
  void consumerIncludeBuildAppliesTheInTreeSettingsPlugin() throws IOException {
    Path checkout = repoRoot();
    String pin = settingsPin(checkout);
    Files.writeString(
      projectDir.resolve("settings.gradle"),
      consumerSettings(pin),
      StandardCharsets.UTF_8
    );
    Files.writeString(
      projectDir.resolve("build.gradle"),
      """
      plugins {
        id 'java-library'
        id 'org.podval.conventions'
        id 'org.podval.conventions.publish'
      }
      description = 'Include-build consumer'
      group = 'org.example'
      version = '1.0'
      podvalPublish {
        gitHubRepository = 'example/consumer'
        name = 'Include-build consumer'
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
    // No withPluginClasspath(): that injects class directories. A consumer resolves
    // the plugin jar through pluginManagement includeBuild.
    BuildResult result = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withArguments("help", "-PpodvalGradleDir=" + checkout)
      .forwardOutput()
      .build();
    String output = result.getOutput();
    assertTrue(output.contains("BUILD SUCCESSFUL"), output);
    assertTrue(output.contains("INCLUDED_COUNT 1"), output);
    assertTrue(output.contains(checkout.toRealPath().toString()), output);

    // jar realizes orgName; POM generation realizes the other required identity fields.
    BuildResult published = GradleRunner.create()
      .withProjectDir(projectDir.toFile())
      .withArguments(
        "jar",
        "generatePomFileForLibraryMavenPublication",
        "-PpodvalGradleDir=" + checkout
      )
      .forwardOutput()
      .build();
    String publishedOutput = published.getOutput();
    assertTrue(publishedOutput.contains("BUILD SUCCESSFUL"), publishedOutput);
    Path jar = projectDir.resolve("build/libs/consumer-settings-1.0.jar");
    assertTrue(Files.isRegularFile(jar), jar.toString());
    try (JarFile jarFile = new JarFile(jar.toFile())) {
      Manifest manifest = jarFile.getManifest();
      assertEquals(
        "Podval Group",
        manifest.getMainAttributes().getValue("Implementation-Vendor")
      );
    }
    String pom = Files.readString(
      projectDir.resolve("build/publications/library/pom-default.xml"),
      StandardCharsets.UTF_8
    );
    assertTrue(pom.contains("<name>Podval Group</name>"), pom);
    assertTrue(pom.contains("<url>https://www.podval.org</url>"), pom);
    assertTrue(pom.contains("<id>dub</id>"), pom);
    assertTrue(pom.contains("<name>Leonid Dubinsky</name>"), pom);
    assertTrue(pom.contains("<email>dub@podval.org</email>"), pom);
    assertTrue(pom.contains("<url>https://dub.podval.org</url>"), pom);
  }

  private static String consumerSettings(String pin) {
    return """
      pluginManagement {
        repositories {
          mavenCentral()
          gradlePluginPortal()
        }
        // String path: a File would call Settings.includeBuild (not a plugin build)
        // and `org.podval.conventions.settings` would not resolve.
        final String conventionsDir =
          providers.gradleProperty('podvalGradleDir').getOrElse('../podval-gradle')
        if (file(conventionsDir).isDirectory() && file("${conventionsDir}/settings.gradle").isFile()) {
          includeBuild conventionsDir
        }
      }
      plugins {
        id 'org.podval.conventions.settings' version '%s'
      }
      podvalSettings {
        acceptBesomCoreVersions()
      }
      assert pluginManager.hasPlugin('org.gradle.toolchains.foojay-resolver-convention')
      assert pluginManager.hasPlugin('org.podval.conventions.settings')
      assert pluginManager.hasPlugin('io.github.ben-manes.versions.settings')
      gradle.projectsEvaluated {
        def paths = gradle.includedBuilds.collect { it.projectDir.canonicalFile.absolutePath }.sort()
        println 'INCLUDED_COUNT ' + paths.size()
        println 'INCLUDED_PATHS ' + paths.join('|')
      }
      rootProject.name = 'consumer-settings'
      """.formatted(pin);
  }

  private static String settingsPin(Path checkout) throws IOException {
    String settings = Files.readString(checkout.resolve("settings.gradle"), StandardCharsets.UTF_8);
    Matcher matcher = SETTINGS_PIN.matcher(settings);
    if (!matcher.find()) {
      throw new IllegalStateException("settings.gradle is missing the org.podval.conventions.settings pin");
    }
    String pin = matcher.group(1);
    if (matcher.find()) {
      throw new IllegalStateException("settings.gradle must contain exactly one org.podval.conventions.settings pin");
    }
    return pin;
  }

  private static Path repoRoot() {
    try {
      Path dir = Path.of(
        ConventionsSettingsConsumerTest.class.getProtectionDomain().getCodeSource().getLocation().toURI()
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
