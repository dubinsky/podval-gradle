package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.file.FilePermissions;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.file.RelativePath;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.JavaApplication;
import org.gradle.api.plugins.JavaPlugin;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.plugins.scala.ScalaPluginExtension;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.api.tasks.scala.ScalaCompile;
import org.gradle.api.tasks.testing.Test;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.process.JavaForkOptions;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * {@code podval} extension, Java toolchain convention when {@code java} is present
 * (covers {@code java-library} and {@code scala}), and Scala flags when {@code scala}
 * is present. Does not apply {@code java} or {@code scala}. Presence is a {@code File.listFiles}
 * walk of {@code sourceSets.main.java} that requires both the source set's string
 * includes/excludes and {@code getFilter()} (including {@code **}{@code /}{@code *.java}), read
 * when {@code compileJava} is configured, not {@code SourceDirectorySet.isEmpty()}.
 * When {@code java-gradle-plugin} is applied and {@code podval.compileJavaEnabled} is unset,
 * {@code compileJava} stays enabled. An explicit true or false still wins. Only the task
 * named {@code compileJava} changes. Does not call {@code allowJdkRestrictedAccess}.
 * When {@code scala} is applied and {@code podval.formatScala} is true, writes the shared
 * {@code .scalafmt.conf} and applies Spotless. That flag defaults to false and is read in
 * {@code afterEvaluate}.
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
      // zincVersion stays on ScalaBasePlugin.DEFAULT_ZINC_VERSION.
      // ConventionsSettingsPlugin.rejectNewerZinc keeps newer org.scala-sbt:zinc_*
      // candidates out of dependencyUpdates.
      // plugins {} returns before the build script assigns formatScala.
      project.afterEvaluate(ignored -> {
        if (podval.getFormatScala().get()) {
          ScalafmtConf.install(project);
        }
      });
    });

    // After the build script edits the list, including when compileScala is already realized.
    // A later afterEvaluate may still append on the task.
    project.afterEvaluate(ignored -> project.getTasks().withType(ScalaCompile.class).configureEach(
      scalaCompile -> applyScalaFlags(scalaCompile, podval)
    ));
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
    // After the build script assigns applicationDefaultJvmArgs. run and the start script read that list.
    project.getPluginManager().withPlugin("application", unused ->
      project.afterEvaluate(ignored -> mergeRestrictedAccessIntoApplicationDefaults(project))
    );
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
    return mainJavaSourcesPresent(project);
  }

  private static boolean mainJavaSourcesPresent(Project project) {
    JavaPluginExtension javaExtension = project.getExtensions().findByType(JavaPluginExtension.class);
    if (javaExtension == null) {
      // Realized before java is applied: do not disable a task this plugin does not own.
      return true;
    }
    SourceDirectorySet javaSources = javaExtension
      .getSourceSets()
      .getByName(SourceSet.MAIN_SOURCE_SET_NAME)
      .getJava();
    // SourceDirectorySet is not a PatternSet. copyFrom(javaSources) checkcasts and throws.
    // String includes/excludes live on the patterns field. **/*.java lives on getFilter().
    PatternSet patterns = new PatternSet();
    if (!javaSources.getIncludes().isEmpty()) {
      patterns.setIncludes(javaSources.getIncludes());
    }
    if (!javaSources.getExcludes().isEmpty()) {
      patterns.setExcludes(javaSources.getExcludes());
    }
    PatternSet typeFilter = new PatternSet();
    typeFilter.copyFrom(javaSources.getFilter());
    Spec<FileTreeElement> patternSpec = patterns.getAsSpec();
    Spec<FileTreeElement> filterSpec = typeFilter.getAsSpec();
    for (File dir : javaSources.getSrcDirs()) {
      if (treeHasMatch(dir, dir, patternSpec, filterSpec, new HashSet<>())) {
        return true;
      }
    }
    return false;
  }

  private static boolean treeHasMatch(
    File root,
    File dir,
    Spec<FileTreeElement> patternSpec,
    Spec<FileTreeElement> filterSpec,
    Set<String> visiting
  ) {
    if (!dir.isDirectory()) {
      return false;
    }
    if (!visiting.add(dir.getAbsolutePath())) {
      return false;
    }
    File[] children = dir.listFiles();
    if (children == null) {
      throw new GradleException("Could not list contents of directory '" + dir + "'.");
    }
    for (File child : children) {
      if (child.isDirectory()) {
        // exclude 'generated' matches this directory, not generated/Foo.java.
        ListedFile listed = new ListedFile(root, child, true);
        if (!patternSpec.isSatisfiedBy(listed) || !filterSpec.isSatisfiedBy(listed)) {
          continue;
        }
        if (treeHasMatch(root, child, patternSpec, filterSpec, visiting)) {
          return true;
        }
      } else {
        ListedFile listed = new ListedFile(root, child, false);
        if (patternSpec.isSatisfiedBy(listed) && filterSpec.isSatisfiedBy(listed)) {
          return true;
        }
      }
    }
    return false;
  }

  private static void applyScalaFlags(ScalaCompile scalaCompile, ConventionsExtension podval) {
    List<String> extensionFlags = podval.getScalaCompilerParameters();
    for (String flag : extensionFlags) {
      ConventionsExtension.rejectJavaOutputFlag(flag);
    }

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

  private static final class ListedFile implements FileTreeElement {
    private final File file;
    private final boolean directory;
    private final RelativePath relativePath;

    private ListedFile(File root, File child, boolean directory) {
      this.file = child;
      this.directory = directory;
      String relative = root.toPath().relativize(child.toPath()).toString()
        .replace(File.separatorChar, '/');
      // The boolean is endsWithFile. parse(true) makes **/*.java reject a directory.
      this.relativePath = RelativePath.parse(!directory, relative);
    }

    @Override
    public File getFile() {
      return file;
    }

    @Override
    public boolean isDirectory() {
      return directory;
    }

    @Override
    public long getLastModified() {
      return file.lastModified();
    }

    @Override
    public long getSize() {
      return file.length();
    }

    @Override
    public InputStream open() {
      throw new UnsupportedOperationException();
    }

    @Override
    public void copyTo(OutputStream output) {
      throw new UnsupportedOperationException();
    }

    @Override
    public boolean copyTo(File target) {
      throw new UnsupportedOperationException();
    }

    @Override
    public String getName() {
      return file.getName();
    }

    @Override
    public String getPath() {
      return relativePath.getPathString();
    }

    @Override
    public RelativePath getRelativePath() {
      return relativePath;
    }

    @Override
    public FilePermissions getPermissions() {
      throw new UnsupportedOperationException();
    }
  }
}
