package org.podval.conventions;

import com.diffplug.gradle.spotless.SpotlessExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

/**
 * When {@code scala} is applied, writes the shared {@code .scalafmt.conf} to the
 * repository root and configures Spotless to read it.
 * Spotless reads {@code version} from that file, so the file is written first.
 */
final class ScalafmtConf {
  static final String SPOTLESS_ID = "com.diffplug.spotless";
  static final String CONF_NAME = ".scalafmt.conf";
  static final String DIR_PROPERTY = "podvalGradleDir";
  static final String URL_PROPERTY = "podvalScalafmtConfUrl";

  /**
   * Used when {@code podvalGradleDir} is unset and the settings-directory manifest is absent
   * or has no include with that property. Resolved against the settings directory.
   * The first directory that contains both {@code settings.gradle} and {@code .scalafmt.conf} wins.
   */
  private static final List<String> FALLBACKS = List.of(
    "../podval-gradle",
    "../../../podval-gradle"
  );

  private ScalafmtConf() {
  }

  static void install(Project project) {
    Project root = project.getRootProject();
    if (root.getProviders().gradleProperty(URL_PROPERTY).getOrNull() != null) {
      throw new GradleException(
        URL_PROPERTY + " is no longer supported; the plugin packages " + CONF_NAME
      );
    }
    File dest = new File(root.getRootDir(), CONF_NAME);
    File local = localConf(root);
    if (local == null || !sameFile(local, dest)) {
      String localPath = local == null ? "" : local.getAbsolutePath();
      String content = root.getProviders().of(ScalafmtConfSource.class, spec ->
        spec.getParameters().getLocalPath().set(localPath)
      ).get();
      writeIfChanged(dest, content);
      ensureGitignore(new File(root.getRootDir(), ".gitignore"));
    }
    project.getPluginManager().apply(SPOTLESS_ID);
    SpotlessExtension spotless = project.getExtensions().getByType(SpotlessExtension.class);
    spotless.scala(scala -> scala.scalafmt().configFile(dest));
  }

  private static File localConf(Project root) {
    String configured = root.getProviders().gradleProperty(DIR_PROPERTY).getOrNull();
    if (configured != null) {
      File checkout = root.file(configured);
      File conf = confIn(checkout);
      if (conf == null) {
        throw new GradleException(
          DIR_PROPERTY + " is set to " + checkout.getAbsolutePath()
            + " but that path is not a checkout with " + CONF_NAME
        );
      }
      return conf;
    }
    Directory settingsDirectory = root.getLayout().getSettingsDirectory();
    File settingsDir = settingsDirectory.getAsFile();
    RegularFile manifestFile = settingsDirectory.file(".podval/composites.yml");
    byte[] bytes = root.getProviders().fileContents(manifestFile).getAsBytes().getOrNull();
    if (bytes != null) {
      String manifestPath = manifestFile.getAsFile().getAbsolutePath();
      String text = ConventionsSettingsPlugin.decodeUtf8(bytes, manifestPath);
      CompositesManifest.Manifest manifest;
      try {
        manifest = CompositesManifest.parse(text);
      } catch (CompositesManifest.ParseException failure) {
        throw new GradleException(manifestPath + ": " + failure.getMessage());
      }
      for (CompositesManifest.Include include : manifest.includes()) {
        if (DIR_PROPERTY.equals(include.property())) {
          String relative = CompositesManifest.relativePath(manifest.selfPath(), include.path());
          return confIn(CompositesManifest.configuredFile(settingsDir, relative));
        }
      }
    }
    for (String relative : FALLBACKS) {
      File conf = confIn(CompositesManifest.configuredFile(settingsDir, relative));
      if (conf != null) {
        return conf;
      }
    }
    return null;
  }

  private static File confIn(File checkout) {
    if (!checkout.isDirectory() || !new File(checkout, "settings.gradle").isFile()) {
      return null;
    }
    File conf = new File(checkout, CONF_NAME);
    return conf.isFile() ? conf : null;
  }

  private static boolean sameFile(File left, File right) {
    try {
      return left.getCanonicalFile().equals(right.getCanonicalFile());
    } catch (IOException e) {
      throw new GradleException("Could not resolve " + left + " or " + right, e);
    }
  }

  private static void writeIfChanged(File dest, String content) {
    try {
      if (dest.isFile() && content.equals(Files.readString(dest.toPath()))) {
        return;
      }
      Files.writeString(dest.toPath(), content);
    } catch (IOException e) {
      throw new GradleException("Could not write " + dest, e);
    }
  }

  private static void ensureGitignore(File gitignore) {
    String marker = CONF_NAME;
    try {
      if (!gitignore.isFile()) {
        Files.writeString(gitignore.toPath(), marker + "\n");
        return;
      }
      String text = Files.readString(gitignore.toPath());
      for (String line : text.split("\n", -1)) {
        if (marker.equals(line.trim())) {
          return;
        }
      }
      String suffix = text.isEmpty() || text.endsWith("\n") ? marker + "\n" : "\n" + marker + "\n";
      Files.writeString(gitignore.toPath(), text + suffix);
    } catch (IOException e) {
      throw new GradleException("Could not update " + gitignore, e);
    }
  }
}
