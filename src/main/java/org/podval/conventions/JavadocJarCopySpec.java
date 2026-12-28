package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.internal.file.copy.CopySpecInternal;
import org.gradle.api.internal.file.copy.DefaultCopySpec;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.bundling.Jar;
import java.util.Set;

/**
 * Isolated fallback for a {@code javadocJar} that {@code withJavadocJar()} already created.
 * Gradle has no public setter for that CopySpec source.
 */
final class JavadocJarCopySpec {
  private JavadocJarCopySpec() {}

  static boolean sourcesInclude(Jar jar, String taskName) {
    try {
      return sourcesInclude(jar.getRootSpec(), taskName);
    } catch (RuntimeException failure) {
      throw internalShapeChanged(failure);
    }
  }

  static boolean retargetJavadoc(Jar jar, Object scaladoc) {
    try {
      return retargetJavadoc(jar.getRootSpec(), scaladoc);
    } catch (RuntimeException failure) {
      throw internalShapeChanged(failure);
    }
  }

  private static GradleException internalShapeChanged(RuntimeException failure) {
    return new GradleException(
      "Could not switch javadocJar from javadoc to scaladoc",
      failure
    );
  }

  private static ConfigurableFileCollection sourcePaths(DefaultCopySpec spec) {
    return (ConfigurableFileCollection) spec.getSourceRootsForThisSpec();
  }

  private static boolean sourcesInclude(CopySpecInternal spec, String taskName) {
    if (spec instanceof DefaultCopySpec copy && namesTask(sourcePaths(copy).getFrom(), taskName)) {
      return true;
    }
    for (CopySpecInternal child : spec.getChildren()) {
      if (sourcesInclude(child, taskName)) {
        return true;
      }
    }
    return false;
  }

  private static boolean retargetJavadoc(CopySpecInternal spec, Object scaladoc) {
    if (spec instanceof DefaultCopySpec copy) {
      ConfigurableFileCollection sources = sourcePaths(copy);
      if (namesTask(sources.getFrom(), "javadoc")) {
        sources.setFrom(scaladoc);
        return true;
      }
    }
    for (CopySpecInternal child : spec.getChildren()) {
      if (retargetJavadoc(child, scaladoc)) {
        return true;
      }
    }
    return false;
  }

  private static boolean namesTask(Set<Object> paths, String taskName) {
    for (Object path : paths) {
      if (taskName.equals(taskNameOf(path))) {
        return true;
      }
    }
    return false;
  }

  private static String taskNameOf(Object path) {
    if (path instanceof Task task) {
      return task.getName();
    }
    if (path instanceof TaskProvider<?> provider) {
      return provider.getName();
    }
    return null;
  }
}
