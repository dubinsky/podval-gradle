package org.podval.conventions;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsSettingsIncludesTest {
  @TempDir
  Path projectDir;

  @Test
  void absentManifestIncludesNothingAndReusesTheCache() throws IOException {
    Path consumer = consumer("absent");
    writeSettings(consumer, settings("", ""));
    BuildResult first = run(consumer, "help", "--configuration-cache");
    assertTrue(first.getOutput().contains("INCLUDED_COUNT 0"), first.getOutput());
    assertTrue(first.getOutput().contains("BUILD SUCCESSFUL"), first.getOutput());
    BuildResult second = run(consumer, "help", "--configuration-cache");
    assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
  }

  @Test
  void emptyIncludesLeavesFoojayAndOneMavenRepo() throws IOException {
    Path consumer = consumer("empty");
    writeSettings(
      consumer,
      """
      plugins {
        id 'org.podval.conventions.settings'
      }
      gradle.settingsEvaluated { evaluated ->
        assert pluginManager.hasPlugin('org.gradle.toolchains.foojay-resolver-convention')
        def repositories = evaluated.dependencyResolutionManagement.repositories
        assert repositories.size() == 1
        assert repositories[0].name == 'MavenRepo'
      }
      gradle.projectsEvaluated {
        println 'INCLUDED_COUNT ' + gradle.includedBuilds.size()
      }
      rootProject.name = 'empty-includes'
      """
    );
    writeManifest(consumer, manifest("dubinsky/podval-gradle", "Podval/podval-gradle", ""));
    BuildResult result = run(consumer, "help");
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  @Test
  void derivedSiblingWithSettingsIsIncluded() throws IOException {
    Path consumer = consumer("site");
    Path xml = checkout("xml");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, xml);
  }

  @Test
  void missingDerivedDirectoryIsNotIncluded() throws IOException {
    Path consumer = consumer("site");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult quiet = run(consumer, "help");
    assertTrue(quiet.getOutput().contains("INCLUDED_COUNT 0"), quiet.getOutput());
    assertTrue(quiet.getOutput().contains("BUILD SUCCESSFUL"), quiet.getOutput());
    assertFalse(quiet.getOutput().contains("skip includeBuild of xmlDir"), quiet.getOutput());
    BuildResult result = run(consumer, "help", "--info");
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
    assertTrue(
      result.getOutput().contains(
        "skip includeBuild of xmlDir at " + consumer.resolve("../xml").toAbsolutePath()
      ),
      result.getOutput()
    );
  }

  @Test
  void directoryWithoutSettingsIsNotIncluded() throws IOException {
    Path consumer = consumer("site");
    Files.createDirectories(projectDir.resolve("xml"));
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help", "--info");
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
    assertTrue(
      result.getOutput().contains(
        "skip includeBuild of xmlDir at " + consumer.resolve("../xml").toAbsolutePath()
      ),
      result.getOutput()
    );
  }

  @Test
  void propertyOverrideIsIncludedWhenTheDerivedPathMisses() throws IOException {
    Path consumer = consumer("site");
    Path override = checkout("override");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help", "-PxmlDir=" + override);
    assertIncluded(result, override);
  }

  @Test
  void propertyOverrideWinsOverAPresentDerivedDirectory() throws IOException {
    Path consumer = consumer("site");
    checkout("xml");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    Path missing = projectDir.resolve("missing-override");
    BuildResult result = run(consumer, "help", "-PxmlDir=" + missing);
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertTrue(
      result.getOutput().contains("skip includeBuild of xmlDir at " + missing.toAbsolutePath()),
      result.getOutput()
    );

    Path notCheckout = projectDir.resolve("not-a-checkout");
    Files.createDirectories(notCheckout);
    BuildResult withoutSettings = run(consumer, "help", "-PxmlDir=" + notCheckout);
    assertTrue(withoutSettings.getOutput().contains("INCLUDED_COUNT 0"), withoutSettings.getOutput());
    assertTrue(
      withoutSettings.getOutput().contains(
        "skip includeBuild of xmlDir at " + notCheckout.toAbsolutePath()
      ),
      withoutSettings.getOutput()
    );
  }

  @Test
  void blankPropertyOverrideLogsWarningAndSkipsInclude() throws IOException {
    Path consumer = consumer("site");
    checkout("xml");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help", "-PxmlDir=");
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
    assertTrue(
      result.getOutput().contains("skip includeBuild of xmlDir because the property is blank"),
      result.getOutput()
    );
  }

  @Test
  void podvalGradleDirIsNotIncluded() throws IOException {
    Path consumer = consumer("site");
    checkout("podval-gradle");
    writeManifest(
      consumer,
      manifest(
        "dubinsky/www.podval.org",
        "Podval/www.podval.org",
        """
          - repo: dubinsky/podval-gradle
            path: Podval/podval-gradle
            property: podvalGradleDir
        """
      )
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(
      consumer,
      "help",
      "-PpodvalGradleDir=" + projectDir.resolve("podval-gradle")
    );
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
  }

  @Test
  void scalajsGradleDirIsIncluded() throws IOException {
    Path consumer = consumer("site");
    Path checkout = checkout("scalajs-gradle");
    writeManifest(
      consumer,
      manifest(
        "dubinsky/cross-compile-example",
        "Podval/cross-compile-example",
        """
          - repo: dubinsky/scalajs-gradle
            path: Podval/scalajs-gradle
            property: scalajsGradleDir
        """
      )
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(
      consumer,
      "help",
      "-PscalajsGradleDir=" + projectDir.resolve("scalajs-gradle")
    );
    assertIncluded(result, checkout);
  }

  @Test
  void coordinateIsIncludedWhenThePropertyIsNotSkipped() throws IOException {
    Path consumer = consumer("site");
    Path checkout = checkout("podval-gradle");
    writeManifest(
      consumer,
      libraryManifest("libraryDir", "dubinsky/podval-gradle", "Podval/podval-gradle")
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, checkout);
  }

  @Test
  void propertySkipsWhenTheCoordinateDoesNotMatch() throws IOException {
    Path consumer = consumer("site");
    checkout("widgets");
    writeManifest(
      consumer,
      libraryManifest("podvalGradleDir", "example/widgets", "Podval/widgets")
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 0"), result.getOutput());
  }

  @Test
  void scalajsCoordinateIsIncludedWhenThePropertyIsNotSkipped() throws IOException {
    Path consumer = consumer("site");
    Path checkout = checkout("scalajs-gradle");
    writeManifest(
      consumer,
      libraryManifest("widgetsDir", "dubinsky/scalajs-gradle", "Podval/scalajs-gradle")
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, checkout);
  }

  @Test
  void scalajsPropertyIsIncludedWhenTheCoordinateDoesNotMatch() throws IOException {
    Path consumer = consumer("site");
    Path checkout = checkout("scalajs");
    writeManifest(
      consumer,
      libraryManifest("scalajsGradleDir", "example/scalajs", "Podval/scalajs")
    );
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, checkout);
  }

  @Test
  void sitePublisherDirIsIncluded() throws IOException {
    Path consumer = consumer("site");
    Path publisher = checkout("site-publisher");
    writeManifest(consumer, libraryManifest("sitePublisherDir", "dubinsky/site-publisher", "Podval/site-publisher"));
    writeSettings(consumer, settings("", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, publisher);
  }

  @Test
  void pairIncludeCollapsesToOneBuild() throws IOException {
    Path consumer = consumer("site");
    Path publisher = checkout("site-publisher");
    writeManifest(consumer, libraryManifest("sitePublisherDir", "dubinsky/site-publisher", "Podval/site-publisher"));
    writeSettings(consumer, settings("includeBuild '../site-publisher'\n", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, publisher);
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 1"), result.getOutput());
  }

  @Test
  void scalajsPairIncludeCollapsesToOneBuild() throws IOException {
    Path consumer = consumer("site");
    Path scalajs = checkout("scalajs-gradle");
    writeManifest(consumer, libraryManifest("scalajsGradleDir", "dubinsky/scalajs-gradle", "Podval/scalajs-gradle"));
    writeSettings(consumer, settings("includeBuild '../scalajs-gradle'\n", ""));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, scalajs);
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 1"), result.getOutput());
  }

  @Test
  void tripleIncludeCollapsesToOneBuild() throws IOException {
    Path consumer = consumer("site");
    Path publisher = checkout("site-publisher");
    writeManifest(consumer, libraryManifest("sitePublisherDir", "dubinsky/site-publisher", "Podval/site-publisher"));
    writeSettings(
      consumer,
      settings(
        "includeBuild '../site-publisher'\n",
        "includeBuild(file('../site-publisher'))\n"
      )
    );
    BuildResult result = run(consumer, "help");
    assertIncluded(result, publisher);
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 1"), result.getOutput());
  }

  @Test
  void malformedManifestFailsConfiguration() throws IOException {
    Path consumer = consumer("bad");
    writeSettings(consumer, settings("", ""));
    assertMalformed(consumer, "repo: dubinsky/xml\nself: Podval/xml\nincludes:\n  - repo: dubinsky/podval-gradle\n    path: Podval/podval-gradle\n", "include is missing property");
    assertMalformed(consumer, "repo:\tdubinsky/xml\nself: Podval/xml\nincludes: []\n", "tabs are not allowed");
    assertMalformed(consumer, "repo: dubinsky/xml\nself: Podval/xml\nnote: extra\nincludes: []\n", "unknown key: note");
  }

  @Test
  void changedManifestDoesNotReuseTheCache() throws IOException {
    Path consumer = consumer("cache");
    Path xml = checkout("xml");
    writeManifest(consumer, manifest("dubinsky/site-publisher", "Podval/site-publisher", ""));
    writeSettings(consumer, settings("", ""));
    run(consumer, "help", "--configuration-cache");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    BuildResult second = run(consumer, "help", "--configuration-cache");
    assertFalse(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    assertIncluded(second, xml);
  }

  @Test
  void directoryThatAppearsLaterDoesNotReuseTheCache() throws IOException {
    Path consumer = consumer("appear");
    writeManifest(consumer, libraryManifest("xmlDir", "dubinsky/xml", "Podval/xml"));
    writeSettings(consumer, settings("", ""));
    BuildResult first = run(consumer, "help", "--configuration-cache");
    assertTrue(first.getOutput().contains("INCLUDED_COUNT 0"), first.getOutput());
    Path xml = checkout("xml");
    BuildResult second = run(consumer, "help", "--configuration-cache");
    assertFalse(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
    assertIncluded(second, xml);
  }

  @Test
  void settingsScriptIncludeSurvivesAMissingManifest() throws IOException {
    Path consumer = consumer("besom");
    Path pulumi = checkout("pulumi");
    writeSettings(consumer, settings("", "includeBuild(file('../pulumi'))\n"));
    BuildResult result = run(consumer, "help");
    assertIncluded(result, pulumi);
    assertTrue(result.getOutput().contains("BUILD SUCCESSFUL"), result.getOutput());
  }

  private void assertMalformed(Path consumer, String text, String message) throws IOException {
    writeManifest(consumer, text);
    BuildResult result = GradleRunner.create()
      .withProjectDir(consumer.toFile())
      .withPluginClasspath()
      .withArguments("help")
      .buildAndFail();
    String manifest = consumer.resolve(".podval/composites.yml").toAbsolutePath().toString();
    assertTrue(result.getOutput().contains(manifest), result.getOutput());
    assertTrue(result.getOutput().contains(message), result.getOutput());
  }

  private static void assertIncluded(BuildResult result, Path checkout) throws IOException {
    String path = checkout.toRealPath().toString();
    assertTrue(result.getOutput().contains("INCLUDED_COUNT 1"), result.getOutput());
    assertTrue(result.getOutput().contains(path), result.getOutput());
  }

  private Path consumer(String name) throws IOException {
    Path dir = projectDir.resolve(name);
    Files.createDirectories(dir);
    return dir;
  }

  private Path checkout(String name) throws IOException {
    Path dir = projectDir.resolve(name);
    Files.createDirectories(dir);
    Files.writeString(
      dir.resolve("settings.gradle"),
      "rootProject.name = '" + name + "'\n",
      StandardCharsets.UTF_8
    );
    return dir;
  }

  private static void writeSettings(Path consumer, String text) throws IOException {
    Files.writeString(consumer.resolve("settings.gradle"), text, StandardCharsets.UTF_8);
  }

  private static void writeManifest(Path consumer, String text) throws IOException {
    Path manifest = consumer.resolve(".podval/composites.yml");
    Files.createDirectories(manifest.getParent());
    Files.writeString(manifest, text, StandardCharsets.UTF_8);
  }

  private static String settings(String pluginManagementIncludes, String bodyIncludes) {
    return """
      pluginManagement {
        %s
      }
      plugins {
        id 'org.podval.conventions.settings'
      }
      %s
      gradle.projectsEvaluated {
        def paths = gradle.includedBuilds.collect { it.projectDir.canonicalFile.absolutePath }.sort()
        println 'INCLUDED_COUNT ' + paths.size()
        println 'INCLUDED_PATHS ' + paths.join('|')
      }
      rootProject.name = 'includes-test'
      """.formatted(pluginManagementIncludes, bodyIncludes);
  }

  private static String libraryManifest(String property, String repo, String path) {
    return manifest(
      "dubinsky/www.podval.org",
      "Podval/www.podval.org",
      "  - repo: " + repo + "\n    path: " + path + "\n    property: " + property
    );
  }

  private static String manifest(String repo, String self, String includes) {
    String items = includes.isBlank() ? " []" : "\n" + includes.stripTrailing();
    return "repo: " + repo + "\nself: " + self + "\nincludes:" + items + "\n";
  }

  private static BuildResult run(Path consumer, String... arguments) {
    return GradleRunner.create()
      .withProjectDir(consumer.toFile())
      .withPluginClasspath()
      .withArguments(arguments)
      .build();
  }
}
