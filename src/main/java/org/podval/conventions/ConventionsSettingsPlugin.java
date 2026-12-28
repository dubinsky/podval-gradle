package org.podval.conventions;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask;
import nmcp.NmcpSettings;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.file.RegularFile;
import org.gradle.api.initialization.Settings;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;

/**
 * Foojay toolchain resolver, Maven Central when the repository handler is still
 * empty at {@code settingsEvaluated}, and the versions settings plugin.
 * Reads {@code .podval/composites.yml} from the settings directory and
 * {@code includeBuild}s present library checkouts.
 * A missing include directory is skipped and logged.
 * The root {@code dependencyUpdates} task has two {@code rejectVersionIf} rules:
 * {@link VersionFilters} (non-stable versions and padded components) and
 * {@code rejectNewerZinc} (newer {@code org.scala-sbt} modules named {@code zinc_*}).
 * {@code podvalSettings.acceptVersionIf} may keep a non-stable version.
 * {@code podvalSettings.acceptBesomCoreVersions} keeps Besom {@code -core.} versions.
 * When {@code podvalCentral} is {@code true} (any case, after trim), applies
 * {@code com.gradleup.nmcp.settings} and the USER_MANAGED Central Portal block.
 */
public final class ConventionsSettingsPlugin implements Plugin<Settings> {
  public static final String PLUGIN_ID = "org.podval.conventions.settings";
  public static final String FOOJAY_PLUGIN_ID =
    "org.gradle.toolchains.foojay-resolver-convention";
  public static final String VERSIONS_SETTINGS_PLUGIN_ID =
    "io.github.ben-manes.versions.settings";
  public static final String NMCP_SETTINGS_PLUGIN_ID = "com.gradleup.nmcp.settings";
  public static final String CENTRAL_PROPERTY = "podvalCentral";
  static final String USER_MANAGED = "USER_MANAGED";
  private static final Logger LOGGER = Logging.getLogger(ConventionsSettingsPlugin.class);

  @Override
  public void apply(Settings settings) {
    // Library specs go on the list before any settingsEvaluated listener.
    // The spec list is consumed after that callback returns.
    includeLibraries(settings);
    settings.getPluginManager().apply(FOOJAY_PLUGIN_ID);
    settings.getPluginManager().apply(VERSIONS_SETTINGS_PLUGIN_ID);
    ConventionsSettingsExtension extension = settings.getExtensions().create(
      ConventionsSettingsExtension.NAME,
      ConventionsSettingsExtension.class
    );
    // The settings plugin registers dependencyUpdates on the root project only.
    // Both rejectVersionIf rules live on that task; producers inherit them.
    // Read the extension at selection time: the settings body adds hooks after apply returns.
    settings.getGradle().rootProject(project ->
      project.getTasks().withType(DependencyUpdatesTask.class).configureEach(task -> {
        task.rejectVersionIf(selection ->
          VersionFilters.reject(
            selection.getCandidate().getVersion(),
            extension::accepted
          )
        );
        task.rejectVersionIf(selection -> {
          ModuleComponentIdentifier candidate = selection.getCandidate();
          return rejectNewerZinc(
            candidate.getGroup(),
            candidate.getModule(),
            candidate.getVersion(),
            selection.getCurrentVersion()
          );
        });
      })
    );
    if (publishesToCentral(settings)) {
      settings.getPluginManager().apply(NMCP_SETTINGS_PLUGIN_ID);
      settings.getExtensions().getByType(NmcpSettings.class).centralPortal(portal -> {
        portal.getPublishingType().set(USER_MANAGED);
        portal.getUsername().set(settings.getProviders().gradleProperty("mavenCentralUsername"));
        portal.getPassword().set(settings.getProviders().gradleProperty("mavenCentralPassword"));
      });
    }
    settings.getGradle().settingsEvaluated(evaluated -> {
      var repositories = evaluated.getDependencyResolutionManagement().getRepositories();
      if (repositories.isEmpty()) {
        repositories.mavenCentral();
      }
    });
  }

  static boolean rejectNewerZinc(String group, String module, String version, String currentVersion) {
    boolean zinc = "org.scala-sbt".equals(group)
      && module != null
      && module.startsWith("zinc_");
    return zinc && currentVersion != null && version != null && !version.equals(currentVersion);
  }

  private static void includeLibraries(Settings settings) {
    RegularFile manifestFile = settings.getLayout().getSettingsDirectory().file(".podval/composites.yml");
    byte[] bytes = settings.getProviders().fileContents(manifestFile).getAsBytes().getOrNull();
    if (bytes == null) {
      return;
    }
    String manifestPath = manifestFile.getAsFile().getAbsolutePath();
    CompositesManifest.Manifest manifest;
    try {
      manifest = CompositesManifest.parse(decodeUtf8(bytes, manifestPath));
    } catch (CompositesManifest.ParseException failure) {
      throw new GradleException(manifestPath + ": " + failure.getMessage());
    }
    File settingsDir = settings.getSettingsDir();
    File settingsCanonical = canonical(settingsDir, manifestPath);
    for (CompositesManifest.Include include : manifest.includes()) {
      if (skipped(include)) {
        continue;
      }
      String relative = CompositesManifest.relativePath(manifest.selfPath(), include.path());
      String override = settings.getProviders().gradleProperty(include.property()).getOrNull();
      if (override != null && override.isBlank()) {
        LOGGER.warn(
          "org.podval.conventions.settings: skip includeBuild of {} because the property is blank",
          include.property()
        );
        continue;
      }
      String configured = override != null ? override : relative;
      File dir = CompositesManifest.configuredFile(settingsDir, configured);
      if (canonical(dir, manifestPath).equals(settingsCanonical)) {
        continue;
      }
      if (dir.isDirectory() && new File(dir, "settings.gradle").isFile()) {
        settings.includeBuild(dir);
      } else {
        String message = "org.podval.conventions.settings: skip includeBuild of "
          + include.property() + " at " + dir.getAbsolutePath()
          + " because the directory is missing or has no settings.gradle";
        if (override != null) {
          LOGGER.warn(message);
        } else {
          LOGGER.info(message);
        }
      }
    }
  }

  private static boolean skipped(CompositesManifest.Include include) {
    return "podvalGradleDir".equals(include.property());
  }

  static String decodeUtf8(byte[] bytes, String manifestPath) {
    try {
      CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
      return decoder.decode(ByteBuffer.wrap(bytes)).toString();
    } catch (CharacterCodingException failure) {
      throw new GradleException(manifestPath + ": " + failure.getMessage());
    }
  }

  private static File canonical(File file, String manifestPath) {
    try {
      return file.getCanonicalFile();
    } catch (IOException failure) {
      throw new GradleException(manifestPath + ": " + failure.getMessage());
    }
  }

  private static boolean publishesToCentral(Settings settings) {
    String raw = settings.getProviders().gradleProperty(CENTRAL_PROPERTY).getOrNull();
    if (raw == null) {
      return false;
    }
    String value = raw.trim();
    if (value.isEmpty() || value.equalsIgnoreCase("false")) {
      return false;
    }
    if (value.equalsIgnoreCase("true")) {
      return true;
    }
    throw new GradleException(CENTRAL_PROPERTY + " must be true or false: " + raw);
  }
}
