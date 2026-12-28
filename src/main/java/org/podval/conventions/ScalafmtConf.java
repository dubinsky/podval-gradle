package org.podval.conventions;

import com.diffplug.gradle.spotless.SpotlessExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.Directory;
import org.gradle.api.plugins.ExtraPropertiesExtension;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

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
  private static final String SYNCED_EXTRA = "org.podval.conventions.scalafmtConfSynced";

  private ScalafmtConf() {
  }

  static void install(Project project) {
    Project root = project.getRootProject();
    if (root.getProviders().gradleProperty(URL_PROPERTY).getOrNull() != null) {
      throw new GradleException(
        URL_PROPERTY + " is no longer supported; the plugin packages " + CONF_NAME
      );
    }
    Directory settingsDirectory = root.getLayout().getSettingsDirectory();
    File settingsDir = settingsDirectory.getAsFile();
    File dest = new File(settingsDir, CONF_NAME);
    ExtraPropertiesExtension extra = root.getExtensions().getExtraProperties();
    if (!extra.has(SYNCED_EXTRA)) {
      File local = localConf(root, settingsDirectory);
      if (local == null || !sameFile(local, dest)) {
        String localPath = local == null ? "" : local.getAbsolutePath();
        String content = root.getProviders().of(ScalafmtConfSource.class, spec ->
          spec.getParameters().getLocalPath().set(localPath)
        ).get();
        writeIfChanged(dest, content);
        ensureGitignore(new File(settingsDir, ".gitignore"));
      }
      extra.set(SYNCED_EXTRA, Boolean.TRUE);
    }
    project.getPluginManager().apply(SPOTLESS_ID);
    SpotlessExtension spotless = project.getExtensions().getByType(SpotlessExtension.class);
    spotless.scala(scala -> scala.scalafmt().configFile(dest));
  }

  private static File localConf(Project root, Directory settingsDirectory) {
    File settingsDir = settingsDirectory.getAsFile();
    String configured = root.getProviders().gradleProperty(DIR_PROPERTY).getOrNull();
    if (configured != null && !configured.isBlank()) {
      File checkout = CompositesManifest.configuredFile(settingsDir, configured);
      File conf = confIn(checkout);
      if (conf == null) {
        throw new GradleException(
          DIR_PROPERTY + " is set to " + checkout.getAbsolutePath()
            + " but that path is not a checkout with " + CONF_NAME
        );
      }
      return conf;
    }
    CompositesManifest.Manifest manifest =
      CompositesManifest.load(settingsDirectory, root.getProviders());
    if (manifest != null) {
      for (CompositesManifest.Include include : manifest.includes()) {
        if (DIR_PROPERTY.equals(include.property())) {
          String relative = manifest.selfPath().relativeTo(include.path());
          return confIn(CompositesManifest.configuredFile(settingsDir, relative));
        }
      }
    }
    return null;
  }

  private static File confIn(File checkout) {
    if (!CompositesManifest.isGradleCheckout(checkout)) {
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
