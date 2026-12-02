package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.plugins.scala.ScalaPluginExtension;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.scala.ScalaCompile;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code podval} extension, Java toolchain convention when {@code java} is present
 * (covers {@code java-library} and {@code scala}), and Scala flags when {@code scala}
 * is present. Does not apply {@code java} or {@code scala}. Disables {@code compileJava}
 * when the main Java source set is empty; the check is read when that task is configured.
 * When {@code java-gradle-plugin} is applied and {@code podval.compileJavaEnabled} is unset,
 * {@code compileJava} stays enabled. An explicit true or false still wins. Only the task
 * named {@code compileJava} changes. Does not call {@code allowJdkRestrictedAccess}.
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

    project.getPluginManager().withPlugin("java", unused -> {
      JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
      java.getToolchain().getLanguageVersion().convention(podval.getJvmLanguageVersion());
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
    });

    project.getPluginManager().withPlugin("scala", unused -> {
      ScalaPluginExtension scala = project.getExtensions().getByType(ScalaPluginExtension.class);
      scala.getScalaVersion().convention(project.getProviders().gradleProperty("scalaVersion"));
      scala.getZincVersion().convention("1.12.1");
    });

    // After the build script edits the list, including when compileScala is already realized.
    // A later afterEvaluate may still append on the task.
    project.afterEvaluate(ignored -> project.getTasks().withType(ScalaCompile.class).configureEach(
      scalaCompile -> applyScalaFlags(scalaCompile, podval)
    ));
  }

  private static boolean compileJavaEnabledByConvention(Project project) {
    // Checked when compileJava is configured, after plugins {} and afterEvaluate.
    // com.gradle.plugin-publish applies this id before it returns.
    if (project.getPluginManager().hasPlugin("java-gradle-plugin")) {
      return true;
    }
    return mainJavaSourcesPresent(project);
  }

  private static boolean mainJavaSourcesPresent(Project project) {
    JavaPluginExtension javaExtension = project.getExtensions().findByType(JavaPluginExtension.class);
    if (javaExtension == null) {
      // Realized before java is applied: do not disable a task this plugin does not own.
      return true;
    }
    SourceDirectorySet javaSourceSet = javaExtension
      .getSourceSets()
      .getByName(SourceSet.MAIN_SOURCE_SET_NAME)
      .getJava();
    return !javaSourceSet.isEmpty();
  }

  private static void applyScalaFlags(ScalaCompile scalaCompile, ConventionsExtension podval) {
    List<String> extensionFlags = podval.getScalaCompilerParameters();
    for (String flag : extensionFlags) {
      if (flag.startsWith("-release") || flag.startsWith("-java-output-version")) {
        throw new GradleException(
          "podval.scalaCompilerParameters contains '" + flag + "'; set podval.javaOutputVersion instead"
        );
      }
    }

    // Scala 2 rejects -new-syntax, -language:strictEquality, -source:future, and -java-output-version.
    boolean scala2 = scala2(scalaCompile);
    String javaOutputFlag = (scala2 ? "-release:" : "-java-output-version:")
      + podval.getJavaOutputVersion().get();
    List<String> current = scalaCompile.getScalaCompileOptions().getAdditionalParameters();
    List<String> merged = new ArrayList<>();
    if (current != null) {
      for (String flag : current) {
        if (flag.startsWith("-release")
          || flag.startsWith("-java-output-version")
          || flag.startsWith("--release")) {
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
