package org.podval.conventions;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.gradle.api.GradleException;
import org.gradle.api.file.Directory;
import org.gradle.api.file.RegularFile;
import org.gradle.api.provider.ProviderFactory;

/**
 * Line parser for {@code .podval/composites.yml}.
 * The grammar is {@code composites.py} {@code parse_manifest} and {@code _validate_manifest}.
 * {@code src/test/resources/composites-manifest} keeps this parser and the Python parser in lockstep.
 * {@code _SHA} is not part of that grammar. Checkout SHA checks stay in the Action.
 */
final class CompositesManifest {
  record ManifestPath(String group, String name) {
    String format() {
      return group + "/" + name;
    }

    String relativeTo(ManifestPath target) {
      if (group.equals(target.group)) {
        return "../" + target.name;
      }
      return "../../" + target.format();
    }
  }

  record Include(GitHubRepository repo, ManifestPath path, String property) {}

  record Manifest(GitHubRepository repo, ManifestPath selfPath, List<Include> includes) {}

  static final class ParseException extends RuntimeException {
    ParseException(String message) {
      super(message);
    }
  }

  private static final Set<String> TOP_KEYS = Set.of("repo", "self", "includes");
  private static final Set<String> INCLUDE_KEYS = Set.of("repo", "path", "property");
  private static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_-]*");
  private static final Pattern PROPERTY = Pattern.compile("[A-Za-z][A-Za-z0-9]*Dir");
  private static final String PLAIN_SCALAR_PREFIX = "|>!&*'\"@%`";
  static final String RELATIVE_PATH = ".podval/composites.yml";

  private final Map<String, String> scalars = new LinkedHashMap<>();
  private final List<Map<String, String>> includes = new ArrayList<>();
  private Map<String, String> current;
  private boolean sawIncludes;
  private boolean blockIncludes;
  private boolean includesClosed;

  private CompositesManifest() {}

  static Manifest parse(String text) {
    return new CompositesManifest().parseText(text);
  }

  static Manifest load(Directory settingsDirectory, ProviderFactory providers) {
    RegularFile manifestFile = settingsDirectory.file(RELATIVE_PATH);
    byte[] bytes = providers.fileContents(manifestFile).getAsBytes().getOrNull();
    if (bytes == null) {
      return null;
    }
    String manifestPath = manifestFile.getAsFile().getAbsolutePath();
    try {
      return parse(decodeUtf8(bytes, manifestPath));
    } catch (ParseException failure) {
      throw new GradleException(manifestPath + ": " + failure.getMessage());
    }
  }

  static String decodeUtf8(byte[] bytes, String manifestPath) {
    try {
      CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT)
        .onUnmappableCharacter(CodingErrorAction.REPORT);
      return decoder.decode(ByteBuffer.wrap(bytes)).toString();
    } catch (CharacterCodingException failure) {
      throw new GradleException(manifestPath + ": " + failure.getMessage());
    }
  }

  static boolean isGradleCheckout(File dir) {
    return dir.isDirectory() && new File(dir, "settings.gradle").isFile();
  }

  static File configuredFile(File settingsDir, String configured) {
    File file = new File(configured);
    if (file.isAbsolute()) {
      return file;
    }
    return new File(settingsDir, configured);
  }

  private Manifest parseText(String text) {
    if (text.startsWith("\uFEFF")) {
      throw new ParseException("BOM is not allowed");
    }
    List<String> lines = splitLines(text);
    int lineno = 1;
    for (String raw : lines) {
      parseLine(raw, lineno);
      lineno++;
    }
    finishItem();
    if (!scalars.containsKey("repo")) {
      throw new ParseException("missing key: repo");
    }
    if (!scalars.containsKey("self")) {
      throw new ParseException("missing key: self");
    }
    if (!sawIncludes) {
      throw new ParseException("missing key: includes");
    }
    if (blockIncludes && includes.isEmpty()) {
      throw new ParseException("includes: [] is the only empty list");
    }
    return validate(scalars.get("repo"), scalars.get("self"), includes);
  }

  private void parseLine(String raw, int lineno) {
    if (raw.indexOf('\t') >= 0) {
      throw new ParseException("line " + lineno + ": tabs are not allowed");
    }
    if (raw.isBlank() || raw.stripLeading().startsWith("#")) {
      return;
    }
    String stripped = raw.stripLeading();
    int indent = raw.length() - stripped.length();
    String content = raw.substring(indent);
    if (content.equals("---")
      || content.equals("...")
      || content.startsWith("--- ")
      || content.startsWith("...")) {
      throw new ParseException("line " + lineno + ": multiple documents are not supported");
    }
    if (indent != 0 && indent != 2 && indent != 4) {
      throw new ParseException("line " + lineno + ": expected two-space indent");
    }
    if (indent == 0) {
      parseTop(content, lineno);
    } else if (indent == 2) {
      parseItem(content, lineno);
    } else {
      parseItemKey(content, lineno);
    }
  }

  private void parseTop(String content, int lineno) {
    finishItem();
    KeyValue keyValue = splitKey(content, lineno);
    if (scalars.containsKey(keyValue.key()) || (keyValue.key().equals("includes") && sawIncludes)) {
      throw new ParseException("duplicate key: " + keyValue.key());
    }
    if (keyValue.key().equals("includes")) {
      sawIncludes = true;
      if (keyValue.value() == null) {
        blockIncludes = true;
        includesClosed = false;
      } else if (keyValue.value().equals("[]")) {
        blockIncludes = false;
        includesClosed = true;
      } else {
        throw new ParseException("flow collection is not allowed: " + keyValue.value());
      }
    } else {
      if (keyValue.value() == null) {
        throw new ParseException("line " + lineno + ": missing value");
      }
      rejectScalar(keyValue.value(), lineno);
      if (!TOP_KEYS.contains(keyValue.key())) {
        throw new ParseException("unknown key: " + keyValue.key());
      }
      scalars.put(keyValue.key(), keyValue.value());
    }
  }

  private void parseItem(String content, int lineno) {
    if (!sawIncludes || includesClosed || !blockIncludes) {
      throw new ParseException("line " + lineno + ": unexpected list item");
    }
    if (!content.startsWith("- ")) {
      throw new ParseException("line " + lineno + ": expected a list item");
    }
    finishItem();
    KeyValue keyValue = splitKey(content.substring(2), lineno);
    if (keyValue.value() == null) {
      throw new ParseException("line " + lineno + ": missing value");
    }
    rejectScalar(keyValue.value(), lineno);
    current = new LinkedHashMap<>();
    current.put(keyValue.key(), keyValue.value());
  }

  private void parseItemKey(String content, int lineno) {
    if (current == null) {
      throw new ParseException("line " + lineno + ": unexpected indent");
    }
    KeyValue keyValue = splitKey(content, lineno);
    if (current.containsKey(keyValue.key())) {
      throw new ParseException("duplicate key: " + keyValue.key());
    }
    if (keyValue.value() == null) {
      throw new ParseException("line " + lineno + ": missing value");
    }
    rejectScalar(keyValue.value(), lineno);
    current.put(keyValue.key(), keyValue.value());
  }

  private void finishItem() {
    if (current == null) {
      return;
    }
    for (String key : current.keySet()) {
      if (!INCLUDE_KEYS.contains(key)) {
        throw new ParseException("unknown key: " + key);
      }
    }
    if (!current.containsKey("repo") || !current.containsKey("path")) {
      throw new ParseException("include is missing repo or path");
    }
    if (!current.containsKey("property")) {
      throw new ParseException("include is missing property");
    }
    includes.add(current);
    current = null;
  }

  private static Manifest validate(String repoRaw, String selfPathRaw, List<Map<String, String>> items) {
    GitHubRepository repo = parseRepo(repoRaw);
    ManifestPath selfPath = parsePath(selfPathRaw);
    List<GitHubRepository> seenRepos = new ArrayList<>();
    List<ManifestPath> seenPaths = new ArrayList<>();
    List<String> seenProperties = new ArrayList<>();
    List<Include> parsed = new ArrayList<>();
    for (Map<String, String> item : items) {
      GitHubRepository includeRepo = parseRepo(item.get("repo"));
      ManifestPath includePath = parsePath(item.get("path"));
      String includeProperty = item.get("property");
      if (includeProperty.length() > 64 || !PROPERTY.matcher(includeProperty).matches()) {
        throw new ParseException("invalid property: " + includeProperty);
      }
      if (includeRepo.equals(repo)) {
        throw new ParseException("includes repo equals repo: " + includeRepo.fullName());
      }
      if (includePath.equals(selfPath)) {
        throw new ParseException("includes path equals self: " + includePath.format());
      }
      if (seenRepos.contains(includeRepo)) {
        throw new ParseException("duplicate repo: " + includeRepo.fullName());
      }
      if (seenPaths.contains(includePath)) {
        throw new ParseException("duplicate path: " + includePath.format());
      }
      if (seenProperties.contains(includeProperty)) {
        throw new ParseException("duplicate property: " + includeProperty);
      }
      seenRepos.add(includeRepo);
      seenPaths.add(includePath);
      seenProperties.add(includeProperty);
      parsed.add(new Include(includeRepo, includePath, includeProperty));
    }
    return new Manifest(repo, selfPath, List.copyOf(parsed));
  }

  private static GitHubRepository parseRepo(String repo) {
    GitHubRepository parsed = GitHubRepository.parseOrNull(repo);
    if (parsed == null) {
      throw new ParseException("invalid repo: " + repo);
    }
    return parsed;
  }

  private static ManifestPath parsePath(String path) {
    String[] parts = GitHubRepository.splitTwoSegments(path);
    if (parts == null) {
      throw new ParseException("invalid path: " + path);
    }
    return new ManifestPath(parts[0], parts[1]);
  }

  private static KeyValue splitKey(String content, int lineno) {
    int colon = content.indexOf(':');
    if (colon < 0) {
      throw new ParseException("line " + lineno + ": expected key");
    }
    String key = content.substring(0, colon);
    if (!KEY.matcher(key).matches()) {
      throw new ParseException("line " + lineno + ": invalid key");
    }
    String rest = content.substring(colon + 1);
    if (rest.isEmpty()) {
      return new KeyValue(key, null);
    }
    if (!rest.startsWith(" ")) {
      throw new ParseException("line " + lineno + ": expected a space after the colon");
    }
    String value = stripComment(rest.strip());
    if (value.isEmpty()) {
      return new KeyValue(key, null);
    }
    return new KeyValue(key, value);
  }

  private static String stripComment(String value) {
    int comment = value.indexOf(" #");
    if (comment >= 0) {
      return value.substring(0, comment).stripTrailing();
    }
    return value;
  }

  private static void rejectScalar(String value, int lineno) {
    if (PLAIN_SCALAR_PREFIX.indexOf(value.charAt(0)) >= 0) {
      throw new ParseException("line " + lineno + ": plain scalars only");
    }
    if (value.indexOf('&') >= 0 || value.indexOf('*') >= 0) {
      throw new ParseException("line " + lineno + ": anchors are not supported");
    }
    if (value.indexOf('{') >= 0
      || value.indexOf('}') >= 0
      || value.indexOf('[') >= 0
      || value.indexOf(']') >= 0) {
      throw new ParseException("line " + lineno + ": flow collection is not allowed");
    }
  }

  private static List<String> splitLines(String text) {
    if (text.isEmpty()) {
      return List.of();
    }
    String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
    boolean trailingBreak = normalized.endsWith("\n");
    String[] parts = normalized.split("\n", -1);
    int end = trailingBreak ? parts.length - 1 : parts.length;
    return List.of(parts).subList(0, end);
  }

  private record KeyValue(String key, String value) {}
}
