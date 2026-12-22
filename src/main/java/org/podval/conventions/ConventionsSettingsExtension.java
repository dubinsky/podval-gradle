package org.podval.conventions;

import org.gradle.api.specs.Spec;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** {@code podvalSettings { }} block on {@code org.podval.conventions.settings}. */
public class ConventionsSettingsExtension {
  public static final String NAME = "podvalSettings";
  // Besom stable line: 9.0.0-core.0.5, 6.20.0-core.0.5. Not 1.0.0-legacy, not 0.017.
  static final Pattern BESOM_CORE_VERSION =
    Pattern.compile("[0-9]+(\\.[0-9]+)*-core\\.[0-9]+(\\.[0-9]+)*");

  private final List<Spec<String>> acceptors = new ArrayList<>();

  public void acceptVersionIf(Spec<String> spec) {
    acceptors.add(spec);
  }

  public void acceptBesomCoreVersions() {
    acceptVersionIf(version -> version != null && BESOM_CORE_VERSION.matcher(version).matches());
  }

  boolean accepted(String version) {
    for (Spec<String> spec : acceptors) {
      if (spec.isSatisfiedBy(version)) {
        return true;
      }
    }
    return false;
  }
}
