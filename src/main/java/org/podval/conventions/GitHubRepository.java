package org.podval.conventions;

import org.gradle.api.GradleException;
import java.util.regex.Pattern;

/** Parsed {@code owner/name} GitHub repository. */
record GitHubRepository(String owner, String name) {
  private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

  static GitHubRepository parse(String value) {
    int slash = value.indexOf('/');
    if (slash <= 0 || slash != value.lastIndexOf('/') || slash == value.length() - 1) {
      throw invalid(value);
    }
    String owner = value.substring(0, slash);
    String name = value.substring(slash + 1);
    if (!segment(owner) || !segment(name)) {
      throw invalid(value);
    }
    return new GitHubRepository(owner, name);
  }

  String httpsUrl() {
    return "https://github.com/" + owner + "/" + name;
  }

  private static boolean segment(String segment) {
    return !segment.equals(".")
      && !segment.equals("..")
      && SEGMENT.matcher(segment).matches();
  }

  private static GradleException invalid(String value) {
    return new GradleException(
      "podvalPublish.gitHubRepository must be owner/name (e.g. 'dubinsky/xml'): " + value
    );
  }
}
