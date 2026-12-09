package org.podval.conventions;

import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask;
import nmcp.NmcpSettings;
import org.gradle.api.Plugin;
import org.gradle.api.artifacts.component.ModuleComponentIdentifier;
import org.gradle.api.initialization.Settings;

/**
 * Foojay toolchain resolver, Maven Central when the repository handler is still
 * empty at {@code settingsEvaluated}, and the versions settings plugin.
 * The root {@code dependencyUpdates} task has two {@code rejectVersionIf} rules:
 * {@link VersionFilters} (non-stable versions and padded components) and
 * {@code rejectNewerZinc} (newer {@code org.scala-sbt} modules named {@code zinc_*}).
 * {@code podvalSettings.acceptVersionIf} may keep a non-stable version.
 * When {@code podvalCentral=true}, applies {@code com.gradleup.nmcp.settings} and
 * the USER_MANAGED Central Portal block.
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

  @Override
  public void apply(Settings settings) {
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

  private static boolean publishesToCentral(Settings settings) {
    return settings.getProviders()
      .gradleProperty(CENTRAL_PROPERTY)
      .map("true"::equals)
      .getOrElse(false);
  }
}
