"""Parse .podval/composites.yml and plan composite checkouts.

The Action sequences actions/checkout.
The plugin parser is CompositesManifest.java.
src/test/resources/composites-manifest keeps the two parsers in lockstep.
"""

from __future__ import annotations

import json
import os
import re
import subprocess
import sys
import unicodedata
from dataclasses import asdict, dataclass, field


_NAME = re.compile(r"[A-Za-z0-9._-]+")
_KEY = re.compile(r"[A-Za-z][A-Za-z0-9_-]*")
_SHA = re.compile(r"[0-9a-fA-F]{40}")
_PROPERTY = re.compile(r"[A-Za-z][A-Za-z0-9]*Dir")
TOP_KEYS = ("repo", "self", "includes")
INCLUDE_KEYS = ("repo", "path", "property")
CHECKOUT_CAP = 8
STATE_NAME = "podval-composite-checkout.json"


class ParseError(Exception):
    pass


class RemoteError(Exception):
    def __init__(self, code: int):
        super().__init__(f"exit code {code}")
        self.code = code


class WalkError(Exception):
    def __init__(self, message: str, checkouts: list[Checkout] | None = None):
        super().__init__(message)
        self.checkouts = list(checkouts or [])


@dataclass
class Include:
    repo: str
    path: str
    property: str


@dataclass
class Manifest:
    repo: str
    self_path: str
    includes: list[Include]


@dataclass
class Checkout:
    repo: str
    sha: str
    path: str
    ref: str


@dataclass
class Edge:
    repo: str
    path: str
    declared_sha: str
    declared_by: str


@dataclass
class Pending:
    repo: str
    sha: str
    path: str
    branch: str
    declared_sha: str
    declared_by: str


@dataclass(frozen=True)
class PreflightState:
    mode: str
    join_key: str
    primary_repo: str
    primary_sha: str
    primary_ref: str
    canonical_repo: str


@dataclass
class State:
    mode: str
    join_key: str
    self_path: str
    visited: dict[str, dict[str, str]] = field(default_factory=dict)
    queue: list[Edge] = field(default_factory=list)
    checkouts: list[Checkout] = field(default_factory=list)
    joined: list[str] = field(default_factory=list)
    pending: Pending | None = None
    done: bool = False
    checkout_count: int = 0
    paths: dict[str, str] = field(default_factory=dict)


@dataclass
class Plan:
    mode: str
    join_key: str
    checkouts: list[Checkout]
    joined: list[str]


def _java_whitespace(char: str) -> bool:
    # Match java.lang.Character.isWhitespace: NEL and no-break spaces stay data.
    if char in "\t\n\u000b\f\r\u001c\u001d\u001e\u001f":
        return True
    if char in "\u00a0\u2007\u202f":
        return False
    return unicodedata.category(char) in ("Zs", "Zl", "Zp")


def _is_blank(text: str) -> bool:
    return all(_java_whitespace(char) for char in text)


def _strip_leading(text: str) -> str:
    index = 0
    while index < len(text) and _java_whitespace(text[index]):
        index += 1
    return text[index:]


def _strip_trailing(text: str) -> str:
    index = len(text)
    while index > 0 and _java_whitespace(text[index - 1]):
        index -= 1
    return text[:index]


def _strip(text: str) -> str:
    return _strip_trailing(_strip_leading(text))


def _split_lines(text: str) -> list[str]:
    # Line breaks are CR, LF, and CRLF. str.splitlines() also splits on VT, FF,
    # NEL, U+2028, and U+2029, which this grammar does not treat as line breaks.
    if text == "":
        return []
    normalized = text.replace("\r\n", "\n").replace("\r", "\n")
    trailing_break = normalized.endswith("\n")
    parts = normalized.split("\n")
    if trailing_break:
        return parts[:-1]
    return parts


def parse_manifest(text: str) -> Manifest:
    if text.startswith("\ufeff"):
        raise ParseError("BOM is not allowed")
    scalars: dict[str, str] = {}
    includes: list[dict[str, str]] = []
    current: dict[str, str] | None = None
    saw_includes = False
    block_includes = False
    includes_closed = False

    def finish_item() -> None:
        nonlocal current
        if current is None:
            return
        for key in current:
            if key not in INCLUDE_KEYS:
                raise ParseError(f"unknown key: {key}")
        if "repo" not in current or "path" not in current:
            raise ParseError("include is missing repo or path")
        if "property" not in current:
            raise ParseError("include is missing property")
        includes.append(current)
        current = None

    for lineno, raw in enumerate(_split_lines(text), 1):
        if "\t" in raw:
            raise ParseError(f"line {lineno}: tabs are not allowed")
        stripped = _strip_leading(raw)
        if _is_blank(raw) or stripped.startswith("#"):
            continue
        indent = len(raw) - len(stripped)
        content = raw[indent:]
        if content in ("---", "...") or content.startswith("--- ") or content.startswith("..."):
            raise ParseError(f"line {lineno}: multiple documents are not supported")
        if indent not in (0, 2, 4):
            raise ParseError(f"line {lineno}: expected two-space indent")
        if indent == 0:
            finish_item()
            key, value = _split_key(content, lineno)
            if key in scalars or (key == "includes" and saw_includes):
                raise ParseError(f"duplicate key: {key}")
            if key == "includes":
                saw_includes = True
                if value is None:
                    block_includes = True
                    includes_closed = False
                elif value == "[]":
                    block_includes = False
                    includes_closed = True
                else:
                    raise ParseError(f"flow collection is not allowed: {value}")
            else:
                if value is None:
                    raise ParseError(f"line {lineno}: missing value")
                _reject_scalar(value, lineno)
                if key not in TOP_KEYS:
                    raise ParseError(f"unknown key: {key}")
                scalars[key] = value
        elif indent == 2:
            if not saw_includes or includes_closed or not block_includes:
                raise ParseError(f"line {lineno}: unexpected list item")
            if not content.startswith("- "):
                raise ParseError(f"line {lineno}: expected a list item")
            finish_item()
            key, value = _split_key(content[2:], lineno)
            if value is None:
                raise ParseError(f"line {lineno}: missing value")
            _reject_scalar(value, lineno)
            current = {key: value}
        else:
            if current is None:
                raise ParseError(f"line {lineno}: unexpected indent")
            key, value = _split_key(content, lineno)
            if key in current:
                raise ParseError(f"duplicate key: {key}")
            if value is None:
                raise ParseError(f"line {lineno}: missing value")
            _reject_scalar(value, lineno)
            current[key] = value
    finish_item()
    if "repo" not in scalars:
        raise ParseError("missing key: repo")
    if "self" not in scalars:
        raise ParseError("missing key: self")
    if not saw_includes:
        raise ParseError("missing key: includes")
    if block_includes and not includes:
        raise ParseError("includes: [] is the only empty list")
    return _validate_manifest(scalars["repo"], scalars["self"], includes)


def _split_key(content: str, lineno: int) -> tuple[str, str | None]:
    if ":" not in content:
        raise ParseError(f"line {lineno}: expected key")
    key, rest = content.split(":", 1)
    if not _KEY.fullmatch(key):
        raise ParseError(f"line {lineno}: invalid key")
    if rest == "":
        return key, None
    if not rest.startswith(" "):
        raise ParseError(f"line {lineno}: expected a space after the colon")
    value = _strip_comment(_strip(rest))
    if value == "":
        return key, None
    return key, value


def _strip_comment(value: str) -> str:
    if " #" in value:
        value = _strip_trailing(value.split(" #", 1)[0])
    return value


def _reject_scalar(value: str, lineno: int) -> None:
    if value[0] in "|>!&*'\"@%`":
        raise ParseError(f"line {lineno}: plain scalars only")
    if "&" in value or "*" in value:
        raise ParseError(f"line {lineno}: anchors are not supported")
    if any(char in value for char in "{}[]"):
        raise ParseError(f"line {lineno}: flow collection is not allowed")


def _validate_manifest(repo: str, self_path: str, includes: list[dict[str, str]]) -> Manifest:
    _validate_repo(repo)
    _validate_path(self_path)
    seen_repos: set[str] = set()
    seen_paths: set[str] = set()
    seen_properties: set[str] = set()
    parsed: list[Include] = []
    for item in includes:
        include_repo = item["repo"]
        include_path = item["path"]
        include_property = item["property"]
        _validate_repo(include_repo)
        _validate_path(include_path)
        if len(include_property) > 64 or not _PROPERTY.fullmatch(include_property):
            raise ParseError(f"invalid property: {include_property}")
        if include_repo == repo:
            raise ParseError(f"includes repo equals repo: {include_repo}")
        if include_path == self_path:
            raise ParseError(f"includes path equals self: {include_path}")
        if include_repo in seen_repos:
            raise ParseError(f"duplicate repo: {include_repo}")
        if include_path in seen_paths:
            raise ParseError(f"duplicate path: {include_path}")
        if include_property in seen_properties:
            raise ParseError(f"duplicate property: {include_property}")
        seen_repos.add(include_repo)
        seen_paths.add(include_path)
        seen_properties.add(include_property)
        parsed.append(Include(include_repo, include_path, include_property))
    return Manifest(repo, self_path, parsed)


def _segment(part: str) -> bool:
    return part not in ("", ".", "..") and _NAME.fullmatch(part) is not None


def _validate_repo(repo: str) -> None:
    parts = repo.split("/")
    if len(parts) != 2 or not _segment(parts[0]) or not _segment(parts[1]):
        raise ParseError(f"invalid repo: {repo}")


def _validate_path(path: str) -> None:
    parts = path.split("/")
    if len(parts) != 2 or not _segment(parts[0]) or not _segment(parts[1]):
        raise ParseError(f"invalid path: {path}")


def relative_path(self_path: str, include_path: str) -> str:
    self_group, _ = self_path.split("/", 1)
    include_group, include_name = include_path.split("/", 1)
    if self_group == include_group:
        return f"../{include_name}"
    return f"../../{include_path}"


def remote_failure(repo: str, branch: str, code: int) -> str:
    return (
        f"ls-remote https://github.com/{repo}.git refs/heads/{branch} "
        f"failed with exit code {code}"
    )


def git_ls_remote(repo: str, branch: str) -> str | None:
    remote = f"https://github.com/{repo}.git"
    ref = f"refs/heads/{branch}"
    env = os.environ.copy()
    env.pop("GIT_ASKPASS", None)
    # Do not hang the job if a helper would have prompted.
    env["GIT_TERMINAL_PROMPT"] = "0"
    proc = subprocess.run(
        ["git", "-c", "credential.helper=", "-c", "http.extraheader=", "ls-remote", remote, ref],
        capture_output=True,
        text=True,
        env=env,
        stdin=subprocess.DEVNULL,
        check=False,
    )
    if proc.returncode != 0:
        raise RemoteError(proc.returncode)
    lines = [line for line in proc.stdout.splitlines() if line.strip()]
    if not lines:
        return None
    if len(lines) > 1:
        raise WalkError(f"ls-remote {remote} {ref} returned more than one line")
    sha = lines[0].split()[0]
    if not _SHA.fullmatch(sha):
        raise WalkError(f"ls-remote {remote} {ref} returned an invalid SHA")
    return sha


def effective_mode(mode: str, join_key: str, default_branch: str) -> str:
    if mode not in ("auto", "pins", "branch", "weekly"):
        raise WalkError(f"unknown mode: {mode}")
    if mode == "weekly":
        return "weekly"
    if mode == "pins":
        return "pins"
    # master, and the default branch, are not join keys.
    # An empty join key is not equal to an empty default branch.
    # auto on those refs is the source graph, not pins.
    if join_key and (join_key == "master" or join_key == default_branch):
        return "source"
    return "branch"


def resolve_primary_sha(
    *,
    mode: str,
    primary_repo: str,
    triggering_repo: str | None,
    ref: str,
    github_sha: str | None,
    github_ref_name: str,
    default_branch: str,
    event_sha: str | None,
    ls_remote,
) -> str:
    ref = (ref or "").strip()
    github_ref_name = github_ref_name or ""
    default_branch = default_branch or ""
    if mode != "weekly":
        if ref:
            if not _SHA.fullmatch(ref):
                raise WalkError("ref must be empty or a commit SHA")
            return ref
        if not event_sha:
            raise WalkError("primary SHA is missing")
        return event_sha
    if primary_repo == triggering_repo:
        # These checks are before any ls-remote, including of dependencies.
        if ref:
            raise WalkError("same-repo weekly primary is github.sha; do not pass ref")
        if not default_branch or github_ref_name != default_branch:
            raise WalkError(
                "same-repo weekly primary is github.sha only because this event is the default branch "
                f"(github.ref_name={github_ref_name}, default_branch={default_branch})"
            )
        if not github_sha:
            raise WalkError("github.sha is missing")
        return github_sha
    if ref not in ("", "master"):
        raise WalkError("weekly primary of another repository is the ls-remote SHA of refs/heads/master")
    return _required_remote(ls_remote, primary_repo, "master")


def primary_ref_label(mode: str, ref: str, primary_repo: str, triggering_repo: str | None) -> str:
    ref = (ref or "").strip()
    if mode == "weekly" and primary_repo != triggering_repo:
        # That SHA is ls-remote of refs/heads/master, not the event SHA.
        return "master"
    if ref and _SHA.fullmatch(ref):
        return "sha"
    return "event"


def _lookup(ls_remote, repo: str, branch: str) -> str | None:
    try:
        return ls_remote(repo, branch)
    except RemoteError as exc:
        raise WalkError(remote_failure(repo, branch, exc.code)) from exc


def _required_remote(ls_remote, repo: str, branch: str) -> str:
    sha = _lookup(ls_remote, repo, branch)
    if sha is None:
        raise WalkError(f"{repo} has no refs/heads/master")
    return sha


def _missing(repo: str, branch: str, sha: str) -> str:
    return f"checked out {repo} at {branch} {sha} but .podval/composites.yml is missing"


def init_state(
    manifest: Manifest,
    primary_sha: str,
    mode: str,
    join_key: str,
    primary_ref: str = "event",
) -> State:
    state = State(mode=mode, join_key=join_key, self_path=manifest.self_path, checkout_count=1)
    state.visited[manifest.repo] = {"path": manifest.self_path, "sha": primary_sha}
    state.paths[manifest.self_path] = manifest.repo
    state.checkouts.append(Checkout(manifest.repo, primary_sha, manifest.self_path, primary_ref))
    for include in manifest.includes:
        state.queue.append(Edge(include.repo, include.path, primary_sha, manifest.repo))
    return state


def advance(state: State, load, ls_remote, cap: int | None = None, schedule: bool = True) -> Checkout | None:
    if state.done:
        return None
    if state.pending is not None:
        pending = state.pending
        state.pending = None
        text = load(pending.repo, pending.path)
        if text is None:
            raise WalkError(_missing(pending.repo, pending.branch, pending.sha), state.checkouts)
        manifest = parse_manifest(text)
        if manifest.repo != pending.repo:
            raise WalkError(
                f"manifest repo {manifest.repo} does not match {pending.repo}",
                state.checkouts,
            )
        if manifest.self_path != pending.path:
            raise WalkError(
                "self/path mismatch for "
                f"{pending.repo}: {pending.declared_by} .podval/composites.yml "
                f"path {pending.path} at {pending.declared_sha} vs "
                f"{pending.repo} .podval/composites.yml self {manifest.self_path} at {pending.sha}",
                state.checkouts,
            )
        for include in manifest.includes:
            state.queue.append(Edge(include.repo, include.path, pending.sha, pending.repo))
    while state.queue:
        edge = state.queue.pop(0)
        if edge.repo in state.visited:
            visited = state.visited[edge.repo]
            if visited["path"] != edge.path:
                raise WalkError(
                    f"path conflict for {edge.repo}: {visited['path']} at {visited['sha']} "
                    f"vs {edge.path} at {edge.declared_sha}",
                    state.checkouts,
                )
            continue
        owner = state.paths.get(edge.path)
        if owner is not None and owner != edge.repo:
            visited = state.visited[owner]
            raise WalkError(
                "path conflict: "
                f"{owner} {visited['path']} at {visited['sha']} vs "
                f"{edge.repo} {edge.path} at {edge.declared_sha}",
                state.checkouts,
            )
        if state.mode == "pins":
            continue
        # source and weekly always resolve refs/heads/master, never the join key.
        # A default branch named trunk must not be looked up.
        if state.mode in ("source", "weekly"):
            branch = "master"
        else:
            branch = state.join_key
        try:
            sha = _lookup(ls_remote, edge.repo, branch)
        except WalkError as exc:
            raise WalkError(str(exc), state.checkouts) from exc
        if sha is None and state.mode == "branch":
            # None is an absent ref. RemoteError already failed the walk.
            try:
                sha = _lookup(ls_remote, edge.repo, "master")
            except WalkError as exc:
                raise WalkError(str(exc), state.checkouts) from exc
            branch = "master"
        if sha is None:
            raise WalkError(f"{edge.repo} has no refs/heads/master", state.checkouts)
        if not schedule or (cap is not None and state.checkout_count >= cap):
            raise WalkError("refusing a 9th repository checkout", state.checkouts)
        state.checkout_count += 1
        state.visited[edge.repo] = {"path": edge.path, "sha": sha}
        state.paths[edge.path] = edge.repo
        checkout = Checkout(edge.repo, sha, edge.path, branch)
        state.checkouts.append(checkout)
        # Master, including a fallback, is not a join.
        if branch != "master":
            state.joined.append(edge.repo)
        state.pending = Pending(edge.repo, sha, edge.path, branch, edge.declared_sha, edge.declared_by)
        return checkout
    state.done = True
    return None


def check_primary_manifest(
    manifest_repo: str,
    fetch_repo: str,
    canonical_repo: str = "",
) -> None:
    if manifest_repo == fetch_repo:
        return
    if canonical_repo and manifest_repo == canonical_repo:
        return
    if canonical_repo and canonical_repo != fetch_repo:
        raise WalkError(
            f"manifest repo {manifest_repo} does not match {fetch_repo} or {canonical_repo}"
        )
    raise WalkError(f"manifest repo {manifest_repo} does not match {fetch_repo}")


def walk(
    *,
    primary_repo: str,
    manifests: dict[str, str | None],
    ls_remote,
    mode: str,
    primary_sha: str | None = None,
    join_key: str = "",
    default_branch: str = "",
    triggering_repo: str | None = None,
    ref: str = "",
    github_sha: str | None = None,
    github_ref_name: str = "",
) -> Plan:
    join_key = join_key or ""
    default_branch = default_branch or ""
    resolved = effective_mode(mode, "master" if mode == "weekly" else join_key, default_branch)
    if resolved == "branch" and not join_key:
        raise WalkError("join key is empty")
    shown_join = "master" if resolved == "weekly" else join_key
    sha = resolve_primary_sha(
        mode=resolved,
        primary_repo=primary_repo,
        triggering_repo=triggering_repo,
        ref=ref,
        github_sha=github_sha,
        github_ref_name=github_ref_name,
        default_branch=default_branch,
        event_sha=primary_sha,
        ls_remote=ls_remote,
    )
    label = primary_ref_label(resolved, ref, primary_repo, triggering_repo)
    text = manifests.get(primary_repo)
    if text is None:
        raise WalkError(_missing(primary_repo, shown_join or "primary", sha))
    manifest = parse_manifest(text)
    check_primary_manifest(manifest.repo, primary_repo)
    state = init_state(
        manifest,
        sha,
        resolved,
        shown_join if resolved == "weekly" else join_key,
        label,
    )

    def load(repo: str, _path: str) -> str | None:
        if repo not in manifests:
            return None
        return manifests[repo]

    while not state.done:
        advance(state, load, ls_remote)
    return Plan(resolved, shown_join, state.checkouts, state.joined)


def assert_within_workspace(workspace: str, rel: str) -> None:
    if not rel or os.path.isabs(rel) or rel.startswith(("/", "\\")) or "\\" in rel:
        raise WalkError(f"path escapes the workspace: {rel}")
    root = os.path.realpath(workspace)
    target = os.path.realpath(os.path.join(root, rel))
    if os.path.commonpath([root, target]) != root:
        raise WalkError(f"path escapes the workspace: {rel}")


def _join_key(mode_input: str, event: str, branch_input: str, head_ref: str, ref_name: str) -> str:
    event_key = head_ref if event == "pull_request" else ref_name
    if mode_input == "weekly":
        return "master"
    if mode_input == "pins":
        return event_key or ""
    return branch_input or event_key or ""


def preflight(env: dict[str, str], ls_remote=git_ls_remote) -> PreflightState:
    workspace = env.get("GITHUB_WORKSPACE") or ""
    if not workspace:
        raise WalkError("GITHUB_WORKSPACE is missing")
    # Before any git command, including a same-repo weekly ls-remote that must not run.
    if os.path.lexists(os.path.join(workspace, ".git")):
        raise WalkError(f"{workspace}/.git exists")
    event = env.get("GITHUB_EVENT_NAME") or ""
    mode_input = (env.get("INPUT_MODE") or "auto").strip()
    repository_input = (env.get("INPUT_REPOSITORY") or "").strip()
    ref = env.get("INPUT_REF") or ""
    branch_input = (env.get("INPUT_BRANCH") or "").strip()
    default_branch = env.get("DEFAULT_BRANCH") or ""
    github_repository = (env.get("GITHUB_REPOSITORY") or "").strip()
    github_sha = env.get("GITHUB_SHA") or ""
    github_ref_name = env.get("GITHUB_REF_NAME") or ""
    head_ref = env.get("GITHUB_HEAD_REF") or ""
    pr_head_sha = env.get("PR_HEAD_SHA") or ""
    pr_head_repo = (env.get("PR_HEAD_REPO") or "").strip()
    if event == "pull_request":
        if not pr_head_repo:
            raise WalkError("pull_request head repository is missing")
        if not pr_head_sha:
            raise WalkError("pull_request head sha is missing")
        primary_repo = pr_head_repo
        event_sha = pr_head_sha
    else:
        primary_repo = repository_input or github_repository
        event_sha = github_sha
        if not primary_repo:
            raise WalkError("primary repository is missing")
    head_fork = (env.get("PR_HEAD_FORK") or "").strip()
    canonical_repo = ""
    if (
        event == "pull_request"
        and head_fork == "true"
        and github_repository
        and primary_repo != github_repository
    ):
        canonical_repo = github_repository
    join_key = _join_key(mode_input, event, branch_input, head_ref, github_ref_name)
    resolved = effective_mode(mode_input, join_key, default_branch)
    if resolved == "branch" and not join_key:
        raise WalkError("join key is empty")
    sha = resolve_primary_sha(
        mode=resolved,
        primary_repo=primary_repo,
        triggering_repo=github_repository,
        ref=ref,
        github_sha=github_sha,
        github_ref_name=github_ref_name,
        default_branch=default_branch,
        event_sha=event_sha,
        ls_remote=ls_remote,
    )
    shown_join = "master" if resolved == "weekly" else join_key
    return PreflightState(
        mode=resolved,
        join_key=shown_join,
        primary_repo=primary_repo,
        primary_sha=sha,
        primary_ref=primary_ref_label(resolved, ref, primary_repo, github_repository),
        canonical_repo=canonical_repo,
    )


def _state_file() -> str:
    root = os.environ.get("RUNNER_TEMP")
    if not root:
        raise WalkError("RUNNER_TEMP is not set")
    return os.path.join(root, STATE_NAME)


def _write_state(payload: dict) -> None:
    path = _state_file()
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(payload, handle)


def _read_state() -> dict:
    path = _state_file()
    if not os.path.isfile(path):
        raise WalkError("walk state is missing")
    with open(path, encoding="utf-8") as handle:
        return json.load(handle)


def _dump_preflight_state(state: PreflightState) -> dict:
    payload = asdict(state)
    payload["phase"] = "preflight"
    return payload


def _load_preflight_state(payload: dict) -> PreflightState:
    if payload.get("phase") != "preflight":
        raise WalkError("walk state is missing")
    return PreflightState(
        mode=payload["mode"],
        join_key=payload["join_key"],
        primary_repo=payload["primary_repo"],
        primary_sha=payload["primary_sha"],
        primary_ref=payload["primary_ref"],
        canonical_repo=(payload.get("canonical_repo") or "").strip(),
    )


def _dump_state(state: State) -> dict:
    payload = asdict(state)
    payload["phase"] = "walk"
    return payload


def _load_walk_state(payload: dict) -> State:
    if payload.get("phase") != "walk":
        raise WalkError("walk state is missing")
    pending = payload.get("pending")
    return State(
        mode=payload["mode"],
        join_key=payload["join_key"],
        self_path=payload["self_path"],
        visited=payload["visited"],
        queue=[Edge(**item) for item in payload["queue"]],
        checkouts=[Checkout(**item) for item in payload["checkouts"]],
        joined=list(payload["joined"]),
        pending=Pending(**pending) if pending else None,
        done=payload["done"],
        checkout_count=payload["checkout_count"],
        paths=dict(payload.get("paths") or {}),
    )


def write_github_output(name: str, value: str, path: str) -> None:
    with open(path, "a", encoding="utf-8") as handle:
        if name == "checked-out" or "\n" in value:
            handle.write(f"{name}<<EOF\n")
            handle.write(value)
            if value and not value.endswith("\n"):
                handle.write("\n")
            handle.write("EOF\n")
        else:
            handle.write(f"{name}={value}\n")


def _output(name: str, value: str) -> None:
    path = os.environ.get("GITHUB_OUTPUT")
    if not path:
        raise WalkError("GITHUB_OUTPUT is not set")
    write_github_output(name, value, path)


def _summary(text: str) -> None:
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    if not path:
        return
    with open(path, "a", encoding="utf-8") as handle:
        handle.write(text)
        if not text.endswith("\n"):
            handle.write("\n")


def _checked_out_text(checkouts: list[Checkout]) -> str:
    return "\n".join(f"{item.repo}\t{item.sha}\t{item.path}\t{item.ref}" for item in checkouts)


def _publish(state: State) -> None:
    checked_out = _checked_out_text(state.checkouts)
    _output("working-directory", state.self_path)
    _output("mode", state.mode)
    _output("joined", "\n".join(state.joined))
    _output("checked-out", checked_out)
    _summary(
        f"mode: {state.mode}\njoin key: {state.join_key}\nchecked-out:\n{checked_out}\n"
        "The reproduction key is this SHA set, not the consumer SHA alone.\n"
    )


def _workspace_manifest(_repo: str, repo_path: str) -> str | None:
    workspace = os.environ["GITHUB_WORKSPACE"]
    assert_within_workspace(workspace, repo_path)
    manifest_path = os.path.join(workspace, repo_path, ".podval", "composites.yml")
    root = os.path.realpath(workspace)
    target = os.path.realpath(manifest_path)
    if os.path.commonpath([root, target]) != root:
        raise WalkError(f"path escapes the workspace: {repo_path}")
    if not os.path.isfile(manifest_path):
        return None
    with open(manifest_path, encoding="utf-8") as handle:
        return handle.read()


def _cmd_preflight() -> None:
    partial = preflight(dict(os.environ))
    _write_state(_dump_preflight_state(partial))
    _output("primary-repository", partial.primary_repo)
    _output("primary-sha", partial.primary_sha)


def _cmd_read_primary() -> None:
    partial = _load_preflight_state(_read_state())
    workspace = os.environ["GITHUB_WORKSPACE"]
    scratch = os.path.join(workspace, ".podval-scratch", ".podval", "composites.yml")
    if not os.path.isfile(scratch):
        raise WalkError(
            _missing(partial.primary_repo, partial.join_key or "primary", partial.primary_sha)
        )
    with open(scratch, encoding="utf-8") as handle:
        manifest = parse_manifest(handle.read())
    check_primary_manifest(
        manifest.repo,
        partial.primary_repo,
        partial.canonical_repo,
    )
    assert_within_workspace(workspace, manifest.self_path)
    state = init_state(
        manifest,
        partial.primary_sha,
        partial.mode,
        partial.join_key,
        partial.primary_ref,
    )
    _write_state(_dump_state(state))
    _output("self", manifest.self_path)


def _cmd_next() -> None:
    state = _load_walk_state(_read_state())
    checkout = advance(state, _workspace_manifest, git_ls_remote, cap=CHECKOUT_CAP)
    _write_state(_dump_state(state))
    if checkout is None:
        _output("continue", "false")
        return
    assert_within_workspace(os.environ["GITHUB_WORKSPACE"], checkout.path)
    _output("continue", "true")
    _output("repository", checkout.repo)
    _output("sha", checkout.sha)
    _output("path", checkout.path)


def _cmd_finish() -> None:
    state = _load_walk_state(_read_state())
    # The last checkout's manifest is read here. A further repository would be a 9th slot.
    advance(state, _workspace_manifest, git_ls_remote, cap=CHECKOUT_CAP, schedule=False)
    _write_state(_dump_state(state))
    _publish(state)


def _cmd_cleanup() -> None:
    root = os.environ.get("RUNNER_TEMP")
    if not root:
        return
    path = os.path.join(root, STATE_NAME)
    if os.path.isfile(path):
        os.remove(path)


def _cmd_edges(paths: list[str]) -> None:
    parsed: list[tuple[str, Manifest]] = []
    for path in paths:
        try:
            with open(path, encoding="utf-8") as handle:
                manifest = parse_manifest(handle.read())
        except ParseError as exc:
            print(f"{path}: {exc}", file=sys.stderr)
            sys.exit(1)
        except OSError as exc:
            print(f"{path}: {exc.strerror}", file=sys.stderr)
            sys.exit(1)
        parsed.append((path, manifest))
    for path, manifest in parsed:
        print(f"M\t{path}\t{manifest.repo}\t{manifest.self_path}")
        for include in manifest.includes:
            rel = relative_path(manifest.self_path, include.path)
            print(f"E\t{path}\t{include.repo}\t{include.path}\t{include.property}\t{rel}")


def _fail(message: str) -> None:
    print(message, file=sys.stderr)
    _summary(message)
    sys.exit(1)


def main(argv: list[str]) -> None:
    usage = "usage: composites.py preflight|read-primary|next|finish|cleanup|edges"
    if len(argv) < 2:
        _fail(usage)
    command = argv[1]
    if command == "edges":
        if len(argv) < 3:
            print(usage, file=sys.stderr)
            sys.exit(1)
        _cmd_edges(argv[2:])
        return
    if len(argv) != 2:
        _fail(usage)
    commands = {
        "preflight": _cmd_preflight,
        "read-primary": _cmd_read_primary,
        "next": _cmd_next,
        "finish": _cmd_finish,
        "cleanup": _cmd_cleanup,
    }
    if command not in commands:
        _fail(f"unknown command: {command}")
    try:
        commands[command]()
    except (WalkError, ParseError) as exc:
        _fail(str(exc))


if __name__ == "__main__":
    main(sys.argv)
