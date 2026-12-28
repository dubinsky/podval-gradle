#!/usr/bin/env python3
"""Post weekly composite-drift marker comments on the Composite build drift issue.

The public weekly job and the reusable infra reporter both call this module.
Issue writes go to dubinsky/podval-gradle. The caller run supplies the UTC date
and the run URL.
The marker names and the public job IDs are this board's protocol.
"""

from __future__ import annotations

from dataclasses import dataclass
import argparse
import json
import os
import re
import subprocess
import sys
import tempfile

REPO = "dubinsky/podval-gradle"
TITLE = "Composite build drift"
BODY = (
    "Weekly composite status is the latest comment for each marker on a UTC date.\n"
    "Markers: public, podval-infra, opentorah-infra, cognomath-infra.\n"
    "This body is not the status record.\n"
)
MARKERS = ("public", "podval-infra", "opentorah-infra", "cognomath-infra")
INFRA_MARKERS = ("podval-infra", "opentorah-infra", "cognomath-infra")
JOBS = (
    "podval-gradle",
    "xml",
    "site-publisher",
    "scalajs-gradle",
    "pulumi",
    "cross-compile-example",
    "gphoto-sync",
    "opentorah",
    "opentorah-docs",
    "dub-podval-org",
    "www-podval-org",
    "alter-rebbe",
    "chumashquestions",
    "mathworlds",
)
MARKER_RE = re.compile(
    r"^<!-- marker (public|podval-infra|opentorah-infra|cognomath-infra) "
    r"date=(\d{4}-\d{2}-\d{2}) status=(ok|fail) run=\S+ -->$"
)
CLOSE_COMMENT = "Composite build is green on the latest run. Closing automatically."
RECORD_DIR = "composite-records"
DATE_RE = re.compile(r"^\d{4}-\d{2}-\d{2}$")


@dataclass(frozen=True)
class Marker:
    name: str
    date: str
    status: str
    run_url: str

    def __post_init__(self):
        if self.name not in MARKERS:
            raise ValueError(f"invalid marker name: {self.name}")
        if DATE_RE.fullmatch(self.date) is None:
            raise ValueError(f"invalid marker date: {self.date}")
        if self.status not in ("ok", "fail"):
            raise ValueError(f"invalid marker status: {self.status}")
        if not self.run_url or any(ch.isspace() for ch in self.run_url):
            raise ValueError(f"invalid marker run URL: {self.run_url}")

    def format(self) -> str:
        return f"<!-- marker {self.name} date={self.date} status={self.status} run={self.run_url} -->"


def run(args, check=True, token=None):
    env = os.environ.copy()
    if token is not None:
        env["GH_TOKEN"] = token
    result = subprocess.run(args, text=True, capture_output=True, env=env)
    if check and result.returncode != 0:
        sys.stderr.write(result.stderr)
        sys.stderr.write(result.stdout)
        raise SystemExit(result.returncode)
    return result


def gh_json(args, token=None):
    result = run(["gh", *args], token=token)
    if not result.stdout.strip():
        return None
    return json.loads(result.stdout)


def issues_token():
    return (os.environ.get("GH_TOKEN") or "").strip()


def actions_token():
    return (os.environ.get("GITHUB_TOKEN") or issues_token()).strip()


def require_token():
    if not issues_token():
        sys.stderr.write("GH_TOKEN is not set\n")
        raise SystemExit(1)


def list_open_numbers():
    data = gh_json([
        "issue", "list",
        "--repo", REPO,
        "--state", "open",
        "--search", f'in:title "{TITLE}"',
        "--limit", "50",
        "--json", "number,title",
    ], token=issues_token()) or []
    numbers = [item["number"] for item in data if item.get("title") == TITLE]
    numbers.sort()
    return numbers


def dedupe(numbers):
    if not numbers:
        return None
    keep = numbers[0]
    for number in numbers[1:]:
        # Closing comment is not a marker. Do not edit either issue body.
        run([
            "gh", "issue", "close", str(number),
            "--repo", REPO,
            "--duplicate-of", str(keep),
        ], token=issues_token())
    return keep


def fetch_comments(number):
    pages = gh_json([
        "api", "--paginate", "--slurp",
        f"repos/{REPO}/issues/{number}/comments?per_page=100",
    ], token=issues_token()) or []
    comments = []
    for page in pages:
        if isinstance(page, list):
            comments.extend(page)
    return comments


def comment_present(comments, marker):
    for comment in comments:
        body = comment.get("body") or ""
        first = body.splitlines()[0] if body else ""
        if first == marker:
            return True
    return False


def latest_today(comments, today):
    ordered = sorted(comments, key=lambda c: (c.get("created_at") or "", c.get("id") or 0))
    latest = {}
    for comment in ordered:
        body = comment.get("body") or ""
        first = body.splitlines()[0] if body else ""
        match = MARKER_RE.match(first)
        if not match:
            continue
        name, date, status = match.group(1), match.group(2), match.group(3)
        if date != today:
            continue
        latest[name] = status
    return latest


def all_ok(latest):
    return all(latest.get(name) == "ok" for name in MARKERS)


def any_fail(latest):
    return any(status == "fail" for status in latest.values())


def issue_state(number):
    data = gh_json(
        ["issue", "view", str(number), "--repo", REPO, "--json", "state"],
        token=issues_token(),
    )
    return (data.get("state") or "").upper()


def post_comment(number, body):
    with tempfile.NamedTemporaryFile("w", encoding="utf-8", delete=False) as handle:
        handle.write(body)
        path = handle.name
    try:
        run(
            ["gh", "issue", "comment", str(number), "--repo", REPO, "--body-file", path],
            token=issues_token(),
        )
    finally:
        os.remove(path)


def create_issue():
    with tempfile.NamedTemporaryFile("w", encoding="utf-8", delete=False) as handle:
        handle.write(BODY)
        path = handle.name
    try:
        result = run([
            "gh", "issue", "create",
            "--repo", REPO,
            "--title", TITLE,
            "--body-file", path,
        ], token=issues_token())
    finally:
        os.remove(path)
    return result.stdout.strip()


def checkout_lines(job_name, record_dir=RECORD_DIR):
    path = os.path.join(record_dir, f"composite-record-{job_name}", "checked-out.txt")
    if not os.path.isfile(path):
        return "checkout-failed"
    with open(path, encoding="utf-8") as handle:
        text = handle.read().strip()
    if not text:
        return "checkout-failed"
    return text


def job_map(jobs):
    found = {}
    for job in jobs:
        name = job.get("name")
        if name not in JOBS:
            continue
        found[name] = job
    return found


def public_status(found):
    if len(found) != len(JOBS):
        return "fail"
    for name in JOBS:
        if found[name].get("conclusion") != "success":
            return "fail"
    return "ok"


def public_section(status, date, run_url, found, record_dir=RECORD_DIR):
    # Checkout lines come from composite-record artifacts. The jobs API has no SHAs.
    lines = [
        Marker("public", date, status, run_url).format(),
        "",
        "## public",
        "",
    ]
    for name in JOBS:
        job = found.get(name)
        conclusion = (job or {}).get("conclusion") or "missing"
        job_url = (job or {}).get("html_url") or run_url
        lines.append(f"### {name}")
        lines.append(f"conclusion: {conclusion}")
        lines.append(f"run: {job_url}")
        lines.append(checkout_lines(name, record_dir))
        lines.append("")
    return "\n".join(lines).rstrip() + "\n"


def infra_status(build_result):
    return "ok" if build_result == "success" else "fail"


def infra_checkout(checked_out):
    text = (checked_out or "").rstrip("\n")
    if not text.strip():
        return "checkout-failed"
    return text


def infra_section(marker, status, date, run_url, job_name, checked_out):
    conclusion = "success" if status == "ok" else "failure"
    line = Marker(marker, date, status, run_url).format()
    return (
        f"{line}\n"
        f"\n"
        f"## {marker}\n"
        f"\n"
        f"job: {job_name}\n"
        f"conclusion: {conclusion}\n"
        f"run: {run_url}\n"
        f"\n"
        f"{infra_checkout(checked_out)}\n"
    )


def flatten_jobs(pages):
    jobs = []
    for page in pages or []:
        if isinstance(page, dict):
            jobs.extend(page.get("jobs") or [])
    return jobs


def run_context():
    repository = os.environ["GITHUB_REPOSITORY"]
    run_id = os.environ["GITHUB_RUN_ID"]
    run_url = f"https://github.com/{repository}/actions/runs/{run_id}"
    run_info = gh_json(
        ["api", f"repos/{repository}/actions/runs/{run_id}"],
        token=actions_token(),
    ) or {}
    started = run_info.get("run_started_at") or ""
    if len(started) < 10 or started[4] != "-" or started[7] != "-":
        sys.stderr.write("missing run_started_at\n")
        raise SystemExit(1)
    today = started[:10]
    if DATE_RE.fullmatch(today) is None:
        sys.stderr.write("bad UTC date\n")
        raise SystemExit(1)
    return repository, run_id, run_url, today


def publish_marker(status, today, marker, body, green_message):
    number = dedupe(list_open_numbers())
    if number is None:
        if status == "ok":
            if green_message:
                print(green_message)
            return
        create_issue()
        number = dedupe(list_open_numbers())
        if number is None:
            sys.stderr.write("drift issue was not created\n")
            raise SystemExit(1)

    posted = False
    comments = []
    for _ in range(5):
        post_comment(number, body)
        comments = fetch_comments(number)
        if comment_present(comments, marker):
            posted = True
            break
    if not posted:
        sys.stderr.write("status comment is absent after five posts\n")
        raise SystemExit(1)

    latest = latest_today(comments, today)
    if all_ok(latest):
        if issue_state(number) == "OPEN":
            run([
                "gh", "issue", "close", str(number),
                "--repo", REPO,
                "--comment", CLOSE_COMMENT,
            ], token=issues_token())
        comments = fetch_comments(number)
        latest = latest_today(comments, today)

    # One repair. A missing infra marker is not a fail and does not close the issue.
    if any_fail(latest) and issue_state(number) == "CLOSED":
        run(["gh", "issue", "reopen", str(number), "--repo", REPO], token=issues_token())

    print(f"status={status} date={today} issue={number}")


def report_public(record_dir=RECORD_DIR):
    require_token()
    repository, run_id, run_url, today = run_context()
    pages = gh_json([
        "api", "--paginate", "--slurp",
        f"repos/{repository}/actions/runs/{run_id}/jobs?per_page=100",
    ], token=actions_token())
    found = job_map(flatten_jobs(pages))
    status = public_status(found)
    marker = Marker("public", today, status, run_url).format()
    body = public_section(status, today, run_url, found, record_dir)
    publish_marker(
        status,
        today,
        marker,
        body,
        "Public legs are green and no drift issue is open. Not opening one.",
    )


def report_infra(marker, build_result, checked_out, job_name):
    require_token()
    if marker not in INFRA_MARKERS:
        sys.stderr.write(f"marker is not an infra marker: {marker}\n")
        raise SystemExit(1)
    _, _, run_url, today = run_context()
    status = infra_status(build_result)
    line = Marker(marker, today, status, run_url).format()
    body = infra_section(marker, status, today, run_url, job_name or "build", checked_out)
    publish_marker(status, today, line, body, None)


def parse_args(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    public = sub.add_parser("public", help="Post the public marker from this repository's weekly run")
    public.add_argument("--record-dir", default=RECORD_DIR)
    infra = sub.add_parser("infra", help="Post one infra marker")
    infra.add_argument("--marker", required=True)
    infra.add_argument("--build-result", required=True)
    infra.add_argument("--checked-out", default="")
    infra.add_argument("--job-name", default="build")
    return parser.parse_args(argv)


def main(argv=None):
    args = parse_args(sys.argv[1:] if argv is None else argv)
    if args.command == "public":
        report_public(args.record_dir)
        return
    report_infra(args.marker, args.build_result, args.checked_out, args.job_name)


if __name__ == "__main__":
    main()
