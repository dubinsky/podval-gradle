package org.podval.conventions;

import java.util.regex.Pattern;

/** Shared validation for two-segment {@code first/second} identifiers (repos and manifest paths). */
final class Segments {
  private static final Pattern SEGMENT = Pattern.compile("[A-Za-z0-9._-]+");

  private Segments() {}

  static String[] splitTwo(String value) {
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
}
