package org.podval.conventions;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ConventionsExtensionTest {
  private static ConventionsExtension newExtension() {
    return new ConventionsExtension() {
      @Override
      public Property<JavaLanguageVersion> getJvmLanguageVersion() {
        throw new UnsupportedOperationException();
      }

      @Override
      public Property<Integer> getJavaOutputVersion() {
        throw new UnsupportedOperationException();
      }

      @Override
      public Property<Boolean> getCompileJavaEnabled() {
        throw new UnsupportedOperationException();
      }

      @Override
      public Property<Boolean> getFormatScala() {
        throw new UnsupportedOperationException();
      }
    };
  }

  @Test
  void isJavaOutputFlagMatchesExactAndSeparatorFormsOnly() {
    assertTrue(ConventionsExtension.isJavaOutputFlag("-release"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("-release:17"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("-release=17"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("--release"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("--release:17"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("--release=17"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("-java-output-version"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("-java-output-version:21"));
    assertTrue(ConventionsExtension.isJavaOutputFlag("-java-output-version=21"));

    assertFalse(ConventionsExtension.isJavaOutputFlag("-release-foo"));
    assertFalse(ConventionsExtension.isJavaOutputFlag("--released"));
    assertFalse(ConventionsExtension.isJavaOutputFlag("-java-output-version-extra"));
    assertFalse(ConventionsExtension.isJavaOutputFlag("-feature"));
    assertFalse(ConventionsExtension.isJavaOutputFlag(null));
  }

  @Test
  void setScalaCompilerParametersIsAtomicOnRejection() {
    ConventionsExtension ext = newExtension();
    List<String> before = List.copyOf(ext.getScalaCompilerParameters());

    assertThrows(GradleException.class, () ->
      ext.setScalaCompilerParameters(List.of("-deprecation", "-release:17"))
    );
    assertEquals(before, ext.getScalaCompilerParameters());

    assertThrows(GradleException.class, () ->
      ext.setScalaCompilerParameters(Arrays.asList("-deprecation", null))
    );
    assertEquals(before, ext.getScalaCompilerParameters());
  }

  @Test
  void addScalaCompilerParametersIsAtomicAndRejectsNullElements() {
    ConventionsExtension ext = newExtension();
    List<String> before = List.copyOf(ext.getScalaCompilerParameters());

    assertThrows(GradleException.class, () ->
      ext.addScalaCompilerParameters("-deprecation", "-release:17")
    );
    assertEquals(before, ext.getScalaCompilerParameters());

    assertThrows(GradleException.class, () ->
      ext.addScalaCompilerParameters("-deprecation", null)
    );
    assertEquals(before, ext.getScalaCompilerParameters());

    assertThrows(GradleException.class, () -> ext.getScalaCompilerParameters().add(null));
    assertThrows(GradleException.class, () -> ext.getScalaCompilerParameters().set(0, null));
    assertEquals(before, ext.getScalaCompilerParameters());
  }

  @Test
  void acceptVersionIfRejectsNullArgumentsEagerly() {
    ConventionsSettingsExtension settings = new ConventionsSettingsExtension();
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf(null));
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf((String) null, v -> true));
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf("org.example", null));
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf(null, "mod-", v -> true));
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf("org.example", null, v -> true));
    assertThrows(NullPointerException.class, () -> settings.acceptVersionIf("org.example", "mod-", null));
  }
}
