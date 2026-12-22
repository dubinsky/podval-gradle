#!/usr/bin/env python3
"""Fail when a uses: line under .github/ is not a local path, a $/ reference, or a 40-character commit SHA."""

from __future__ import annotations

import re
import sys
from pathlib import Path

USES = re.compile(r"^\s*(?:-\s*)?uses:\s*(.+?)\s*$")
SHA = re.compile(r"^[^@\s]+@[0-9a-f]{40}$")
YAML_SUFFIXES = {".yml", ".yaml"}


def github_root(start: Path | None = None) -> Path:
    here = (start or Path(__file__)).resolve()
    for candidate in [here, *here.parents]:
        github = candidate / ".github"
        if github.is_dir():
            return github
        if candidate.name == ".github" and candidate.is_dir():
            return candidate
    raise FileNotFoundError("no .github directory above " + str(here))


def strip_comment(value: str) -> str:
    if value[:1] in {"'", '"'}:
        quote = value[0]
        end = value.find(quote, 1)
        if end != -1:
            return value[1:end]
    return value.split(" #", 1)[0].strip()


def unpinned(github: Path) -> list[str]:
    problems: list[str] = []
    for path in sorted(github.rglob("*")):
        if not path.is_file() or path.suffix not in YAML_SUFFIXES:
            continue
        relative = path.relative_to(github.parent).as_posix()
        for number, raw in enumerate(path.read_text(encoding="utf-8").splitlines(), start=1):
            stripped = raw.lstrip()
            if not stripped or stripped.startswith("#"):
                continue
            match = USES.match(raw)
            if match is None:
                continue
            value = strip_comment(match.group(1))
            if value.startswith("./") or value.startswith("$/"):
                continue
            if SHA.match(value) is None:
                problems.append(f"{relative}:{number}: {value}")
    return problems


def main(argv: list[str] | None = None) -> int:
    args = sys.argv[1:] if argv is None else argv
    github = Path(args[0]).resolve() if args else github_root()
    problems = unpinned(github)
    if problems:
        sys.stderr.write("uses: is not a local path, a $/ self-repository reference, or a 40-character commit SHA:\n")
        for problem in problems:
            sys.stderr.write(f"  {problem}\n")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
