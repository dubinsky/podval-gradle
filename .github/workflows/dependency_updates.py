"""Edit dependency versions from report.json and plan the one weekly pull request.

The workflow runs Gradle. This module does not.
"""

import argparse
import hashlib
import json
import os
import re
import shlex
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from collections import defaultdict
from dataclasses import dataclass
from pathlib import Path

SUBJECT = "- chore: dependency updates"
BRANCH = "dependency-updates"
ISSUE_TITLE = "Dependency updates available"
ISSUE_CLOSE_COMMENT = (
    "No dependency or current-channel Gradle updates on the latest run. Closing automatically."
)
ISSUE_FOOTER = (
    "_Updated on each run while a dependency update or a current-channel Gradle update remains. "
    "Closed when neither remains. A Gradle release candidate alone does not keep this issue open._"
)
SCALA_SCRIPT_SENTENCE = (
    "cross-compile-example/settings.gradle still lists the previous defaults; "
    "this workflow does not rewrite that map; VersionsWriter does not write that file."
)
BOT_NAME = "github-actions[bot]"
BOT_EMAIL = "41898282+github-actions[bot]@users.noreply.github.com"
VERSIONS_WRITER = Path("src/main/scala/org/podval/tools/backend/VersionsWriter.scala")
GRADLE_FILES = {"build.gradle", "settings.gradle", "configure.gradle"}
WRAPPER_PATHS = {
    "gradle/wrapper/gradle-wrapper.properties",
    "gradle/wrapper/gradle-wrapper.jar",
    "gradlew",
    "gradlew.bat",
}
GENERATED_PATHS = {"gradle.properties", "README.adoc"}
FORBIDDEN_OBJECTS = {"Scala3WithScala2Library", "Scala2_13", "Scala2_12"}
SKIP_DIRS = {"build", ".git"}
PIN_VERSION_RE = re.compile(r"^[0-9]+(\.[0-9]+)+$")
WANTED_PIN = {
    ("org.podval.conventions.settings", "org.podval.conventions.settings.gradle.plugin"),
    ("org.podval.conventions", "org.podval.conventions.gradle.plugin"),
    ("org.podval.conventions.publish", "org.podval.conventions.publish.gradle.plugin"),
    ("org.podval.conventions", "org.podval.conventions"),
}
SETTINGS_PIN = ("org.podval.conventions.settings", "org.podval.conventions.settings.gradle.plugin")
SETTINGS_PLUGIN_ID = "org.podval.conventions.settings"
SETTINGS_METADATA_URL = (
    "https://repo1.maven.org/maven2/org/podval/conventions/settings/"
    "org.podval.conventions.settings.gradle.plugin/maven-metadata.xml"
)
SETTINGS_VERSION_RE = re.compile(
    r"id\s*\(?\s*(['\"])"
    + re.escape(SETTINGS_PLUGIN_ID)
    + r"\1\s*\)?\s+version\s+(['\"])([^'\"]+)\2"
)
XML_README_VARS = {
    "zioBlocksVersion": (
        "dev.zio:zio-blocks-schema-xml_3:",
        "dev.zio:zio-blocks-html_3:",
    ),
    "scalaXmlVersion": ("org.scala-lang.modules:scala-xml_3:",),
    "scalaTagsVersion": ("com.lihaoyi:scalatags_3:",),
    "tagsoupVersion": ("org.ccil.cowan.tagsoup:tagsoup:",),
}
XML_ADAPTER_MARKERS = tuple(
    marker for markers in XML_README_VARS.values() for marker in markers
)
VERSION_TOKEN = r"""(['"])([^'"]+)\1"""
OWNER_PATTERNS = (
    (
        "versionDefault",
        re.compile(r"(?<![\w.])versionDefault\s*=\s*Version\(\s*" + VERSION_TOKEN + r"\s*\)"),
    ),
    (
        "gradleVersion",
        re.compile(
            r"private\s+val\s+gradleVersion\s*:\s*Version\s*=\s*Version\(\s*"
            + VERSION_TOKEN
            + r"\s*\)"
        ),
    ),
    (
        "versionDefaultScala2",
        re.compile(
            r"(?<![\w.])val\s+versionDefaultScala2\s*:\s*Version\s*=\s*Version\(\s*"
            + VERSION_TOKEN
            + r"\s*\)"
        ),
    ),
    (
        "versionDefaultBeforeScala3_9",
        re.compile(
            r"(?<![\w.])val\s+versionDefaultBeforeScala3_9\s*:\s*Version\s*=\s*Version\(\s*"
            + VERSION_TOKEN
            + r"\s*\)"
        ),
    ),
)
ASSIGN_RE = re.compile(
    r"(?:final\s+)?(?:String|def)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(['\"])([^'\"]*)\2"
)
OBJECT_RE = re.compile(r"\b(?:case\s+)?object\s+([A-Za-z_][A-Za-z0-9_]*)")
SCALA_PROPERTY_LINE = re.compile(r"(?m)^\s*scala\.scalaVersion\s*=\s*version_scala\s*$")
SHA_RE = re.compile(r"[0-9a-fA-F]{7,64}")
PROTECTED_DESTINATIONS = {
    "master",
    "main",
    "refs/heads/master",
    "refs/heads/main",
}


@dataclass(frozen=True)
class IdlePlan:
    create_pr: bool
    close_issue: bool
    close_pr: bool
    delete_branch: bool
    push: bool
    error: str | None = None


@dataclass(frozen=True)
class PushPlan:
    skip_push: bool
    push_argv: tuple[str, ...] | None
    pr_action: str | None
    error: str | None = None


@dataclass(frozen=True)
class Assignment:
    name: str
    value: str
    start: int
    end: int


@dataclass(frozen=True)
class LiteralHit:
    path: Path
    start: int
    end: int
    version: str
    obj: str | None
    kind: str


@dataclass
class Pending:
    index: int
    group: str
    name: str
    current: str
    chosen: str
    literals: list
    variables: list
    scala: list
    scala_problem: str | None


@dataclass
class EditResult:
    outcome: str
    outdated_count: int
    pin_version: str
    gradle_update: bool
    gradle_failure: bool
    gradle_reason: str
    gradle_version: str
    gradle_from: str
    gradle_to: str
    needs_write_versions: bool
    scala_script: bool
    repository: str
    applied: list
    not_applied: list
    selections: list

    def as_json(self) -> dict:
        return {
            "outcome": self.outcome,
            "outdated_count": self.outdated_count,
            "pin_version": self.pin_version,
            "gradle_update": self.gradle_update,
            "gradle_failure": self.gradle_failure,
            "gradle_reason": self.gradle_reason,
            "gradle_version": self.gradle_version,
            "gradle_from": self.gradle_from,
            "gradle_to": self.gradle_to,
            "needs_write_versions": self.needs_write_versions,
            "scala_script": self.scala_script,
            "repository": self.repository,
            "applied": self.applied,
            "not_applied": self.not_applied,
            "selections": self.selections,
        }


def chosen(row: dict) -> str | None:
    available = row.get("available") or {}
    release = available.get("release")
    if isinstance(release, str) and release:
        return release
    milestone = available.get("milestone")
    if isinstance(milestone, str) and milestone:
        return milestone
    return None


def dotted_version(version: str) -> tuple[int, ...] | None:
    if PIN_VERSION_RE.fullmatch(version) is None:
        return None
    return tuple(int(part) for part in version.split("."))


def declared_settings_version(root: Path) -> str | None:
    path = root / "settings.gradle"
    if not path.is_file():
        return None
    match = SETTINGS_VERSION_RE.search(mask_comments(path.read_text(encoding="utf-8")))
    if match is None:
        return None
    return match.group(3)


def report_has_settings_pin(report: dict) -> bool:
    for section in ("current", "outdated", "exceeded", "unresolved"):
        for row in (report.get(section) or {}).get("dependencies") or []:
            if (row.get("group"), row.get("name")) == SETTINGS_PIN:
                return True
    return False


def maven_settings_release(url: str = SETTINGS_METADATA_URL) -> str:
    try:
        with urllib.request.urlopen(url, timeout=30) as response:
            payload = response.read()
    except (urllib.error.URLError, TimeoutError, OSError) as exc:
        raise RuntimeError(f"settings plugin metadata rejected: {exc}") from exc
    try:
        root = ET.fromstring(payload)
    except ET.ParseError as exc:
        raise RuntimeError("settings plugin metadata is not XML") from exc
    for tag in ("release", "latest"):
        node = root.find(f"./versioning/{tag}")
        text = (node.text or "").strip() if node is not None else ""
        if text:
            return text
    raise RuntimeError("settings plugin metadata has no release")


def restore_settings_plugin(report: dict, root: Path, latest: str | None = None) -> str | None:
    """Put the settings plugin marker back when includeBuild left it out of the report."""
    if report_has_settings_pin(report):
        return None
    current = declared_settings_version(root)
    if not current:
        return None
    if latest is None:
        latest = maven_settings_release()
    row = {
        "group": SETTINGS_PIN[0],
        "name": SETTINGS_PIN[1],
        "version": current,
    }
    current_key = dotted_version(current)
    latest_key = dotted_version(latest)
    if current_key is not None and latest_key is not None and latest_key > current_key:
        row["available"] = {"release": latest, "milestone": latest}
        outdated = report.setdefault("outdated", {})
        dependencies = list(outdated.get("dependencies") or [])
        dependencies.append(row)
        outdated["dependencies"] = dependencies
        outdated["count"] = len(dependencies)
        report["count"] = int(report.get("count") or 0) + 1
        return (
            " - "
            f"{SETTINGS_PIN[0]}:{SETTINGS_PIN[1]} [{current} -> {latest}]\n"
        )
    current_section = report.setdefault("current", {})
    dependencies = list(current_section.get("dependencies") or [])
    dependencies.append(row)
    current_section["dependencies"] = dependencies
    report["count"] = int(report.get("count") or 0) + 1
    return f" - {SETTINGS_PIN[0]}:{SETTINGS_PIN[1]}:{current}\n"


def workflow_pin_version(report: dict) -> str | None:
    """Dotted-numeric pin sentence only. Not the editor's chosen version."""
    rows = (report.get("outdated") or {}).get("dependencies") or []
    found = []
    for row in rows:
        key = (row.get("group"), row.get("name"))
        if key not in WANTED_PIN:
            continue
        version = None
        available = row.get("available") or {}
        for field in ("release", "milestone"):
            value = available.get(field)
            if isinstance(value, str) and PIN_VERSION_RE.fullmatch(value):
                version = value
                break
        if version:
            found.append((key, version))
        else:
            print(
                "::warning::outdated org.podval.conventions coordinate has no "
                "dotted-numeric release or milestone"
            )
    version = next((value for key, value in found if key == SETTINGS_PIN), None)
    if version is None and found:
        version = found[0][1]
    if version is not None:
        others = sorted({value for key, value in found if value != version})
        if others:
            print(
                f"::warning::workflow pin sentence keeps {version}; also saw {', '.join(others)}"
            )
    return version


def mask_comments(text: str) -> str:
    chars = list(text)
    index = 0
    limit = len(chars)
    while index < limit:
        if chars[index] == "/" and index + 1 < limit and chars[index + 1] == "*":
            end = index + 2
            while end + 1 < limit and not (chars[end] == "*" and chars[end + 1] == "/"):
                end += 1
            stop = limit if end + 1 >= limit else end + 2
            for cursor in range(index, stop):
                if chars[cursor] != "\n":
                    chars[cursor] = " "
            index = stop
            continue
        if chars[index] == "/" and index + 1 < limit and chars[index + 1] == "/":
            while index < limit and chars[index] != "\n":
                chars[index] = " "
                index += 1
            continue
        if chars[index] in ("'", '"'):
            quote = chars[index]
            if index + 2 < limit and chars[index + 1] == quote and chars[index + 2] == quote:
                end = index + 3
                while end + 2 < limit and not (
                    chars[end] == quote and chars[end + 1] == quote and chars[end + 2] == quote
                ):
                    end += 1
                stop = min(limit, end + 3)
                for cursor in range(index, stop):
                    if chars[cursor] != "\n":
                        chars[cursor] = " "
                index = stop
                continue
            index += 1
            while index < limit:
                if chars[index] == "\\":
                    index += 2
                    continue
                if chars[index] == quote or chars[index] == "\n":
                    index += 1
                    break
                index += 1
            continue
        index += 1
    return "".join(chars)


def find_literal_spans(mask: str, group: str, name: str, current: str) -> list[tuple[int, int]]:
    if not group or not name or not current:
        return []
    needle = f"{group}:{name}:{current}"
    spans = []
    start = 0
    while True:
        found = mask.find(needle, start)
        if found < 0:
            break
        end = found + len(needle)
        before = found == 0 or re.match(r"[A-Za-z0-9._+-]", mask[found - 1]) is None
        after = end == len(mask) or re.match(r"[A-Za-z0-9._+-]", mask[end]) is None
        if before and after:
            spans.append((found, end))
            start = end
        else:
            start = found + 1
    return spans


def plugin_ids(group: str, name: str) -> list[str]:
    ids = []
    if name == f"{group}.gradle.plugin":
        ids.append(group)
    if name not in ids:
        ids.append(name)
    return ids


def find_plugin_spans(mask: str, group: str, name: str, current: str) -> list[tuple[int, int]]:
    spans = []
    seen = set()
    for plugin_id in plugin_ids(group, name):
        pattern = re.compile(
            r"id\s*\(?\s*(['\"])"
            + re.escape(plugin_id)
            + r"\1\s*\)?\s+version\s+((['\"])"
            + re.escape(current)
            + r"\3)"
        )
        for match in pattern.finditer(mask):
            start, end = match.start(2) + 1, match.end(2) - 1
            if (start, end) not in seen:
                seen.add((start, end))
                spans.append((start, end))
    return spans


def find_var_uses(mask: str, group: str, name: str) -> list[str]:
    pattern = re.compile(
        re.escape(group)
        + ":"
        + re.escape(name)
        + r":\$(\{([A-Za-z_][A-Za-z0-9_]*)\}|([A-Za-z_][A-Za-z0-9_]*))"
    )
    found = []
    for match in pattern.finditer(mask):
        if match.start() > 0 and re.match(r"[A-Za-z0-9._+-]", mask[match.start() - 1]):
            continue
        var = match.group(2) or match.group(3)
        if match.group(3):
            end = match.end(3)
            if end < len(mask) and re.match(r"[A-Za-z0-9_]", mask[end]):
                continue
        if var not in found:
            found.append(var)
    return found


def find_assignments(mask: str) -> list[Assignment]:
    return [
        Assignment(match.group(1), match.group(3), match.start(3), match.end(3))
        for match in ASSIGN_RE.finditer(mask)
    ]


def iter_gradle_files(root: Path, repository: str) -> list[Path]:
    found = []
    for dirpath, dirnames, filenames in os.walk(root):
        parts = Path(dirpath).parts
        if repository == "dubinsky/scalajs-gradle" and "cross-compile-example" in parts:
            dirnames[:] = []
            continue
        dirnames[:] = [
            name
            for name in dirnames
            if name not in SKIP_DIRS
            and not (repository == "dubinsky/scalajs-gradle" and name == "cross-compile-example")
        ]
        for name in filenames:
            if name in GRADLE_FILES:
                found.append(Path(dirpath) / name)
    return found


def iter_scala_files(root: Path, repository: str) -> list[Path]:
    base = root / "src" / "main" / "scala"
    if not base.is_dir():
        return []
    found = []
    for path in base.rglob("*.scala"):
        # `org.podval.tools.build` is a package. Skip only a Gradle output directory.
        if "cross-compile-example" in path.parts and repository == "dubinsky/scalajs-gradle":
            continue
        found.append(path)
    return found


def versions_writer_exists(root: Path) -> bool:
    return (root / VERSIONS_WRITER).is_file()


def read_properties(root: Path) -> dict[str, str]:
    path = root / "gradle.properties"
    if not path.is_file():
        return {}
    props = {}
    for raw in path.read_text(encoding="utf-8").splitlines():
        line = raw.strip()
        if not line or line.startswith("#") or line.startswith("!"):
            continue
        if "=" not in line:
            continue
        key, value = line.split("=", 1)
        props[key.strip()] = value.strip()
    return props


def enclosing_object(mask: str, offset: int) -> str | None:
    matches = list(OBJECT_RE.finditer(mask, 0, offset))
    if not matches:
        return None
    return matches[-1].group(1)


def find_owners(scala_files: dict[Path, tuple[str, str]], current: str) -> list[LiteralHit]:
    hits = []
    for path, (_text, mask) in scala_files.items():
        for kind, pattern in OWNER_PATTERNS:
            if kind == "gradleVersion":
                continue
            for match in pattern.finditer(mask):
                version = match.group(2)
                if version != current:
                    continue
                obj = enclosing_object(mask, match.start())
                if kind == "versionDefault" and obj in FORBIDDEN_OBJECTS:
                    continue
                hits.append(
                    LiteralHit(path, match.start(2), match.end(2), version, obj, kind)
                )
    return hits


def find_gradle_version(scala_files: dict[Path, tuple[str, str]], running: str) -> list[LiteralHit]:
    pattern = dict(OWNER_PATTERNS)["gradleVersion"]
    hits = []
    for path, (_text, mask) in scala_files.items():
        for match in pattern.finditer(mask):
            if match.group(2) != running:
                continue
            hits.append(
                LiteralHit(
                    path,
                    match.start(2),
                    match.end(2),
                    match.group(2),
                    enclosing_object(mask, match.start()),
                    "gradleVersion",
                )
            )
    return hits


def property_selected(
    root: Path,
    masks: list[str],
    props: dict[str, str],
    group: str,
    name: str,
    current: str,
) -> bool:
    if not versions_writer_exists(root):
        return False
    if (
        group == "org.scala-lang"
        and name == "scala3-library_3"
        and props.get("version_scala") == current
        and any(SCALA_PROPERTY_LINE.search(mask) for mask in masks)
    ):
        return True
    pattern = re.compile(
        re.escape(group) + ":" + re.escape(name) + r":\$\{?(version_[A-Za-z0-9_]+)\}?"
    )
    for mask in masks:
        for match in pattern.finditer(mask):
            if match.start() > 0 and re.match(r"[A-Za-z0-9._+-]", mask[match.start() - 1]):
                continue
            key = match.group(1)
            end = match.end(1)
            if end < len(mask) and re.match(r"[A-Za-z0-9_]", mask[end]):
                continue
            if props.get(key) == current:
                return True
    return False


def gradle_running_version(report: dict) -> str:
    running = ((report.get("gradle") or {}).get("running") or {}).get("version")
    if isinstance(running, str) and running.strip():
        return running.strip()
    return ""


def _text(value) -> str:
    return value if isinstance(value, str) else ""


def add_changelog_bullet(root: Path) -> None:
    path = root / "CHANGELOG.md"
    if not path.is_file():
        return
    original = path.read_text(encoding="utf-8")
    lines = original.splitlines(keepends=True)
    start = None
    for index, line in enumerate(lines):
        if re.match(r"^## \[Unreleased\]\s*$", line):
            start = index
            break
    if start is None:
        return
    end = len(lines)
    for index in range(start + 1, len(lines)):
        if lines[index].startswith("## ["):
            end = index
            break
    for line in lines[start + 1 : end]:
        if line.strip() == SUBJECT:
            return
    insert_at = None
    for index in range(start + 1, end):
        if lines[index].startswith("- "):
            insert_at = index
            break
    bullet = SUBJECT + "\n"
    if insert_at is None:
        lines.insert(start + 1, bullet)
    else:
        lines.insert(insert_at, bullet)
    updated = "".join(lines)
    if updated != original:
        path.write_text(updated, encoding="utf-8")


def update_xml_readme(text: str, var_to_version: dict[str, str]) -> str:
    if not var_to_version:
        return text
    lines = text.splitlines(keepends=True)
    fences = []
    opened = None
    for index, line in enumerate(lines):
        if line.strip() == "----":
            if opened is None:
                opened = index
            else:
                fences.append((opened, index))
                opened = None
    markers = {}
    for var, version in var_to_version.items():
        for marker in XML_README_VARS.get(var, ()):
            markers[marker] = version
    if not markers:
        return text

    def replace_line(line: str) -> str:
        for marker, version in markers.items():
            found = line.find(marker)
            if found < 0:
                continue
            start = found + len(marker)
            end = start
            while end < len(line) and line[end] not in "'\" \t\r\n)":
                end += 1
            if end > start:
                line = line[:start] + version + line[end:]
        return line

    for begin, finish in fences:
        block = "".join(lines[begin : finish + 1])
        if not any(marker in block for marker in XML_ADAPTER_MARKERS):
            continue
        for index in range(begin + 1, finish):
            lines[index] = replace_line(lines[index])
    return "".join(lines)


def _apply_spans(text: str, spans: list[tuple[int, int, str]]) -> str:
    unique = []
    seen = set()
    for span in spans:
        if span in seen:
            continue
        seen.add(span)
        unique.append(span)
    ordered = sorted(unique, key=lambda item: item[0])
    for (start, end, _), (next_start, _next_end, _) in zip(ordered, ordered[1:]):
        if end > next_start:
            raise RuntimeError("overlapping edits")
    for start, end, new in reversed(ordered):
        text = text[:start] + new + text[end:]
    return text


def apply_edits(root: Path, report: dict, repository: str) -> EditResult:
    root = root.resolve()
    outdated = report.get("outdated") or {}
    count = int(outdated.get("count", 0))
    current = (report.get("gradle") or {}).get("current") or {}
    gradle_update = bool(current.get("isUpdateAvailable"))
    gradle_failure = bool(current.get("isFailure"))
    gradle_version = _text(current.get("version"))
    gradle_reason = _text(current.get("reason"))
    gradle_from = gradle_running_version(report)
    gradle_bump = gradle_update and not gradle_failure and bool(gradle_version)
    pin = workflow_pin_version(report) or ""
    pin_field = f"v{pin}" if pin else ""
    print(
        f"outdated.count={count} gradle.current.update="
        f"{'true' if gradle_update else 'false'} version={gradle_version} "
        f"workflow-pin-sentence={pin_field}"
    )
    if gradle_failure:
        print(f"::warning::Gradle current-channel check failed: {gradle_reason}")

    def empty(outcome: str, applied=None, not_applied=None, needs=False, script=False, selections=None):
        return EditResult(
            outcome=outcome,
            outdated_count=count,
            pin_version=pin,
            gradle_update=gradle_update,
            gradle_failure=gradle_failure,
            gradle_reason=gradle_reason,
            gradle_version=gradle_version,
            gradle_from=gradle_from,
            gradle_to=gradle_version if gradle_bump else "",
            needs_write_versions=needs,
            scala_script=script,
            repository=repository,
            applied=applied or [],
            not_applied=not_applied or [],
            selections=selections or [],
        )

    if count == 0 and not gradle_update:
        return empty("clean")

    gradle_paths = iter_gradle_files(root, repository)
    gradle_text = {}
    gradle_mask = {}
    for path in gradle_paths:
        text = path.read_text(encoding="utf-8")
        gradle_text[path] = text
        gradle_mask[path] = mask_comments(text)
    masks = list(gradle_mask.values())
    props = read_properties(root)
    scala_files = {}
    if versions_writer_exists(root):
        for path in iter_scala_files(root, repository):
            text = path.read_text(encoding="utf-8")
            scala_files[path] = (text, mask_comments(text))

    pendings = []
    skipped = []
    for index, row in enumerate(outdated.get("dependencies") or []):
        group = _text(row.get("group"))
        name = _text(row.get("name"))
        current_version = _text(row.get("version"))
        picked = chosen(row)
        if not picked:
            skipped.append(
                (
                    index,
                    {
                        "group": group,
                        "name": name,
                        "current": current_version,
                        "reason": "no release or milestone",
                    },
                )
            )
            continue
        if not group or not name:
            skipped.append(
                (
                    index,
                    {
                        "group": group,
                        "name": name,
                        "current": current_version,
                        "reason": "not on one line",
                    },
                )
            )
            continue
        literals = []
        variables = []
        for path, mask in gradle_mask.items():
            for start, end in find_literal_spans(mask, group, name, current_version):
                literals.append((path, start, end, f"{group}:{name}:{picked}"))
            for start, end in find_plugin_spans(mask, group, name, current_version):
                literals.append((path, start, end, picked))
            assigns = find_assignments(mask)
            for var in find_var_uses(mask, group, name):
                matches = [item for item in assigns if item.name == var]
                if len(matches) == 1 and matches[0].value == current_version:
                    variables.append((path, var))
        scala_hits = []
        scala_problem = None
        if property_selected(root, masks, props, group, name, current_version):
            owners = find_owners(scala_files, current_version)
            if len(owners) == 1:
                scala_hits = owners
            elif len(owners) > 1:
                scala_problem = "ambiguous"
            else:
                scala_problem = "missing"
        pendings.append(
            Pending(
                index=index,
                group=group,
                name=name,
                current=current_version,
                chosen=picked,
                literals=literals,
                variables=variables,
                scala=scala_hits,
                scala_problem=scala_problem,
            )
        )

    var_groups = defaultdict(list)
    for pending in pendings:
        for key in pending.variables:
            var_groups[key].append(pending)
    disagree = {
        key
        for key, group in var_groups.items()
        if len({item.chosen for item in group}) != 1
    }
    scala_groups = defaultdict(list)
    for pending in pendings:
        for hit in pending.scala:
            scala_groups[(hit.path, hit.start, hit.end)].append(pending)
    scala_disagree = {
        key
        for key, group in scala_groups.items()
        if len({item.chosen for item in group}) != 1
    }

    edits = defaultdict(list)
    changed_vars = {}
    applied_rows = []
    scala_script = False
    for pending in pendings:
        ok_vars = [key for key in pending.variables if key not in disagree]
        bad_vars = [key for key in pending.variables if key in disagree]
        ok_scala = [
            hit
            for hit in pending.scala
            if (hit.path, hit.start, hit.end) not in scala_disagree
        ]
        bad_scala = [
            hit
            for hit in pending.scala
            if (hit.path, hit.start, hit.end) in scala_disagree
        ]
        if not pending.literals and not ok_vars and not ok_scala:
            if bad_vars:
                reason = "variable targets disagree"
            elif bad_scala or pending.scala_problem == "ambiguous":
                reason = "ambiguous Version literal"
            else:
                reason = "not on one line"
            skipped.append(
                (
                    pending.index,
                    {
                        "group": pending.group,
                        "name": pending.name,
                        "current": pending.current,
                        "reason": reason,
                    },
                )
            )
            continue
        for path, start, end, new in pending.literals:
            edits[path].append((start, end, new))
        for key in ok_vars:
            changed_vars[key] = pending.chosen
        for hit in ok_scala:
            edits[hit.path].append((hit.start, hit.end, pending.chosen))
            if (
                hit.obj == "Scala3WithScala3Library"
                and repository == "dubinsky/scalajs-gradle"
            ):
                scala_script = True
        applied_rows.append(
            (
                pending.index,
                {
                    "group": pending.group,
                    "name": pending.name,
                    "current": pending.current,
                    "chosen": pending.chosen,
                },
            )
        )

    for (path, var), new in changed_vars.items():
        matches = [item for item in find_assignments(gradle_mask[path]) if item.name == var]
        if len(matches) == 1:
            edits[path].append((matches[0].start, matches[0].end, new))

    if gradle_bump and scala_files and gradle_from:
        hits = find_gradle_version(scala_files, gradle_from)
        if len(hits) == 1:
            hit = hits[0]
            edits[hit.path].append((hit.start, hit.end, gradle_version))

    originals = dict(gradle_text)
    for path, (text, _mask) in scala_files.items():
        originals[path] = text
    selections = []
    needs_write_versions = False
    for path, spans in edits.items():
        updated = _apply_spans(originals[path], spans)
        if updated == originals[path]:
            continue
        path.write_text(updated, encoding="utf-8")
        if path.suffix == ".scala":
            needs_write_versions = True
            relative = path.relative_to(root).as_posix()
            for start, end, new in spans:
                old = originals[path][start:end]
                if old != new:
                    selections.append({"path": relative, "old": old, "new": new})

    if repository == "dubinsky/xml" and changed_vars:
        readme_versions = {}
        for (_path, var), version in changed_vars.items():
            if var not in XML_README_VARS:
                continue
            previous = readme_versions.get(var)
            if previous is not None and previous != version:
                continue
            readme_versions[var] = version
        readme = root / "README.adoc"
        if readme_versions and readme.is_file():
            original = readme.read_text(encoding="utf-8")
            updated = update_xml_readme(original, readme_versions)
            if updated != original:
                readme.write_text(updated, encoding="utf-8")

    applied = [row for _index, row in sorted(applied_rows, key=lambda item: item[0])]
    not_applied = [row for _index, row in sorted(skipped, key=lambda item: item[0])]
    if applied or gradle_bump:
        add_changelog_bullet(root)

    for row in applied:
        print(f"applied `{row['group']}:{row['name']}` `{row['current']}` → `{row['chosen']}`")
    if gradle_bump:
        print(f"applied Gradle `{gradle_from}` → `{gradle_version}`")
    for row in not_applied:
        print(
            f"::warning::{row['group']}:{row['name']} {row['current']} not applied: {row['reason']}"
        )

    outcome = "changes" if applied or gradle_bump else "none-applied"
    return empty(
        outcome,
        applied=applied,
        not_applied=not_applied,
        needs=needs_write_versions,
        script=scala_script,
        selections=selections,
    )


def trees_match(
    open_pr_count: int,
    remote_sha: str,
    fetch_ok: bool,
    remote_tree: str | None,
    head_tree: str | None,
) -> bool:
    if open_pr_count != 1 or not remote_sha or not fetch_ok:
        return False
    if not remote_tree or not head_tree:
        return False
    return remote_tree == head_tree


def assert_safe_push(destination: str) -> None:
    if destination in PROTECTED_DESTINATIONS:
        print("::error::refusing to push master or main")
        raise SystemExit(1)


def push_command(remote_sha: str) -> list[str]:
    destination = "refs/heads/dependency-updates"
    assert_safe_push(destination)
    if remote_sha and SHA_RE.fullmatch(remote_sha) is None:
        print("::error::refusing to push; fetched SHA is not a commit id")
        raise SystemExit(1)
    if remote_sha:
        return [
            "git",
            "push",
            f"--force-with-lease={destination}:{remote_sha}",
            "origin",
            f"HEAD:{destination}",
        ]
    return ["git", "push", "origin", f"HEAD:{destination}"]


def delete_branch_argv() -> list[str]:
    destination = "refs/heads/dependency-updates"
    assert_safe_push(destination)
    return ["git", "push", "origin", "--delete", destination]


def gh_create_argv(body_file: str) -> list[str]:
    return [
        "gh",
        "pr",
        "create",
        "--base",
        "master",
        "--head",
        BRANCH,
        "--title",
        SUBJECT,
        "--body-file",
        body_file,
    ]


def gh_edit_argv(body_file: str) -> list[str]:
    return [
        "gh",
        "pr",
        "edit",
        BRANCH,
        "--title",
        SUBJECT,
        "--body-file",
        body_file,
    ]


def gh_close_argv() -> list[str]:
    return ["gh", "pr", "close", BRANCH]


def git_identity_commands() -> list[list[str]]:
    return [
        ["git", "config", "user.name", BOT_NAME],
        ["git", "config", "user.email", BOT_EMAIL],
    ]


def plan_idle(*, report_clean: bool, open_pr_count: int) -> IdlePlan:
    if open_pr_count > 1:
        return IdlePlan(
            False,
            False,
            False,
            False,
            False,
            "more than one open pull request from dependency-updates",
        )
    close_pr = open_pr_count == 1
    return IdlePlan(
        create_pr=False,
        close_issue=report_clean,
        close_pr=close_pr,
        delete_branch=report_clean or close_pr,
        push=False,
    )


def plan_after_commit(
    open_pr_count: int,
    remote_sha: str,
    fetch_ok: bool,
    remote_tree: str | None,
    head_tree: str | None,
) -> PushPlan:
    if open_pr_count > 1:
        return PushPlan(
            True,
            None,
            None,
            "more than one open pull request from dependency-updates",
        )
    if trees_match(open_pr_count, remote_sha, fetch_ok, remote_tree, head_tree):
        return PushPlan(True, None, "edit", None)
    action = "edit" if open_pr_count == 1 else "create"
    return PushPlan(False, tuple(push_command(remote_sha)), action, None)


def parse_porcelain(text: str) -> list[tuple[str, str]]:
    entries = []
    for line in text.splitlines():
        if len(line) < 4:
            continue
        code = line[:2]
        body = line[3:]
        if body.startswith('"') and body.endswith('"'):
            body = body[1:-1].replace('\\"', '"')
        if " -> " in body:
            body = body.split(" -> ", 1)[1]
        entries.append((code, body))
    return entries


def changed_lines(diff: str) -> tuple[list[str], list[str]]:
    removed = []
    added = []
    for line in diff.splitlines():
        if line.startswith("---") or line.startswith("+++"):
            continue
        if line.startswith("-"):
            removed.append(line[1:])
        elif line.startswith("+"):
            added.append(line[1:])
    return removed, added


def scala_diff_is_selected(diff: str, pairs: list[tuple[str, str]]) -> bool:
    removed, added = changed_lines(diff)
    if not removed or len(removed) != len(added):
        return False
    unused = list(pairs)
    for old_line, new_line in zip(removed, added):
        found = None
        for index, (old, new) in enumerate(unused):
            call = f'Version("{old}")' in old_line or f"Version('{old}')" in old_line
            if call and old_line.replace(old, new, 1) == new_line:
                found = index
                break
        if found is None:
            return False
        unused.pop(found)
    return True


def xml_readme_diff_ok(diff: str) -> bool:
    removed, added = changed_lines(diff)
    if not removed or len(removed) != len(added):
        return False
    for old_line, new_line in zip(removed, added):
        if old_line == new_line:
            return False
        if not any(marker in old_line and marker in new_line for marker in XML_ADAPTER_MARKERS):
            return False
    return True


def path_allowed(repository: str, path: str, diff: str, selections: list[dict]) -> bool:
    norm = path.replace("\\", "/")
    if norm.startswith("/") or ".." in norm.split("/"):
        return False
    base = norm.rsplit("/", 1)[-1]
    if base in GRADLE_FILES or norm == "CHANGELOG.md" or norm in WRAPPER_PATHS:
        return True
    if repository == "dubinsky/scalajs-gradle":
        if norm in GENERATED_PATHS:
            return True
        if norm.startswith("src/main/scala/") and norm.endswith(".scala"):
            pairs = [
                (item["old"], item["new"])
                for item in selections
                if item.get("path") == norm
            ]
            return bool(pairs) and scala_diff_is_selected(diff, pairs)
    if repository == "dubinsky/xml" and norm == "README.adoc":
        return xml_readme_diff_ok(diff)
    return False


def generated_extra(before: dict[str, str], after: dict[str, str]) -> list[str]:
    extra = []
    for path in sorted(set(before) | set(after)):
        norm = path.replace("\\", "/")
        if norm in GENERATED_PATHS:
            continue
        if before.get(path) != after.get(path):
            extra.append(norm)
    return extra


def worktree_digest(root: Path) -> dict[str, str]:
    listed: list[str] = []
    for argv in (
        ["git", "ls-files", "-z"],
        ["git", "ls-files", "-z", "--others", "--exclude-standard"],
    ):
        completed = subprocess.run(argv, cwd=root, text=True, capture_output=True)
        if completed.returncode != 0:
            raise RuntimeError("git ls-files rejected: " + _clip(completed.stderr))
        listed.extend(part for part in completed.stdout.split("\0") if part)
    digest = {}
    for rel in listed:
        path = root / rel
        if path.is_file():
            digest[rel] = hashlib.sha256(path.read_bytes()).hexdigest()
        else:
            digest[rel] = ""
    return digest


def render_pr_body(result: dict) -> str:
    lines = ["Applied", ""]
    for row in result.get("applied") or []:
        lines.append(
            f"- `{row['group']}:{row['name']}` `{row['current']}` → `{row['chosen']}`"
        )
    if result.get("gradle_to"):
        lines.append(f"- Gradle `{result.get('gradle_from') or ''}` → `{result['gradle_to']}`")
    lines.append("")
    lines.append("Not applied")
    lines.append("")
    for row in result.get("not_applied") or []:
        lines.append(
            f"- `{row['group']}:{row['name']}` `{row['current']}` — {row['reason']}"
        )
    lines.append("")
    if result.get("scala_script"):
        lines.append("Scala versions")
        lines.append("")
        lines.append(f"- {SCALA_SCRIPT_SENTENCE}")
        lines.append("")
    return "\n".join(lines)


def render_issue_body(
    *,
    outdated: int,
    pin_version: str | None,
    gradle_update: bool,
    gradle_version: str,
    report_text: str,
    pr_number: int | None,
    not_applied: list,
    job_error: str | None,
) -> str:
    parts = [
        "Automated report from [`dependencyUpdates`](https://github.com/ben-manes/gradle-versions-plugin).\n\n",
        f"Outdated dependencies: **{outdated}**\n\n",
    ]
    if pin_version:
        parts.append(
            f"The workflow pin is the commit of tag `v{pin_version}` on `dubinsky/podval-gradle`.\n\n"
        )
    if gradle_update:
        parts.append(f"Gradle current channel: **{gradle_version}** is available.\n\n")
    else:
        parts.append("Gradle current channel: no update.\n\n")
    if pr_number is not None:
        parts.append(f"Pull request: #{pr_number}\n\n")
    if not_applied:
        parts.append("Not applied:\n\n")
        for row in not_applied:
            parts.append(
                f"- `{row['group']}:{row['name']}` `{row['current']}` — {row['reason']}\n"
            )
        parts.append("\n")
    if job_error:
        parts.append(f"Job error: {job_error}\n\n")
    parts.append("<details><summary>Full report</summary>\n\n```\n")
    parts.append(report_text)
    if not report_text.endswith("\n"):
        parts.append("\n")
    parts.append("```\n\n</details>\n\n")
    parts.append(ISSUE_FOOTER + "\n")
    return "".join(parts)


def _runner_temp() -> Path:
    return Path(os.environ.get("RUNNER_TEMP") or tempfile.gettempdir())


def _clip(text: str, limit: int = 500) -> str:
    flat = " ".join((text or "").split())
    if len(flat) <= limit:
        return flat
    return flat[:limit] + "..."


def _run(argv: list[str], cwd: Path) -> subprocess.CompletedProcess[str]:
    print("+ " + " ".join(shlex.quote(arg) for arg in argv), flush=True)
    completed = subprocess.run(argv, cwd=cwd, text=True, capture_output=True)
    if completed.stdout:
        print(completed.stdout, end="" if completed.stdout.endswith("\n") else "\n")
    if completed.stderr:
        print(completed.stderr, end="" if completed.stderr.endswith("\n") else "\n", file=sys.stderr)
    return completed


def _load_report_text(report_txt: Path, report_json: Path) -> str:
    if report_txt.is_file():
        return report_txt.read_text(encoding="utf-8")
    return json.dumps(json.loads(report_json.read_text(encoding="utf-8")), indent=2)


def _issue_body(result: dict, report_text: str, pr_number: int | None, job_error: str | None) -> str:
    return render_issue_body(
        outdated=int(result.get("outdated_count") or 0),
        pin_version=result.get("pin_version") or None,
        gradle_update=bool(result.get("gradle_update")),
        gradle_version=result.get("gradle_version") or "",
        report_text=report_text,
        pr_number=pr_number,
        not_applied=result.get("not_applied") or [],
        job_error=job_error,
    )


def _open_issue_number(root: Path) -> int | None:
    completed = _run(
        ["gh", "issue", "list", "--state", "open", "--limit", "50", "--json", "number,title"],
        root,
    )
    if completed.returncode != 0:
        raise RuntimeError(_clip(completed.stderr or completed.stdout))
    for item in json.loads(completed.stdout or "[]"):
        if item.get("title") == ISSUE_TITLE:
            return int(item["number"])
    return None


def _open_pr_numbers(root: Path) -> list[int]:
    completed = _run(
        [
            "gh",
            "pr",
            "list",
            "--head",
            BRANCH,
            "--base",
            "master",
            "--state",
            "open",
            "--json",
            "number",
        ],
        root,
    )
    if completed.returncode != 0:
        raise RuntimeError(_clip(completed.stderr or completed.stdout))
    return [int(item["number"]) for item in json.loads(completed.stdout or "[]")]


def _write_body(name: str, text: str) -> Path:
    path = _runner_temp() / name
    path.write_text(text, encoding="utf-8")
    return path


def _upsert_issue(root: Path, body: str) -> None:
    body_file = _write_body("issue-body.md", body)
    number = _open_issue_number(root)
    if number is None:
        print(f"Creating issue: {ISSUE_TITLE}")
        completed = _run(
            ["gh", "issue", "create", "--title", ISSUE_TITLE, "--body-file", str(body_file)],
            root,
        )
    else:
        print(f"Updating open issue #{number}")
        completed = _run(
            ["gh", "issue", "edit", str(number), "--body-file", str(body_file)],
            root,
        )
    if completed.returncode != 0:
        raise RuntimeError(_clip(completed.stderr or completed.stdout))


def _close_issue(root: Path) -> None:
    number = _open_issue_number(root)
    if number is None:
        return
    print(f"Closing issue #{number}")
    completed = _run(
        ["gh", "issue", "close", str(number), "--comment", ISSUE_CLOSE_COMMENT],
        root,
    )
    if completed.returncode != 0:
        raise RuntimeError(_clip(completed.stderr or completed.stdout))


def _ensure_master(root: Path) -> None:
    completed = _run(["git", "rev-parse", "--abbrev-ref", "HEAD"], root)
    if completed.returncode != 0 or completed.stdout.strip() != "master":
        print("::error::Default branch is not master")
        raise SystemExit(1)


def _die(root: Path, result: dict, report_text: str, message: str) -> None:
    print(f"::error::{message}")
    try:
        pr_number = None
        try:
            numbers = _open_pr_numbers(root)
            if len(numbers) == 1:
                pr_number = numbers[0]
        except RuntimeError:
            pr_number = None
        _upsert_issue(root, _issue_body(result, report_text, pr_number, message))
    except Exception as exc:
        print(f"::error::issue update failed: {exc}")
    raise SystemExit(1)


def _delete_remote_branch(root: Path) -> None:
    completed = _run(delete_branch_argv(), root)
    if completed.returncode == 0:
        return
    err = (completed.stderr or "") + (completed.stdout or "")
    if "does not exist" in err:
        return
    print(f"::warning::rejected delete of refs/heads/dependency-updates: {_clip(err)}")


def _close_pull_request(root: Path) -> None:
    completed = _run(gh_close_argv(), root)
    if completed.returncode != 0:
        err = (completed.stderr or "") + (completed.stdout or "")
        raise RuntimeError(_clip(err) or "gh pr close failed")


def _working_diff(root: Path, code: str, path: str) -> str:
    if "?" in code:
        text = (root / path).read_text(encoding="utf-8", errors="replace")
        return "".join("+" + line + "\n" for line in text.splitlines())
    completed = _run(["git", "diff", "HEAD", "--", path], root)
    return completed.stdout


def _load_result(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def cmd_edit(args: argparse.Namespace) -> int:
    report_path = Path(args.report)
    if not report_path.is_file():
        print(f"::error::Missing {report_path}")
        return 1
    report = json.loads(report_path.read_text(encoding="utf-8"))
    try:
        restored = restore_settings_plugin(report, Path(args.root))
    except RuntimeError as exc:
        print(f"::error::{exc}")
        return 1
    if restored is not None:
        report_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
        report_txt = report_path.with_suffix(".txt")
        if report_txt.is_file():
            text = report_txt.read_text(encoding="utf-8")
            if not text.endswith("\n"):
                text += "\n"
            report_txt.write_text(
                text + "\nRestored settings plugin marker:\n" + restored,
                encoding="utf-8",
            )
    result = apply_edits(Path(args.root), report, args.repository)
    Path(args.result).write_text(json.dumps(result.as_json(), indent=2) + "\n", encoding="utf-8")
    return 0


def cmd_close_clean(args: argparse.Namespace) -> int:
    root = Path(args.root)
    result = _load_result(Path(args.result))
    report_text = _load_report_text(Path(args.report_txt), Path(args.report_json))
    try:
        _ensure_master(root)
    except SystemExit:
        _die(root, result, report_text, "Default branch is not master")
    try:
        numbers = _open_pr_numbers(root)
    except RuntimeError as exc:
        _die(root, result, report_text, f"gh pr list rejected: {exc}")
    idle = plan_idle(report_clean=True, open_pr_count=len(numbers))
    if idle.error:
        _die(root, result, report_text, idle.error)
    if idle.close_pr:
        try:
            _close_pull_request(root)
        except RuntimeError as exc:
            _die(root, result, report_text, f"gh pr close rejected: {exc}")
    if idle.delete_branch:
        _delete_remote_branch(root)
    try:
        if idle.close_issue:
            _close_issue(root)
    except RuntimeError as exc:
        _die(root, result, report_text, f"gh issue close rejected: {exc}")
    return 0


def cmd_fail(args: argparse.Namespace) -> int:
    root = Path(args.root)
    result = _load_result(Path(args.result))
    report_text = _load_report_text(Path(args.report_txt), Path(args.report_json))
    _die(root, result, report_text, args.message)
    return 1


def cmd_snapshot(args: argparse.Namespace) -> int:
    root = Path(args.root)
    try:
        digest = worktree_digest(root)
    except RuntimeError as exc:
        print(f"::error::{exc}")
        return 1
    Path(args.out).write_text(
        json.dumps(digest, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    return 0


def cmd_check_generated(args: argparse.Namespace) -> int:
    root = Path(args.root)
    result = _load_result(Path(args.result))
    report_text = _load_report_text(Path(args.report_txt), Path(args.report_json))
    before = json.loads(Path(args.before).read_text(encoding="utf-8"))
    try:
        after = worktree_digest(root)
    except RuntimeError as exc:
        _die(root, result, report_text, str(exc))
    extra = generated_extra(before, after)
    if not extra:
        return 0
    _die(root, result, report_text, "dirty generated file: " + ", ".join(extra))
    return 1


def cmd_ship(args: argparse.Namespace) -> int:
    root = Path(args.root)
    result = _load_result(Path(args.result))
    report_text = _load_report_text(Path(args.report_txt), Path(args.report_json))
    repository = result.get("repository") or ""
    try:
        _ensure_master(root)
    except SystemExit:
        _die(root, result, report_text, "Default branch is not master")
    status = _run(["git", "status", "--porcelain"], root)
    if status.returncode != 0:
        _die(root, result, report_text, "git status rejected")
    entries = parse_porcelain(status.stdout)
    if entries:
        bad = []
        for code, path in entries:
            diff = _working_diff(root, code, path)
            if not path_allowed(repository, path, diff, result.get("selections") or []):
                bad.append(path)
        if bad:
            _die(root, result, report_text, "unexpected path " + ", ".join(bad))
    try:
        numbers = _open_pr_numbers(root)
    except RuntimeError as exc:
        _die(root, result, report_text, f"gh pr list rejected: {exc}")
    if not entries:
        idle = plan_idle(report_clean=False, open_pr_count=len(numbers))
        if idle.error:
            _die(root, result, report_text, idle.error)
        if idle.create_pr or idle.push or idle.close_issue:
            _die(root, result, report_text, "idle plan would open or close the wrong record")
        if idle.close_pr:
            try:
                _close_pull_request(root)
            except RuntimeError as exc:
                _die(root, result, report_text, f"gh pr close rejected: {exc}")
        if idle.delete_branch:
            _delete_remote_branch(root)
        try:
            remaining = _open_pr_numbers(root)
        except RuntimeError as exc:
            _die(root, result, report_text, f"gh pr list rejected: {exc}")
        pr_number = remaining[0] if len(remaining) == 1 else None
        try:
            _upsert_issue(root, _issue_body(result, report_text, pr_number, None))
        except RuntimeError as exc:
            _die(root, result, report_text, f"gh issue edit rejected: {exc}")
        return 0
    if len(numbers) > 1:
        _die(root, result, report_text, "more than one open pull request from dependency-updates")
    for argv in git_identity_commands():
        completed = _run(argv, root)
        if completed.returncode != 0:
            _die(root, result, report_text, "git config rejected")
    add = _run(["git", "add", "--", *[path for _code, path in entries]], root)
    if add.returncode != 0:
        _die(root, result, report_text, "git add rejected")
    commit = _run(["git", "commit", "-m", SUBJECT], root)
    if commit.returncode != 0:
        _die(root, result, report_text, "git commit rejected: " + _clip(commit.stderr))
    remote = _run(["git", "ls-remote", "origin", "refs/heads/dependency-updates"], root)
    if remote.returncode != 0:
        _die(root, result, report_text, "git ls-remote rejected: " + _clip(remote.stderr))
    remote_sha = ""
    if remote.stdout.strip():
        remote_sha = remote.stdout.split()[0]
    fetch_ok = False
    remote_tree = None
    if remote_sha:
        fetched = _run(["git", "fetch", "--depth", "1", "origin", remote_sha], root)
        fetch_ok = fetched.returncode == 0
        if fetch_ok:
            parsed = _run(["git", "rev-parse", f"{remote_sha}^{{tree}}"], root)
            if parsed.returncode == 0:
                remote_tree = parsed.stdout.strip()
            else:
                fetch_ok = False
    head = _run(["git", "rev-parse", "HEAD^{tree}"], root)
    if head.returncode != 0:
        _die(root, result, report_text, "HEAD tree is not available")
    plan = plan_after_commit(
        len(numbers),
        remote_sha,
        fetch_ok,
        remote_tree,
        head.stdout.strip(),
    )
    if plan.error:
        _die(root, result, report_text, plan.error)
    if not plan.skip_push:
        pushed = _run(list(plan.push_argv or []), root)
        if pushed.returncode != 0:
            _die(
                root,
                result,
                report_text,
                "git push rejected: " + _clip((pushed.stderr or "") + (pushed.stdout or "")),
            )
    body_file = _write_body("pr-body.md", render_pr_body(result))
    if plan.pr_action == "create":
        command = gh_create_argv(str(body_file))
    elif plan.pr_action == "edit":
        command = gh_edit_argv(str(body_file))
    else:
        _die(root, result, report_text, "no pull request action")
    opened = _run(command, root)
    if opened.returncode != 0:
        _die(
            root,
            result,
            report_text,
            f"{command[2]} rejected: " + _clip((opened.stderr or "") + (opened.stdout or "")),
        )
    try:
        after = _open_pr_numbers(root)
    except RuntimeError as exc:
        _die(root, result, report_text, f"gh pr list rejected: {exc}")
    pr_number = after[0] if after else None
    try:
        _upsert_issue(root, _issue_body(result, report_text, pr_number, None))
    except RuntimeError as exc:
        _die(root, result, report_text, f"gh issue edit rejected: {exc}")
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)

    edit = sub.add_parser("edit")
    edit.add_argument("--root", required=True)
    edit.add_argument("--report", required=True)
    edit.add_argument("--repository", required=True)
    edit.add_argument("--result", required=True)
    edit.set_defaults(func=cmd_edit)

    snap = sub.add_parser("snapshot")
    snap.add_argument("--root", required=True)
    snap.add_argument("--out", required=True)
    snap.set_defaults(func=cmd_snapshot)

    for name, func in (
        ("close-clean", cmd_close_clean),
        ("fail", cmd_fail),
        ("check-generated", cmd_check_generated),
        ("ship", cmd_ship),
    ):
        command = sub.add_parser(name)
        command.add_argument("--root", required=True)
        command.add_argument("--result", required=True)
        command.add_argument("--report-txt", required=True)
        command.add_argument("--report-json", required=True)
        command.set_defaults(func=func)
        if name == "fail":
            command.add_argument("--message", required=True)
        if name == "check-generated":
            command.add_argument("--before", required=True)

    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
