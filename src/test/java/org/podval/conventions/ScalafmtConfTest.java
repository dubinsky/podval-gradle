package org.podval.conventions;

import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.GradleRunner;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ScalafmtConfTest extends PluginTestSupport {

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
}
