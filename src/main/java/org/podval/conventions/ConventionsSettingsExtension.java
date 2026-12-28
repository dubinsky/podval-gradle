package org.podval.conventions;

import org.gradle.api.specs.Spec;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** {@code podvalSettings { }} block on {@code org.podval.conventions.settings}. */
public class ConventionsSettingsExtension {
  public static final String NAME = "podvalSettings";
  public static final String BESOM_GROUP = "org.virtuslab";

  @FunctionalInterface
  private interface VersionAcceptor {
    boolean accepts(String group, String module, String version);
  }

  private final List<VersionAcceptor> acceptors = new ArrayList<>();

  public void acceptVersionIf(Spec<String> spec) {
    Objects.requireNonNull(spec, "spec must not be null");
    acceptors.add((group, module, version) -> spec.isSatisfiedBy(version));
  }

  public void acceptVersionIf(String group, Spec<String> spec) {
    Objects.requireNonNull(group, "group must not be null");
    Objects.requireNonNull(spec, "spec must not be null");
    acceptors.add((candidateGroup, module, version) ->
      group.equals(candidateGroup) && spec.isSatisfiedBy(version)
    );
  }

  public void acceptVersionIf(String group, String modulePrefix, Spec<String> spec) {
    Objects.requireNonNull(group, "group must not be null");
    Objects.requireNonNull(modulePrefix, "modulePrefix must not be null");
    Objects.requireNonNull(spec, "spec must not be null");
    acceptors.add((candidateGroup, module, version) ->
      group.equals(candidateGroup)
        && module != null
        && module.startsWith(modulePrefix)
        && spec.isSatisfiedBy(version)
    );
  }

  public void acceptBesomCoreVersions() {
    acceptVersionIf(BESOM_GROUP, VersionFilters::isBesomCore);
  }

  boolean accepted(String group, String module, String version) {
    for (VersionAcceptor acceptor : acceptors) {
      if (acceptor.accepts(group, module, version)) {
        return true;
      }
    }
    return false;
  }
}
