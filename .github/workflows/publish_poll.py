"""Poll repo1 or the Plugin Portal until each generated POM is downloadable.

The workflow runs Gradle and curl. Tests call the pure functions and inject both.
"""

import argparse
import os
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from functools import partial
from pathlib import Path
from urllib.parse import urlsplit

# 120 GETs, then stop. 119 sleeps of 60s is 119 minutes. Publish and portal jobs
# time out at 180 so the Gradle publish and POM generation still fit.
# Raise that job timeout before raising ROUNDS.
ROUNDS = 120
SLEEP_SECONDS = 60

HOSTS = {
    "publish": "https://repo1.maven.org/maven2",
    "portal": "https://plugins.gradle.org/m2",
}

# The Plugin Portal serves a marker POM itself (200) but redirects (303) the main artifact POM to
# plugins-artifacts.gradle.org. For a POM it does not have, it redirects to Central instead, and that
# answers 200 when Central has the POM. So a redirect is followed, and a 200 counts only when the final
# URL is on a host of ALLOWED_HOSTS. Central returns 404 for a missing POM.
ALLOWED_HOSTS = {
    "publish": {"repo1.maven.org"},
    "portal": {"plugins.gradle.org", "plugins-artifacts.gradle.org"},
}

CURL_FLAGS = [
    "--silent",
    "--show-error",
    "--output",
    "/dev/null",
    "--write-out",
    "%{http_code} %{url_effective}",
    "--location",
    "--max-redirs",
    "2",
]

FORBIDDEN_TASKS = {
    "publish",
    "publishToMavenLocal",
    "publishPlugins",
    "nmcpZipAggregation",
    "publishAggregationToCentralPortal",
    "nmcpPublishDeployment",
}


class PollFailure(Exception):
    pass


def expected_version(tag: str) -> str:
    if tag.startswith("v"):
        return tag[1:]
    return tag


def publication_tasks(text: str) -> list[str]:
    seen: set[str] = set()
    ordered: list[str] = []
    for raw in text.splitlines():
        line = raw.strip()
        if " " not in line:
            continue
        token, rest = line.split(None, 1)
        if not rest.startswith("- "):
            continue
        if not _is_pom_task(token) or token in seen:
            continue
        seen.add(token)
        ordered.append(token)
    return ordered


def _is_pom_task(token: str) -> bool:
    # Gradle 9 prints a subproject task as project:name. Match the name, pass the token.
    name = token.rsplit(":", 1)[-1]
    return name.startswith("generatePomFileFor") and name.endswith("Publication")


def tasks_gradle_args() -> list[str]:
    return ["tasks", "--all", "--no-configuration-cache", "--console=plain"]


def pom_gradle_args(tasks: list[str]) -> list[str]:
    if not tasks:
        raise PollFailure("no generatePomFileFor*Publication tasks; refusing before any GET")
    refused = [task for task in tasks if task in FORBIDDEN_TASKS or not _is_pom_task(task)]
    if refused:
        raise PollFailure("refusing tasks: " + " ".join(refused))
    return ["--no-configuration-cache", "--console=plain", *tasks]


def curl_command(url: str) -> list[str]:
    return ["curl", *CURL_FLAGS, url]


def classify(action: str, output: str) -> str:
    parts = output.strip().split(None, 1)
    if not parts:
        return "000"
    code = parts[0]
    if code != "200":
        return code
    host = urlsplit(parts[1]).hostname if len(parts) > 1 else None
    if host in ALLOWED_HOSTS[action]:
        return "200"
    return f"200@{host or 'unknown'}"


def curl_status(action: str, url: str) -> str:
    try:
        result = subprocess.run(curl_command(url), check=False, capture_output=True, text=True)
    except OSError:
        return "000"
    return classify(action, result.stdout or "")


def _under_publications(path: Path, root: Path) -> bool:
    parts = path.relative_to(root).parts
    for index in range(len(parts) - 1):
        if parts[index] == "build" and parts[index + 1] == "publications":
            return path.name == "pom-default.xml"
    return False


def find_poms(root: Path) -> list[Path]:
    found = [path for path in root.rglob("pom-default.xml") if _under_publications(path, root)]
    return sorted(found)


def _direct_text(project: ET.Element, name: str) -> str:
    for child in list(project):
        local = child.tag.split("}", 1)[-1]
        if local == name and child.text and child.text.strip():
            return child.text.strip()
    return ""


def read_coordinates(path: Path) -> tuple[str, str, str]:
    try:
        project = ET.parse(path).getroot()
    except ET.ParseError as exc:
        raise PollFailure(f"{path.name} is not a POM") from exc
    return (
        _direct_text(project, "groupId"),
        _direct_text(project, "artifactId"),
        _direct_text(project, "version"),
    )


def maven_url(action: str, group: str, artifact: str, version: str) -> str:
    base = HOSTS[action]
    group_path = group.replace(".", "/")
    return f"{base}/{group_path}/{artifact}/{version}/{artifact}-{version}.pom"


def urls_for(root: Path, action: str, tag: str) -> list[str]:
    if action not in HOSTS:
        raise PollFailure(f"action {action} does not poll")
    version = expected_version(tag)
    poms = find_poms(root)
    if not poms:
        # The checkout directory name is not a Maven group.
        raise PollFailure("no pom-default.xml under build/publications; refusing before any GET")
    urls: list[str] = []
    for path in poms:
        group, artifact, pom_version = read_coordinates(path)
        label = path.relative_to(root).as_posix()
        if not group or not artifact or not pom_version:
            raise PollFailure(
                f"{label} is missing groupId, artifactId, or version; refusing before any GET"
            )
        if pom_version != version:
            raise PollFailure(
                f"{label} version {pom_version} is not tag version {version}; refusing before any GET"
            )
        urls.append(maven_url(action, group, artifact, pom_version))
    return urls


def append_summary(lines: list[str]) -> None:
    raw = os.environ.get("GITHUB_STEP_SUMMARY")
    if not raw:
        return
    with open(raw, "a", encoding="utf-8") as handle:
        handle.write("\n".join(lines))
        handle.write("\n")


def poll_urls(urls: list[str], fetch, sleep, summary=None, log=None) -> None:
    if not urls:
        raise PollFailure("no correct POM URLs; refusing before any GET")
    write = summary or append_summary
    emit = log or (lambda message: print(message, flush=True))
    last: dict[str, str] = {}
    for round_index in range(1, ROUNDS + 1):
        for url in urls:
            last[url] = str(fetch(url)).strip() or "000"
        emit(f"round {round_index} " + " ".join(f"{url} {last[url]}" for url in urls))
        if all(code == "200" for code in last.values()):
            write([f"{url} {last[url]}" for url in urls])
            return
        if round_index == ROUNDS:
            write([f"{url} {last[url]}" for url in urls])
            failed = [f"{url} {last[url]}" for url in urls if last[url] != "200"]
            raise PollFailure("not downloadable after 120 GETs: " + "; ".join(failed))
        sleep(SLEEP_SECONDS)


def poll_publications(root: Path, action: str, tag: str, fetch, sleep) -> None:
    urls = urls_for(root, action, tag)
    poll_urls(urls, fetch, sleep)


def run_gradle(root: Path, args: list[str], capture: bool) -> str:
    # Callers set org.gradle.configuration-cache=true. A cache problem fails the build
    # after the artifacts are already published, so both commands pass --no-configuration-cache.
    result = subprocess.run(
        ["./gradlew", *args],
        cwd=root,
        check=False,
        capture_output=capture,
        text=True,
    )
    if result.returncode != 0:
        if capture:
            sys.stderr.write(result.stdout or "")
            sys.stderr.write(result.stderr or "")
        raise PollFailure("gradle failed: " + " ".join(args))
    return result.stdout if capture else ""


def generate_poms(root: Path) -> None:
    listing = run_gradle(root, tasks_gradle_args(), capture=True)
    tasks = publication_tasks(listing)
    print("POM tasks: " + (" ".join(tasks) if tasks else "(none)"), flush=True)
    run_gradle(root, pom_gradle_args(tasks), capture=False)


def run(root: Path, action: str, tag: str) -> None:
    if action not in HOSTS:
        raise PollFailure(f"action {action} does not poll")
    generate_poms(root)
    poll_publications(root, action, tag, partial(curl_status, action), time.sleep)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Poll Central or the Plugin Portal for published POMs.")
    parser.add_argument("--root", required=True)
    parser.add_argument("--action", required=True)
    parser.add_argument("--tag", required=True)
    args = parser.parse_args(argv)
    try:
        run(Path(args.root), args.action, args.tag)
    except PollFailure as exc:
        print(f"::error::{exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
