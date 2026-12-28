package org.podval.conventions;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CompositesManifestTest {
  private static final String PG = "dubinsky/podval-gradle";
  private static final String XML = "dubinsky/xml";
  private static final String SP = "dubinsky/site-publisher";
  private static final String OP = "opentorah/opentorah";

  @Test
  void duplicateRepoIsAParseError() {
    String text = """
      repo: %s
      self: Podval/podval-gradle
      includes:
        - repo: %s
          path: Podval/xml
          property: xmlDir
        - repo: %s
          path: Podval/other
          property: podvalGradleDir
      """.formatted(PG, XML, XML);
    assertParseError(text, "duplicate repo: " + XML);
  }

  @Test
  void includePropertyIsAccepted() {
    CompositesManifest.Manifest manifest = CompositesManifest.parse("""
      repo: opentorah/opentorah
      self: OpenTorah/opentorah.org
      includes:
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
      """);
    assertEquals(PG, manifest.includes().get(0).repo().fullName());
    assertEquals("Podval/podval-gradle", manifest.includes().get(0).path().format());
    assertEquals("podvalGradleDir", manifest.includes().get(0).property());
  }

  @Test
  void invalidPropertyIsAParseError() {
    String longName = "A".repeat(62) + "Dir";
    assertTrue(longName.length() > 64);
    for (String value : List.of(
      "../podval-gradle",
      "podval-gradle",
      "xml.Dir",
      "Dir",
      "1podvalGradleDir",
      longName
    )) {
      String text = """
        repo: %s
        self: OpenTorah/opentorah.org
        includes:
          - repo: %s
            path: Podval/podval-gradle
            property: %s
        """.formatted(OP, PG, value);
      assertParseError(text, "invalid property: " + value);
    }
  }

  @Test
  void duplicatePropertyIsAParseError() {
    assertParseError(
      """
      repo: opentorah/opentorah
      self: OpenTorah/opentorah.org
      includes:
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
        - repo: dubinsky/xml
          path: Podval/xml
          property: podvalGradleDir
      """,
      "duplicate property: podvalGradleDir"
    );
  }

  @Test
  void topLevelPropertyIsRejected() {
    assertParseError(
      """
      repo: dubinsky/podval-gradle
      self: Podval/podval-gradle
      property: podvalGradleDir
      includes: []
      """,
      "unknown key: property"
    );
  }

  @Test
  void ownerAndGroupAreNotAnAllowList() {
    CompositesManifest.Manifest manifest = CompositesManifest.parse(
      "repo: evil/xml\nself: Widgets/xml\nincludes: []\n"
    );
    assertEquals("evil/xml", manifest.repo().fullName());
    assertEquals("Widgets/xml", manifest.selfPath().format());
  }

  @Test
  void repoWithThreeSegmentsIsAParseError() {
    CompositesManifest.ParseException failure = assertThrows(
      CompositesManifest.ParseException.class,
      () -> CompositesManifest.parse("repo: evil/xml/extra\nself: Podval/xml\nincludes: []\n")
    );
    assertTrue(failure.getMessage().contains("evil/xml/extra"), failure.getMessage());
  }

  @Test
  void segmentCharsetIncludesDigitsDotUnderscoreAndHyphen() {
    CompositesManifest.Manifest manifest = CompositesManifest.parse(
      "repo: a1._-b/c2._-d\nself: e3._-f/g4._-h\nincludes: []\n"
    );
    assertEquals("a1._-b/c2._-d", manifest.repo().fullName());
    assertEquals("e3._-f/g4._-h", manifest.selfPath().format());
  }

  @Test
  void emptySegmentIsAParseError() {
    assertParseError(
      "repo: evil/\nself: Podval/xml\nincludes: []\n",
      "invalid repo: evil/"
    );
  }

  @Test
  void characterOutsideSegmentCharsetIsAParseError() {
    assertParseError(
      "repo: evil/xml!\nself: Podval/xml\nincludes: []\n",
      "invalid repo: evil/xml!"
    );
  }

  @Test
  void parentPathIsAParseError() {
    CompositesManifest.ParseException failure = assertThrows(
      CompositesManifest.ParseException.class,
      () -> CompositesManifest.parse("repo: dubinsky/xml\nself: ../xml\nincludes: []\n")
    );
    assertTrue(failure.getMessage().contains("../xml"), failure.getMessage());
  }

  @Test
  void emptyIncludesParses() {
    CompositesManifest.Manifest manifest = CompositesManifest.parse(
      "repo: dubinsky/podval-gradle\nself: Podval/podval-gradle\nincludes: []\n"
    );
    assertEquals(List.of(), manifest.includes());
  }

  @Test
  void otherFlowCollectionsFailAtParse() {
    for (String value : List.of("[dubinsky/xml]", "[a, b]", "{}", "{ }", "{a: 1}")) {
      assertParseError(
        "repo: dubinsky/podval-gradle\nself: Podval/podval-gradle\nincludes: " + value + "\n",
        "flow collection is not allowed: " + value
      );
    }
  }

  @Test
  void anchorsMultilineAndUnknownKeysFailAtParse() {
    assertParseError(
      "repo: &id dubinsky/xml\nself: Podval/xml\nincludes: []\n",
      "line 1: plain scalars only"
    );
    assertParseError(
      "repo: dubinsky/xml\nself: |\n  Podval/xml\nincludes: []\n",
      "line 2: plain scalars only"
    );
    assertParseError(
      "repo: dubinsky/xml\nself: Podval/xml\nnote: extra\nincludes: []\n",
      "unknown key: note"
    );
    assertParseError(
      """
      repo: dubinsky/xml
      self: Podval/xml
      includes:
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          note: extra
      """,
      "unknown key: note"
    );
  }

  @Test
  void designExampleParses() {
    CompositesManifest.Manifest manifest = CompositesManifest.parse(
      """
      repo: opentorah/opentorah
      self: OpenTorah/opentorah.org
      includes:
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
          property: podvalGradleDir
        - repo: dubinsky/site-publisher
          path: Podval/site-publisher
          property: sitePublisherDir
        - repo: dubinsky/xml
          path: Podval/xml
          property: xmlDir
      """
    );
    assertEquals(
      List.of(PG, SP, XML),
      manifest.includes().stream().map(include -> include.repo().fullName()).toList()
    );
    assertEquals(
      List.of("podvalGradleDir", "sitePublisherDir", "xmlDir"),
      manifest.includes().stream().map(CompositesManifest.Include::property).toList()
    );
  }

  @Test
  void missingPropertyIsAParseError() {
    assertParseError(
      """
      repo: opentorah/opentorah
      self: OpenTorah/opentorah.org
      includes:
        - repo: dubinsky/podval-gradle
          path: Podval/podval-gradle
      """,
      "include is missing property"
    );
  }

  @Test
  void bomIsNotAllowed() {
    assertParseError(
      "\uFEFFrepo: dubinsky/podval-gradle\nself: Podval/podval-gradle\nincludes: []\n",
      "BOM is not allowed"
    );
  }

  @Test
  void duplicateKeyIsRejected() {
    assertParseError(
      """
      repo: dubinsky/podval-gradle
      repo: dubinsky/xml
      self: Podval/podval-gradle
      includes: []
      """,
      "duplicate key: repo"
    );
  }

  @Test
  void missingKeysAreRejected() {
    assertParseError("self: Podval/xml\nincludes: []\n", "missing key: repo");
    assertParseError("repo: dubinsky/xml\nincludes: []\n", "missing key: self");
    assertParseError("repo: dubinsky/xml\nself: Podval/xml\n", "missing key: includes");
  }

  @Test
  void includeRepoCannotEqualManifestRepo() {
    assertParseError(
      """
      repo: dubinsky/xml
      self: Podval/site-publisher
      includes:
        - repo: dubinsky/xml
          path: Podval/xml
          property: xmlDir
      """,
      "includes repo equals repo: dubinsky/xml"
    );
  }

  @Test
  void includePathCannotEqualSelf() {
    assertParseError(
      """
      repo: dubinsky/site-publisher
      self: Podval/site-publisher
      includes:
        - repo: dubinsky/xml
          path: Podval/site-publisher
          property: xmlDir
      """,
      "includes path equals self: Podval/site-publisher"
    );
  }

  @Test
  void relativePathMatchesTheLayoutScript() {
    assertEquals("../xml", path("Podval/site-publisher").relativeTo(path("Podval/xml")));
    assertEquals(
      "../site-publisher",
      path("Podval/www.podval.org").relativeTo(path("Podval/site-publisher"))
    );
    assertEquals("../pulumi", path("Podval/infra").relativeTo(path("Podval/pulumi")));
    assertEquals(
      "../scalajs-gradle",
      path("Podval/cross-compile-example").relativeTo(path("Podval/scalajs-gradle"))
    );
    assertEquals(
      "../../Podval/xml",
      path("OpenTorah/opentorah.org").relativeTo(path("Podval/xml"))
    );
    assertEquals(
      "../../Podval/site-publisher",
      path("OpenTorah/opentorah.org").relativeTo(path("Podval/site-publisher"))
    );
    assertEquals(
      "../../Podval/pulumi",
      path("OpenTorah/infra").relativeTo(path("Podval/pulumi"))
    );
    assertEquals(
      "../../Podval/pulumi",
      path("CognoMath/infra").relativeTo(path("Podval/pulumi"))
    );
    assertEquals(
      "../../Podval/site-publisher",
      path("CognoMath/mathworlds-site").relativeTo(path("Podval/site-publisher"))
    );
  }

  private static CompositesManifest.ManifestPath path(String raw) {
    String[] parts = raw.split("/", 2);
    return new CompositesManifest.ManifestPath(parts[0], parts[1]);
  }

  @Test
  void configuredFileSplitsAbsoluteAndRelative() {
    File settingsDir = new File("/tmp/settings");
    assertEquals(new File("/tmp/checkout"), CompositesManifest.configuredFile(settingsDir, "/tmp/checkout"));
    assertEquals(new File("/tmp/settings/../xml"), CompositesManifest.configuredFile(settingsDir, "../xml"));
  }

  @Test
  void sharedCorpusMatchesExpectedResults() throws IOException {
    Path dir = corpusDir();
    List<Path> manifests;
    // Fixture order is the sorted file name, not directory listing order.
    try (Stream<Path> stream = Files.list(dir)) {
      manifests = stream
        .filter(path -> path.getFileName().toString().endsWith(".yml"))
        .sorted()
        .toList();
    }
    assertFalse(manifests.isEmpty(), dir.toString());
    for (Path manifest : manifests) {
      String name = manifest.getFileName().toString();
      Path expect = dir.resolve(name.substring(0, name.length() - 4) + ".expect");
      assertTrue(Files.isRegularFile(expect), expect.toString());
      String text = Files.readString(manifest, StandardCharsets.UTF_8);
      List<String> lines = Files.readAllLines(expect, StandardCharsets.UTF_8);
      assertFalse(lines.isEmpty(), expect.toString());
      if (lines.get(0).equals("ok")) {
        CompositesManifest.Manifest parsed = CompositesManifest.parse(text);
        assertEquals(expectedRepo(lines), parsed.repo().fullName(), name);
        assertEquals(expectedSelf(lines), parsed.selfPath().format(), name);
        assertEquals(expectedIncludes(lines), parsed.includes(), name);
      } else {
        assertEquals("err", lines.get(0), expect.toString());
        assertEquals(2, lines.size(), expect.toString());
        assertParseError(text, lines.get(1));
      }
    }
  }

  private static Path corpusDir() {
    Path dir = Path.of("src/test/resources/composites-manifest");
    assertTrue(Files.isDirectory(dir), dir.toAbsolutePath().toString());
    return dir;
  }

  private static String expectedRepo(List<String> lines) {
    return field(lines, "repo: ");
  }

  private static String expectedSelf(List<String> lines) {
    return field(lines, "self: ");
  }

  private static String field(List<String> lines, String prefix) {
    for (String line : lines) {
      if (line.startsWith(prefix)) {
        return line.substring(prefix.length());
      }
    }
    throw new AssertionError("missing " + prefix);
  }

  private static List<CompositesManifest.Include> expectedIncludes(List<String> lines) {
    List<CompositesManifest.Include> includes = new ArrayList<>();
    for (String line : lines) {
      if (!line.startsWith("include: ")) {
        continue;
      }
      String[] parts = line.substring("include: ".length()).split("\t", -1);
      assertEquals(3, parts.length, line);
      includes.add(new CompositesManifest.Include(
        GitHubRepository.parse(parts[0]),
        path(parts[1]),
        parts[2]
      ));
    }
    return includes;
  }

  private static void assertParseError(String text, String message) {
    CompositesManifest.ParseException failure = assertThrows(
      CompositesManifest.ParseException.class,
      () -> CompositesManifest.parse(text)
    );
    assertEquals(message, failure.getMessage());
  }
}
