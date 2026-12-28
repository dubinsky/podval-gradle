package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** {@code podval { }} block on {@code org.podval.conventions}. */
public abstract class ConventionsExtension {
  public static final String NAME = "podval";

  public static final String NATIVE_ACCESS = "--enable-native-access=ALL-UNNAMED";
  public static final String UNSAFE_ACCESS = "--sun-misc-unsafe-memory-access=allow";

  /** JVM args that {@link #allowJdkRestrictedAccess()} adds. The returned list is a copy. */
  public static List<String> restrictedAccessJvmArgs() {
    return List.of(NATIVE_ACCESS, UNSAFE_ACCESS);
  }

  private final List<String> scalaCompilerParameters = new ScalaCompilerParameters(List.of(
    "-new-syntax",
    "-feature",
    "-language:strictEquality",
    "-source:future"
  ));

  private boolean jdkRestrictedAccess;
  private Runnable onAllowJdkRestrictedAccess;

  public abstract Property<JavaLanguageVersion> getJvmLanguageVersion();

  public void jvmLanguageVersion(int version) {
    getJvmLanguageVersion().set(JavaLanguageVersion.of(version));
  }

  public abstract Property<Integer> getJavaOutputVersion();

  public abstract Property<Boolean> getCompileJavaEnabled();

  public abstract Property<Boolean> getFormatScala();

  public List<String> getScalaCompilerParameters() {
    return scalaCompilerParameters;
  }

  public void setScalaCompilerParameters(List<String> parameters) {
    if (parameters == null) {
      throw new GradleException("podval.scalaCompilerParameters must not be null");
    }
    List<String> copy = new ArrayList<>(parameters);
    for (String flag : copy) {
      validateScalaCompilerParameter(flag);
    }
    scalaCompilerParameters.clear();
    scalaCompilerParameters.addAll(copy);
  }

  public void addScalaCompilerParameters(String... parameters) {
    if (parameters == null) {
      throw new GradleException("podval.scalaCompilerParameters must not be null");
    }
    List<String> copy = Arrays.asList(parameters);
    for (String flag : copy) {
      validateScalaCompilerParameter(flag);
    }
    scalaCompilerParameters.addAll(copy);
  }

  public void removeScalaCompilerParameters(String... parameters) {
    if (parameters == null) {
      return;
    }
    scalaCompilerParameters.removeAll(Arrays.asList(parameters));
  }

  private static final List<String> JAVA_OUTPUT_FLAGS = List.of(
    "-release",
    "--release",
    "-java-output-version"
  );

  static boolean isExactJavaOutputFlag(String flag) {
    return flag != null && JAVA_OUTPUT_FLAGS.contains(flag);
  }

  static boolean isJavaOutputFlag(String flag) {
    if (flag == null) {
      return false;
    }
    for (String prefix : JAVA_OUTPUT_FLAGS) {
      if (flag.equals(prefix) || flag.startsWith(prefix + ":") || flag.startsWith(prefix + "=")) {
        return true;
      }
    }
    return false;
  }

  static void validateScalaCompilerParameter(String flag) {
    if (flag == null) {
      throw new GradleException("podval.scalaCompilerParameters must not contain null");
    }
    if (isJavaOutputFlag(flag)) {
      throw new GradleException(
        "podval.scalaCompilerParameters contains '" + flag + "'; set podval.javaOutputVersion instead"
      );
    }
  }

  /**
   * Live list so build scripts can {@code add} and {@code remove}.
   * Extends {@link AbstractList} so every mutation path ({@code add}, {@code addAll}, {@code set},
   * {@code replaceAll}, {@code listIterator}, {@code subList}) passes through {@link #add(int, String)}
   * or {@link #set(int, String)} and rejects null and Java-output flags immediately.
   */
  static final class ScalaCompilerParameters extends AbstractList<String> {
    private final List<String> delegate = new ArrayList<>();

    ScalaCompilerParameters(List<String> initial) {
      for (String flag : initial) {
        validateScalaCompilerParameter(flag);
        delegate.add(flag);
      }
    }

    @Override
    public String get(int index) {
      return delegate.get(index);
    }

    @Override
    public int size() {
      return delegate.size();
    }

    @Override
    public void add(int index, String flag) {
      validateScalaCompilerParameter(flag);
      delegate.add(index, flag);
      modCount++;
    }

    @Override
    public String set(int index, String flag) {
      validateScalaCompilerParameter(flag);
      return delegate.set(index, flag);
    }

    @Override
    public String remove(int index) {
      modCount++;
      return delegate.remove(index);
    }
  }

  boolean isJdkRestrictedAccess() {
    return jdkRestrictedAccess;
  }

  void onAllowJdkRestrictedAccess(Runnable action) {
    this.onAllowJdkRestrictedAccess = action;
    if (jdkRestrictedAccess) {
      action.run();
    }
  }

  public void allowJdkRestrictedAccess() {
    if (jdkRestrictedAccess) {
      return;
    }
    jdkRestrictedAccess = true;
    if (onAllowJdkRestrictedAccess != null) {
      onAllowJdkRestrictedAccess.run();
    }
  }
}
