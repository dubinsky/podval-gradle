package org.podval.conventions;

import com.diffplug.gradle.spotless.SpotlessExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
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
  static final String CONF_URL =
    "https://raw.githubusercontent.com/dubinsky/podval-gradle/master/.scalafmt.conf";

  /**
   * Defaults used by consumer {@code settings.gradle} files when {@code podvalGradleDir} is unset.
   * The first directory that contains both {@code settings.gradle} and {@code .scalafmt.conf} wins.
   */
  private static final List<String> CHECKOUTS = List.of(
    "../podval-gradle",
    "../../Podval/podval-gradle",
    "../../../podval-gradle"
  );

  private ScalafmtConf() {
  }

  static void install(Project project) {
    Project root = project.getRootProject();
    File dest = new File(root.getRootDir(), CONF_NAME);
    File local = localConf(root);
    if (local == null || !sameFile(local, dest)) {
      String localPath = local == null ? "" : local.getAbsolutePath();
      String url = root.getProviders().gradleProperty(URL_PROPERTY).getOrElse(CONF_URL);
      String content = root.getProviders().of(ScalafmtConfSource.class, spec -> {
        spec.getParameters().getLocalPath().set(localPath);
        spec.getParameters().getUrl().set(url);
      }).get();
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
      return confIn(root.file(configured));
    }
    for (String relative : CHECKOUTS) {
      File conf = confIn(root.file(relative));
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
