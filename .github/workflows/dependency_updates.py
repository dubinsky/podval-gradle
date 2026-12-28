"""Edit dependency versions from report.json and plan the one weekly pull request.

The workflow runs Gradle. This module does not.
"""

import argparse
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
BOT_NAME = "github-actions[bot]"
BOT_EMAIL = "41898282+github-actions[bot]@users.noreply.github.com"
HOOK_PATH = Path(".podval") / "dependency-updates"
GRADLE_FILES = {"build.gradle", "settings.gradle", "configure.gradle"}
WRAPPER_PATHS = {
    "gradle/wrapper/gradle-wrapper.properties",
    "gradle/wrapper/gradle-wrapper.jar",
    "gradlew",
    "gradlew.bat",
}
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
ASSIGN_RE = re.compile(
    r"(?:final\s+)?(?:String|def)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(['\"])([^'\"]*)\2"
)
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


@dataclass
class Pending:
    index: int
    group: str
    name: str
    current: str
    chosen: str
    literals: list
    variables: list


@dataclass(frozen=True)
class HookResult:
    applied: list
    not_applied: list
    allowed_paths: list[str]
    pr_notes: list[str]
    extra_applied: list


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
    repository: str
    applied: list
    not_applied: list
    allowed_paths: list
    pr_notes: list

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
            "repository": self.repository,
            "applied": self.applied,
            "not_applied": self.not_applied,
            "allowed_paths": self.allowed_paths,
            "pr_notes": self.pr_notes,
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
    current_section["count"] = len(dependencies)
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


def iter_gradle_files(root: Path) -> list[Path]:
    found = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [name for name in dirnames if name not in SKIP_DIRS]
        for name in filenames:
            if name in GRADLE_FILES:
                found.append(Path(dirpath) / name)
    return found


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

    def empty(outcome: str, applied=None, not_applied=None, allowed_paths=None, pr_notes=None):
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
            repository=repository,
            applied=applied or [],
            not_applied=not_applied or [],
            allowed_paths=allowed_paths or [],
            pr_notes=pr_notes or [],
        )

    if count == 0 and not gradle_update:
        return empty("clean")

    gradle_paths = iter_gradle_files(root)
    gradle_text = {}
    gradle_mask = {}
    for path in gradle_paths:
        text = path.read_text(encoding="utf-8")
        gradle_text[path] = text
        gradle_mask[path] = mask_comments(text)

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
        pendings.append(
            Pending(
                index=index,
                group=group,
                name=name,
                current=current_version,
                chosen=picked,
                literals=literals,
                variables=variables,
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

    edits = defaultdict(list)
    changed_vars = {}
    applied_rows = []
    for pending in pendings:
        ok_vars = [key for key in pending.variables if key not in disagree]
        bad_vars = [key for key in pending.variables if key in disagree]
        if not pending.literals and not ok_vars:
            reason = "variable targets disagree" if bad_vars else "not on one line"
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

    for path, spans in edits.items():
        updated = _apply_spans(gradle_text[path], spans)
        if updated == gradle_text[path]:
            continue
        path.write_text(updated, encoding="utf-8")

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


def _unquote_porcelain(path: str) -> str:
    if path.startswith('"') and path.endswith('"'):
        return path[1:-1].replace('\\"', '"')
    return path


def parse_porcelain(text: str) -> list[tuple[str, str]]:
    entries = []
    for line in text.splitlines():
        if len(line) < 4:
            continue
        code = line[:2]
        body = line[3:]
        if " -> " in body:
            body = body.split(" -> ", 1)[1]
        entries.append((code, _unquote_porcelain(body)))
    return entries


def safe_relative_path(path: str) -> str | None:
    norm = path.replace("\\", "/")
    if not norm or norm.startswith("/") or ".." in norm.split("/"):
        return None
    return norm


def path_allowed(path: str, allowed_paths: list[str]) -> bool:
    norm = safe_relative_path(path)
    if norm is None:
        return False
    base = norm.rsplit("/", 1)[-1]
    if base in GRADLE_FILES or norm == "CHANGELOG.md" or norm in WRAPPER_PATHS:
        return True
    return norm in allowed_paths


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
    notes = [note for note in (result.get("pr_notes") or []) if isinstance(note, str) and note]
    if notes:
        lines.append("Notes")
        lines.append("")
        for note in notes:
            lines.append(f"- {note}")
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
        [
            "gh",
            "issue",
            "list",
            "--state",
            "open",
            "--search",
            f'in:title "{ISSUE_TITLE}"',
            "--limit",
            "50",
            "--json",
            "number,title",
        ],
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


def _load_result(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def _row_key(row: dict) -> tuple[str, str, str]:
    return (_text(row.get("group")), _text(row.get("name")), _text(row.get("current")))


def _chosen_for(report: dict, group: str, name: str, current: str) -> str | None:
    for row in (report.get("outdated") or {}).get("dependencies") or []:
        if (
            _text(row.get("group")) == group
            and _text(row.get("name")) == name
            and _text(row.get("version")) == current
        ):
            return chosen(row)
    return None


def validate_hook_output(payload: dict, generic: EditResult | dict, report: dict) -> HookResult:
    if not isinstance(payload, dict):
        raise RuntimeError("caller hook output is not an object")
    generic_not_applied = generic.not_applied if isinstance(generic, EditResult) else (generic.get("not_applied") or [])
    generic_applied = generic.applied if isinstance(generic, EditResult) else (generic.get("applied") or [])
    leftovers = {_row_key(row): row for row in generic_not_applied}
    applied_keys = {_row_key(row) for row in generic_applied}
    report_coordinates = {
        (_text(row.get("group")), _text(row.get("name")))
        for row in (report.get("outdated") or {}).get("dependencies") or []
    }
    applied = []
    seen = set()
    for row in payload.get("applied") or []:
        if not isinstance(row, dict):
            raise RuntimeError("caller hook applied row is not an object")
        key = _row_key(row)
        chosen_version = _text(row.get("chosen"))
        if key in seen:
            raise RuntimeError("caller hook repeated an applied row")
        if key in applied_keys:
            raise RuntimeError("caller hook applied a row the generic editor already applied")
        if key in leftovers:
            expected = _chosen_for(report, key[0], key[1], key[2])
            if not expected or chosen_version != expected:
                raise RuntimeError("caller hook chosen version does not match the report")
        else:
            if (key[0], key[1]) in report_coordinates:
                raise RuntimeError("caller hook extra applied row names a coordinate the report already listed")
            if not key[0] or not key[1] or not key[2] or not chosen_version:
                raise RuntimeError("caller hook extra applied row is incomplete")
            if chosen_version == key[2]:
                raise RuntimeError("caller hook extra applied row does not change the version")
        seen.add(key)
        applied.append(
            {
                "group": key[0],
                "name": key[1],
                "current": key[2],
                "chosen": chosen_version,
            }
        )
    remaining = dict(leftovers)
    for key in seen:
        remaining.pop(key, None)
    extra_applied = [row for row in applied if _row_key(row) not in leftovers]
    not_applied = []
    noted = set()
    for row in payload.get("not_applied") or []:
        if not isinstance(row, dict):
            raise RuntimeError("caller hook not_applied row is not an object")
        key = _row_key(row)
        reason = _text(row.get("reason"))
        if key in noted or key not in remaining:
            raise RuntimeError("caller hook not_applied row is not a remaining leftover")
        if not reason:
            raise RuntimeError("caller hook not_applied row has no reason")
        noted.add(key)
        updated = dict(remaining[key])
        updated["reason"] = reason
        remaining[key] = updated
    for row in generic_not_applied:
        key = _row_key(row)
        if key in remaining:
            not_applied.append(remaining[key])
    allowed = []
    for path in payload.get("allowed_paths") or []:
        if not isinstance(path, str):
            raise RuntimeError("caller hook allowed path is not a string")
        norm = safe_relative_path(path)
        if norm is None:
            raise RuntimeError("caller hook allowed path is not a relative path")
        if norm not in allowed:
            allowed.append(norm)
    notes = []
    for note in payload.get("pr_notes") or []:
        if not isinstance(note, str) or not note.strip():
            raise RuntimeError("caller hook pull request note is empty")
        notes.append(note)
    return HookResult(
        applied=applied,
        not_applied=not_applied,
        allowed_paths=allowed,
        pr_notes=notes,
        extra_applied=extra_applied,
    )


def merge_hook_result(generic: EditResult, hook: dict, report: dict) -> EditResult:
    merged = validate_hook_output(hook, generic, report)
    applied = list(generic.applied) + merged.applied
    order = []
    for row in (report.get("outdated") or {}).get("dependencies") or []:
        order.append((_text(row.get("group")), _text(row.get("name")), _text(row.get("version"))))
    rank = {key: index for index, key in enumerate(order)}
    applied.sort(key=lambda row: rank.get(_row_key(row), len(rank)))
    not_applied = list(merged.not_applied)
    not_applied.sort(key=lambda row: rank.get(_row_key(row), len(rank)))
    extra_count = len(merged.extra_applied)
    if generic.outcome == "clean" and not applied and not generic.gradle_to:
        outcome = "clean"
    else:
        outcome = "changes" if applied or generic.gradle_to else "none-applied"
    return EditResult(
        outcome=outcome,
        outdated_count=generic.outdated_count + extra_count,
        pin_version=generic.pin_version,
        gradle_update=generic.gradle_update,
        gradle_failure=generic.gradle_failure,
        gradle_reason=generic.gradle_reason,
        gradle_version=generic.gradle_version,
        gradle_from=generic.gradle_from,
        gradle_to=generic.gradle_to,
        repository=generic.repository,
        applied=applied,
        not_applied=not_applied,
        allowed_paths=merged.allowed_paths,
        pr_notes=merged.pr_notes,
    )


def run_caller_hook(root: Path, report_path: Path, generic_path: Path, out_path: Path) -> dict:
    hook = root / HOOK_PATH
    if not hook.is_file():
        raise RuntimeError("caller hook is missing")
    if not os.access(hook, os.X_OK):
        raise RuntimeError("caller hook is not executable")
    completed = subprocess.run(
        [
            str(hook),
            "--root",
            str(root),
            "--report",
            str(report_path),
            "--generic-result",
            str(generic_path),
            "--out",
            str(out_path),
        ],
        cwd=root,
        text=True,
        capture_output=True,
    )
    if completed.stdout:
        print(completed.stdout, end="" if completed.stdout.endswith("\n") else "\n")
    if completed.stderr:
        print(completed.stderr, end="" if completed.stderr.endswith("\n") else "\n", file=sys.stderr)
    if completed.returncode != 0:
        raise RuntimeError("caller hook rejected: " + _clip(completed.stderr or completed.stdout))
    if not out_path.is_file():
        raise RuntimeError("caller hook wrote no output")
    try:
        payload = json.loads(out_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        raise RuntimeError("caller hook output is not JSON") from exc
    if not isinstance(payload, dict):
        raise RuntimeError("caller hook output is not an object")
    return payload


def cmd_edit(args: argparse.Namespace) -> int:
    report_path = Path(args.report)
    if not report_path.is_file():
        print(f"::error::Missing {report_path}")
        return 1
    report = json.loads(report_path.read_text(encoding="utf-8"))
    root = Path(args.root)
    try:
        restored = restore_settings_plugin(report, root)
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
    result = apply_edits(root, report, args.repository)
    if (root / HOOK_PATH).is_file():
        generic_applied = list(result.applied)
        generic_path = Path(args.result)
        generic_path.write_text(json.dumps(result.as_json(), indent=2) + "\n", encoding="utf-8")
        hook_out = Path(args.result).with_name(Path(args.result).name + ".hook.json")
        try:
            payload = run_caller_hook(root, report_path, generic_path, hook_out)
            result = merge_hook_result(result, payload, report)
        except RuntimeError as exc:
            print(f"::error::{exc}")
            return 1
        for row in result.applied:
            if row not in generic_applied:
                print(f"applied `{row['group']}:{row['name']}` `{row['current']}` → `{row['chosen']}`")
        if result.outcome in ("clean", "none-applied"):
            status = _run(["git", "status", "--porcelain"], root)
            if status.returncode != 0:
                print("::error::git status rejected")
                return 1
            if parse_porcelain(status.stdout):
                print(f"::error::caller hook changed files on a {result.outcome} report")
                return 1
        if len(result.applied) > len(generic_applied):
            add_changelog_bullet(root)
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


def cmd_ship(args: argparse.Namespace) -> int:
    root = Path(args.root)
    result = _load_result(Path(args.result))
    report_text = _load_report_text(Path(args.report_txt), Path(args.report_json))
    allowed_paths = [
        path
        for path in (result.get("allowed_paths") or [])
        if isinstance(path, str) and safe_relative_path(path) is not None
    ]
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
        for _code, path in entries:
            if not path_allowed(path, allowed_paths):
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
            f"gh pr {command[2]} rejected: " + _clip((opened.stderr or "") + (opened.stdout or "")),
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

    for name, func in (
        ("close-clean", cmd_close_clean),
        ("fail", cmd_fail),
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

    args = parser.parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    sys.exit(main())
