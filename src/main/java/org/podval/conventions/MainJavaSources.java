package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.FilePermissions;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.file.RelativePath;
import org.gradle.api.file.SourceDirectorySet;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.specs.Spec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.util.PatternSet;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.Set;

/**
 * Checks whether {@code sourceSets.main.java} contains any matching Java source file
 * via {@code File.listFiles} (avoiding {@code SourceDirectorySet.isEmpty()}).
 */
final class MainJavaSources {
  private MainJavaSources() {}

  static boolean present(Project project) {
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
    if (!visiting.add(realPath(dir))) {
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

  private static String realPath(File dir) {
    try {
      return dir.toPath().toRealPath().toString();
    } catch (IOException e) {
      return dir.getAbsolutePath();
    }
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
