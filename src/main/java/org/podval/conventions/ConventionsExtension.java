package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import java.util.ArrayList;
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
    scalaCompilerParameters.clear();
    scalaCompilerParameters.addAll(parameters);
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
      if (flag.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  static void rejectJavaOutputFlag(String flag) {
    if (isJavaOutputFlag(flag)) {
      throw new GradleException(
        "podval.scalaCompilerParameters contains '" + flag + "'; set podval.javaOutputVersion instead"
      );
    }
  }

  /**
   * Live list so build scripts can {@code add} and {@code remove}.
   * A {@code -release} or {@code -java-output-version} entry fails on mutation.
   */
  static final class ScalaCompilerParameters extends ArrayList<String> {
    ScalaCompilerParameters(List<String> initial) {
      super();
      for (String flag : initial) {
        super.add(flag);
      }
    }

    @Override
    public boolean add(String flag) {
      rejectJavaOutputFlag(flag);
      return super.add(flag);
    }

    @Override
    public void add(int index, String flag) {
      rejectJavaOutputFlag(flag);
      super.add(index, flag);
    }

    @Override
    public boolean addAll(java.util.Collection<? extends String> flags) {
      for (String flag : flags) {
        rejectJavaOutputFlag(flag);
      }
      return super.addAll(flags);
    }

    @Override
    public boolean addAll(int index, java.util.Collection<? extends String> flags) {
      for (String flag : flags) {
        rejectJavaOutputFlag(flag);
      }
      return super.addAll(index, flags);
    }

    @Override
    public String set(int index, String flag) {
      rejectJavaOutputFlag(flag);
      return super.set(index, flag);
    }

    @Override
    public void replaceAll(java.util.function.UnaryOperator<String> operator) {
      List<String> next = new ArrayList<>(size());
      for (String flag : this) {
        String replaced = operator.apply(flag);
        rejectJavaOutputFlag(replaced);
        next.add(replaced);
      }
      super.clear();
      super.addAll(next);
    }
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
