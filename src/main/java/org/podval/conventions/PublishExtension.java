package org.podval.conventions;

import org.gradle.api.provider.Property;

/** Consumer-facing {@code podvalPublish { }} block. POM fields that differ per repo. */
public abstract class PublishExtension {
  public static final String NAME = "podvalPublish";

  /** GitHub {@code owner/repo}, e.g. {@code dubinsky/xml}. Gradle property {@code gitHubRepository}, else required. */
  public abstract Property<String> getGitHubRepository();

  /** POM {@code <name>}. Default: {@code base.archivesName}, which itself defaults to {@code project.name}. */
  public abstract Property<String> getName();

  /** POM {@code <inceptionYear>}. Optional. */
  public abstract Property<String> getInceptionYear();

  /** POM organization name. Required. */
  public abstract Property<String> getOrgName();

  /** POM organization URL. Required. */
  public abstract Property<String> getOrgUrl();

  /** POM developer id. Required. */
  public abstract Property<String> getDeveloperId();

  /** POM developer name. Required. */
  public abstract Property<String> getDeveloperName();

  /** POM developer email. Required. */
  public abstract Property<String> getDeveloperEmail();

  /** POM developer URL. Required. */
  public abstract Property<String> getDeveloperUrl();

  /** POM developer timezone. Optional; omitted from the POM when unset. */
  public abstract Property<String> getDeveloperTimezone();
}
