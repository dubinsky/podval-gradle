package org.podval.conventions;

import org.gradle.api.GradleException;
import java.util.regex.Pattern;

/** Parsed {@code owner/name} GitHub repository. */
record GitHubRepository(String owner, String name) {
  private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

  static GitHubRepository parse(String value) {
    GitHubRepository parsed = parseOrNull(value);
    if (parsed == null) {
      throw invalid(value);
    }
    return parsed;
  }

  static GitHubRepository parseOrNull(String value) {
    String[] parts = splitTwoSegments(value);
    return parts == null ? null : new GitHubRepository(parts[0], parts[1]);
  }

  static String[] splitTwoSegments(String value) {
    int slash = value.indexOf('/');
    if (slash <= 0 || slash != value.lastIndexOf('/') || slash == value.length() - 1) {
      return null;
    }
    String first = value.substring(0, slash);
    String second = value.substring(slash + 1);
    if (!isSegment(first) || !isSegment(second)) {
      return null;
    }
    return new String[] { first, second };
  }

  static boolean isSegment(String segment) {
    return !segment.isEmpty()
      && !segment.equals(".")
      && !segment.equals("..")
      && SEGMENT.matcher(segment).matches();
  }

  String fullName() {
    return owner + "/" + name;
  }

  String httpsUrl() {
    return "https://github.com/" + owner + "/" + name;
  }

  private static GradleException invalid(String value) {
    return new GradleException(
      "podvalPublish.gitHubRepository must be owner/name (e.g. 'dubinsky/xml'): " + value
    );
  }
}
