package org.podval.conventions;

import org.gradle.api.GradleException;

/** Parsed {@code owner/name} GitHub repository. */
record GitHubRepository(String owner, String name) {
  static GitHubRepository parse(String value) {
    GitHubRepository parsed = parseOrNull(value);
    if (parsed == null) {
      throw invalid(value);
    }
    return parsed;
  }

  static GitHubRepository parseOrNull(String value) {
    String[] parts = Segments.splitTwo(value);
    return parts == null ? null : new GitHubRepository(parts[0], parts[1]);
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
