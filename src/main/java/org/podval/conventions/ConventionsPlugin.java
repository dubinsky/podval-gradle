package org.podval.conventions;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.plugins.scala.ScalaPluginExtension;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.scala.ScalaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.process.JavaForkOptions;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code podval} extension, Java toolchain convention when {@code java} is present
 * (covers {@code java-library} and {@code scala}), and Scala flags when {@code scala}
 * is present. Does not apply {@code java} or {@code scala}. Presence is a {@code File.listFiles}
 * walk of {@code sourceSets.main.java} that requires both the source set's string
 * includes/excludes and {@code getFilter()} (including {@code **}{@code /}{@code *.java}), read
 * in {@code afterEvaluate} when {@code compileJava} is configured, not
 * {@code SourceDirectorySet.isEmpty()}.
 * When {@code java-gradle-plugin} is applied and {@code podval.compileJavaEnabled} is unset,
 * {@code compileJava} stays enabled. An explicit true or false still wins. Only the task
 * named {@code compileJava} changes. Does not call {@code allowJdkRestrictedAccess}.
 * When {@code scala} is applied and {@code podval.formatScala} is true, writes the shared
 * {@code .scalafmt.conf} and applies Spotless. That flag defaults to false and is read in
 * {@code afterEvaluate}.
 * When {@code scala} is applied, {@code scala.scalaVersion} is conventioned from the
 * {@code scalaVersion} Gradle property only when that property is present.
 * {@code dependencyUpdates} comes from {@code org.podval.conventions.settings}.
 */
public final class ConventionsPlugin implements Plugin<Project> {
  public static final String PLUGIN_ID = "org.podval.conventions";
  public static final int JVM = 25;

  @Override
  public void apply(Project project) {
    ConventionsExtension podval =
      project.getExtensions().create(ConventionsExtension.NAME, ConventionsExtension.class);
    podval.getJvmLanguageVersion().convention(JavaLanguageVersion.of(JVM));
    podval.getJavaOutputVersion().convention(
      podval.getJvmLanguageVersion().map(JavaLanguageVersion::asInt)
    );
    podval.getCompileJavaEnabled().convention(project.provider(
      () -> compileJavaEnabledByConvention(project)
    ));
    podval.getFormatScala().convention(false);
    podval.onAllowJdkRestrictedAccess(() -> configureJdkRestrictedAccess(project));

    project.getPluginManager().withPlugin("java", unused -> {
      JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
      java.getToolchain().getLanguageVersion().convention(podval.getJvmLanguageVersion());
    });

    project.getPluginManager().withPlugin("scala", unused -> {
      ScalaPluginExtension scala = project.getExtensions().getByType(ScalaPluginExtension.class);
      // convention(absent Provider) replaces an earlier convention, so apply the
      // property only when it is present. The configuration-time isPresent() check
      // is the configuration-cache input.
      Provider<String> scalaVersionProperty = project.getProviders().gradleProperty("scalaVersion");
      if (scalaVersionProperty.isPresent()) {
        scala.getScalaVersion().convention(scalaVersionProperty);
      }
      // zincVersion stays on ScalaBasePlugin.DEFAULT_ZINC_VERSION.
      // ConventionsSettingsPlugin.rejectNewerZinc keeps newer org.scala-sbt:zinc_*
      // candidates out of dependencyUpdates.
    });

    // After the build script edits formatScala, allowJdkRestrictedAccess/applicationDefaultJvmArgs,
    // compileJavaEnabled, and scalaCompilerParameters, including when compileJava or compileScala
    // is already realized. A later afterEvaluate may still append on the task.
    project.afterEvaluate(ignored -> {
      if (project.getPluginManager().hasPlugin("scala") && podval.getFormatScala().get()) {
        ScalafmtConf.install(project);
      }
      if (podval.isJdkRestrictedAccess() && project.getPluginManager().hasPlugin("application")) {
        mergeRestrictedAccessIntoApplicationDefaults(project);
      }
      if (project.getPluginManager().hasPlugin("java")) {
        project.getTasks().withType(JavaCompile.class).configureEach(task -> {
          if (!JavaPlugin.COMPILE_JAVA_TASK_NAME.equals(task.getName())) {
            return;
          }
          if (!podval.getCompileJavaEnabled().get()) {
            task.setEnabled(false);
            project.getLogger().info(
              "podval: disabled compileJava on {} because podval.compileJavaEnabled is false",
              project.getPath()
            );
          }
        });
      }
      project.getTasks().withType(ScalaCompile.class).configureEach(
        scalaCompile -> applyScalaFlags(scalaCompile, podval)
      );
    });
  }

  private static void configureJdkRestrictedAccess(Project project) {
    project.getTasks().withType(JavaExec.class).configureEach(task -> {
      // jvmArgs replaces run's convention from applicationDefaultJvmArgs.
      if ("run".equals(task.getName())) {
        return;
      }
      addRestrictedAccessArgs(task);
    });
    project.getTasks().withType(Test.class).configureEach(ConventionsPlugin::addRestrictedAccessArgs);
    if (project.getState().getExecuted()) {
      project.getPluginManager().withPlugin("application", unused ->
        mergeRestrictedAccessIntoApplicationDefaults(project)
      );
    }
  }

  private static void mergeRestrictedAccessIntoApplicationDefaults(Project project) {
    JavaApplication application = project.getExtensions().getByType(JavaApplication.class);
    List<String> merged = new ArrayList<>();
    Iterable<String> current = application.getApplicationDefaultJvmArgs();
    if (current != null) {
      for (String arg : current) {
        merged.add(arg);
      }
    }
    for (String arg : ConventionsExtension.restrictedAccessJvmArgs()) {
      if (!merged.contains(arg)) {
        merged.add(arg);
      }
    }
    application.setApplicationDefaultJvmArgs(merged);
  }

  private static void addRestrictedAccessArgs(JavaForkOptions fork) {
    List<String> current = fork.getJvmArgs();
    List<String> have = current == null ? List.of() : current;
    for (String arg : ConventionsExtension.restrictedAccessJvmArgs()) {
      if (!have.contains(arg)) {
        fork.jvmArgs(arg);
      }
    }
  }

  private static boolean compileJavaEnabledByConvention(Project project) {
    // Checked when compileJava is configured, after plugins {} and afterEvaluate.
    // com.gradle.plugin-publish applies this id before it returns.
    if (project.getPluginManager().hasPlugin("java-gradle-plugin")) {
      return true;
    }
    return MainJavaSources.present(project);
  }

  private static void applyScalaFlags(ScalaCompile scalaCompile, ConventionsExtension podval) {
    List<String> extensionFlags = podval.getScalaCompilerParameters();

    // Scala 2 rejects -new-syntax, -language:strictEquality, -source:future, and -java-output-version.
    boolean scala2 = scala2(scalaCompile);
    String javaOutputFlag = (scala2 ? "-release:" : "-java-output-version:")
      + podval.getJavaOutputVersion().get();
    List<String> current = scalaCompile.getScalaCompileOptions().getAdditionalParameters();
    List<String> merged = new ArrayList<>();
    if (current != null) {
      for (int i = 0; i < current.size(); i++) {
        String flag = current.get(i);
        if (ConventionsExtension.isExactJavaOutputFlag(flag)) {
          if (i + 1 < current.size() && !current.get(i + 1).startsWith("-")) {
            i++;
          }
          continue;
        }
        if (ConventionsExtension.isJavaOutputFlag(flag)) {
          continue;
        }
        merged.add(flag);
      }
    }
    merged.add(0, javaOutputFlag);
    for (String flag : extensionFlags) {
      if (scala2 && scala3Only(flag)) {
        continue;
      }
      if (!merged.contains(flag)) {
        merged.add(flag);
      }
    }
    scalaCompile.getScalaCompileOptions().setAdditionalParameters(merged);
  }

  private static boolean scala2(ScalaCompile scalaCompile) {
    ScalaPluginExtension scala =
      scalaCompile.getProject().getExtensions().findByType(ScalaPluginExtension.class);
    if (scala == null) {
      return false;
    }
    String version = scala.getScalaVersion().getOrNull();
    return version != null && (version.startsWith("2.") || version.equals("2"));
  }

  private static boolean scala3Only(String flag) {
    return "-new-syntax".equals(flag)
      || "-language:strictEquality".equals(flag)
      || "-source:future".equals(flag);
  }
}
