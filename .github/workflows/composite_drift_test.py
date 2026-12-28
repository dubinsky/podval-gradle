import json
import os
import tempfile
import unittest
from pathlib import Path
from unittest import mock

import composite_drift as drift


WORKFLOW = Path(__file__).resolve().parent / "composite-integration.yml"
REPORT = Path(__file__).resolve().parent / "composite-integration-report.yml"
TODAY = "2026-12-22"
RUN_URL = "https://github.com/dubinsky/podval-gradle/actions/runs/99"
INFRA_RUN = "https://github.com/dubinsky/podval-infra/actions/runs/77"


def marker_line(name, status="ok", date=TODAY, run=RUN_URL):
    return f"<!-- marker {name} date={date} status={status} run={run} -->"


def comment(body, created_at="2026-12-22T12:00:00Z", comment_id=1):
    return {"body": body, "created_at": created_at, "id": comment_id}


class FakeGh:
    def __init__(self):
        self.issues = []
        self.comments = {}
        self.states = {}
        self.next_issue = 23
        self.next_comment = 1
        self.created = []
        self.closed = []
        self.reopened = []
        self.posted = []
        self.duplicate_of = []
        self.hidden_posts = 0
        self.drop_posted_marker = False
        self.fail_after_close = False
        self.run_started_at = f"{TODAY}T12:00:00Z"
        self.jobs = []
        self.calls = []

    def add_issue(self, number, state="OPEN", comments=None):
        self.issues.append({"number": number, "title": drift.TITLE})
        self.states[number] = state
        self.comments[number] = list(comments or [])
        if number >= self.next_issue:
            self.next_issue = number + 1

    def __call__(self, args, check=True, token=None):
        self.calls.append((list(args), token))
        result = self.dispatch(args)
        if check and result.returncode != 0:
            raise SystemExit(result.returncode)
        return result

    def dispatch(self, args):
        if args[:1] != ["gh"]:
            raise AssertionError(args)
        command = args[1:]
        if command[:2] == ["issue", "list"]:
            open_issues = [
                item for item in self.issues if self.states.get(item["number"]) == "OPEN"
            ]
            return completed(json.dumps(open_issues))
        if command[:2] == ["issue", "view"]:
            number = int(command[2])
            return completed(json.dumps({"state": self.states[number]}))
        if command[:2] == ["issue", "create"]:
            number = self.next_issue
            self.next_issue += 1
            self.add_issue(number)
            self.created.append(number)
            return completed(f"https://github.com/{drift.REPO}/issues/{number}\n")
        if command[:2] == ["issue", "comment"]:
            number = int(command[2])
            body = Path(command[command.index("--body-file") + 1]).read_text(encoding="utf-8")
            item = comment(body, comment_id=self.next_comment)
            self.next_comment += 1
            self.posted.append((number, body))
            if self.drop_posted_marker:
                return completed("")
            if self.hidden_posts > 0:
                self.hidden_posts -= 1
                return completed("")
            self.comments.setdefault(number, []).append(item)
            return completed("")
        if command[:2] == ["issue", "close"]:
            number = int(command[2])
            self.states[number] = "CLOSED"
            self.issues = [item for item in self.issues if item["number"] != number]
            if "--duplicate-of" in command:
                self.duplicate_of.append((number, int(command[command.index("--duplicate-of") + 1])))
            else:
                self.closed.append(number)
                if self.fail_after_close:
                    fail = comment(
                        marker_line("podval-infra", "fail") + "\n",
                        created_at="2026-12-22T23:00:00Z",
                        comment_id=self.next_comment,
                    )
                    self.next_comment += 1
                    self.comments.setdefault(number, []).append(fail)
            return completed("")
        if command[:2] == ["issue", "reopen"]:
            number = int(command[2])
            self.states[number] = "OPEN"
            if not any(item["number"] == number for item in self.issues):
                self.issues.append({"number": number, "title": drift.TITLE})
            self.reopened.append(number)
            return completed("")
        if command[:1] == ["api"]:
            path = command[-1]
            if path.endswith("/comments?per_page=100"):
                number = int(path.split("/issues/")[1].split("/")[0])
                return completed(json.dumps([self.comments.get(number, [])]))
            if "/actions/runs/" in path and path.endswith("/jobs?per_page=100"):
                return completed(json.dumps([{"jobs": self.jobs}]))
            if "/actions/runs/" in path:
                return completed(json.dumps({"run_started_at": self.run_started_at}))
        raise AssertionError(command)


def completed(stdout, returncode=0):
    result = mock.Mock()
    result.returncode = returncode
    result.stdout = stdout
    result.stderr = "gh failed\n" if returncode else ""
    return result


class MarkerParseTest(unittest.TestCase):
    def test_accepts_the_four_marker_names(self):
        for name in drift.MARKERS:
            self.assertIsNotNone(drift.MARKER_RE.match(marker_line(name)))

    def test_rejects_a_bad_first_line(self):
        self.assertIsNone(drift.MARKER_RE.match("<!-- marker public date=today status=ok run=x -->"))
        self.assertIsNone(drift.MARKER_RE.match("marker public"))
        latest = drift.latest_today([comment("not a marker")], TODAY)
        self.assertEqual(latest, {})

    def test_marker_dataclass_validates_inputs(self):
        line = drift.Marker("public", TODAY, "ok", RUN_URL).format()
        self.assertIsNotNone(drift.MARKER_RE.match(line))
        with self.assertRaises(ValueError):
            drift.Marker("other", TODAY, "ok", RUN_URL)
        with self.assertRaises(ValueError):
            drift.Marker("public", "today", "ok", RUN_URL)
        with self.assertRaises(ValueError):
            drift.Marker("public", TODAY, "maybe", RUN_URL)
        with self.assertRaises(ValueError):
            drift.Marker("public", TODAY, "ok", "https://example.com/a b")


class PublicBodyTest(unittest.TestCase):
    def setUp(self):
        self.record_dir = Path(tempfile.mkdtemp())

    def write_record(self, job, text):
        path = self.record_dir / f"composite-record-{job}" / "checked-out.txt"
        path.parent.mkdir(parents=True)
        path.write_text(text, encoding="utf-8")

    def found(self, conclusion="success"):
        return {
            name: {
                "name": name,
                "conclusion": conclusion,
                "html_url": f"{RUN_URL}/job/{index}",
            }
            for index, name in enumerate(drift.JOBS, start=1)
        }

    def test_success_body_keeps_the_public_shape(self):
        for name in drift.JOBS:
            self.write_record(name, f"dubinsky/{name}\tabc\tpath\tmaster\n")
        body = drift.public_section("ok", TODAY, RUN_URL, self.found(), str(self.record_dir))
        self.assertTrue(body.startswith(marker_line("public") + "\n"))
        self.assertIn("## public\n", body)
        self.assertIn("### xml\nconclusion: success\n", body)
        self.assertIn("dubinsky/xml\tabc\tpath\tmaster\n", body)
        self.assertEqual(drift.public_status(self.found()), "ok")

    def test_failure_missing_job_and_missing_artifact(self):
        found = self.found()
        found["xml"]["conclusion"] = "failure"
        del found["mathworlds"]
        self.write_record("podval-gradle", "dubinsky/podval-gradle\tabc\tpath\tevent\n")
        body = drift.public_section("fail", TODAY, RUN_URL, found, str(self.record_dir))
        self.assertIn(marker_line("public", "fail"), body)
        self.assertIn("### xml\nconclusion: failure\n", body)
        self.assertIn("### mathworlds\nconclusion: missing\n", body)
        self.assertIn("checkout-failed\n", body)
        self.assertEqual(drift.public_status(found), "fail")


class InfraBodyTest(unittest.TestCase):
    def test_ok_and_fail_bodies_keep_the_infra_shape(self):
        checkout = "dubinsky/podval-infra\tabc\tPodval/infra\tevent"
        ok = drift.infra_section("podval-infra", "ok", TODAY, INFRA_RUN, "build", checkout)
        self.assertEqual(
            ok,
            f"{marker_line('podval-infra', run=INFRA_RUN)}\n"
            "\n"
            "## podval-infra\n"
            "\n"
            "job: build\n"
            "conclusion: success\n"
            f"run: {INFRA_RUN}\n"
            "\n"
            f"{checkout}\n",
        )
        fail = drift.infra_section("opentorah-infra", "fail", TODAY, INFRA_RUN, "build", "")
        self.assertIn(marker_line("opentorah-infra", "fail", run=INFRA_RUN), fail)
        self.assertIn("conclusion: failure\n", fail)
        self.assertIn("checkout-failed\n", fail)
        self.assertEqual(drift.infra_status("success"), "ok")
        self.assertEqual(drift.infra_status("failure"), "fail")

    def test_each_allowed_marker(self):
        for name in drift.INFRA_MARKERS:
            body = drift.infra_section(name, "ok", TODAY, INFRA_RUN, "build", "line")
            self.assertIn(f"## {name}\n", body)


class ProtocolTest(unittest.TestCase):
    def setUp(self):
        self.gh = FakeGh()
        self.env = {
            "GH_TOKEN": "issues-token",
            "GITHUB_TOKEN": "actions-token",
            "GITHUB_REPOSITORY": "dubinsky/podval-gradle",
            "GITHUB_RUN_ID": "99",
        }
        self.record_dir = Path(tempfile.mkdtemp())
        for name in drift.JOBS:
            path = self.record_dir / f"composite-record-{name}" / "checked-out.txt"
            path.parent.mkdir(parents=True)
            path.write_text(f"{name}\n", encoding="utf-8")
        self.gh.jobs = [
            {
                "name": name,
                "conclusion": "success",
                "html_url": f"{RUN_URL}/job/{index}",
            }
            for index, name in enumerate(drift.JOBS, start=1)
        ]

    def run_public(self):
        with mock.patch.dict(os.environ, self.env, clear=False), mock.patch.object(
            drift, "run", self.gh
        ):
            drift.report_public(str(self.record_dir))

    def run_infra(self, marker="podval-infra", build_result="success", checked_out="checked"):
        env = dict(self.env)
        env["GITHUB_REPOSITORY"] = "dubinsky/podval-infra"
        env["GITHUB_RUN_ID"] = "77"
        with mock.patch.dict(os.environ, env, clear=False), mock.patch.object(drift, "run", self.gh):
            drift.report_infra(marker, build_result, checked_out, "build")

    def test_empty_token_fails(self):
        env = dict(self.env)
        env["GH_TOKEN"] = ""
        with mock.patch.dict(os.environ, env, clear=False):
            with self.assertRaises(SystemExit):
                drift.report_public(str(self.record_dir))

    def test_run_reads_use_the_actions_token(self):
        self.gh.add_issue(23)
        self.gh.jobs[0]["conclusion"] = "failure"
        self.run_public()
        run_reads = [
            token
            for args, token in self.gh.calls
            if args[:2] == ["gh", "api"] and "/actions/runs/" in args[-1]
        ]
        issue_writes = [
            token
            for args, token in self.gh.calls
            if args[:2] == ["gh", "issue"]
        ]
        self.assertTrue(run_reads)
        self.assertTrue(all(token == "actions-token" for token in run_reads))
        self.assertTrue(issue_writes)
        self.assertTrue(all(token == "issues-token" for token in issue_writes))

    def test_rejects_public_and_unknown_markers_on_infra(self):
        with mock.patch.dict(os.environ, self.env, clear=False):
            with self.assertRaises(SystemExit):
                drift.report_infra("public", "success", "checked", "build")
            with self.assertRaises(SystemExit):
                drift.report_infra("other", "success", "checked", "build")

    def test_green_public_run_with_no_open_issue_does_not_create_one(self):
        self.run_public()
        self.assertEqual(self.gh.created, [])
        self.assertEqual(self.gh.posted, [])

    def test_green_infra_run_with_no_open_issue_does_not_create_one(self):
        self.run_infra()
        self.assertEqual(self.gh.created, [])
        self.assertEqual(self.gh.posted, [])

    def test_fail_run_creates_posts_and_leaves_the_issue_open(self):
        self.gh.jobs[0]["conclusion"] = "failure"
        self.run_public()
        self.assertEqual(self.gh.created, [23])
        self.assertEqual(self.gh.states[23], "OPEN")
        self.assertEqual(len(self.gh.posted), 1)
        self.assertIn(marker_line("public", "fail"), self.gh.posted[0][1])

    def test_duplicate_open_issues_keep_the_lowest_number(self):
        self.gh.add_issue(30)
        self.gh.add_issue(23)
        self.gh.jobs[0]["conclusion"] = "failure"
        self.run_public()
        self.assertEqual(self.gh.duplicate_of, [(30, 23)])
        self.assertEqual(self.gh.posted[0][0], 23)
        list_calls = [args for args, _ in self.gh.calls if args[:3] == ["gh", "issue", "list"]]
        self.assertTrue(list_calls)
        for args in list_calls:
            self.assertIn("--search", args)
            self.assertEqual(args[args.index("--search") + 1], f'in:title "{drift.TITLE}"')

    def test_retry_until_the_marker_line_is_present(self):
        self.gh.add_issue(23)
        self.gh.hidden_posts = 2
        self.gh.jobs[0]["conclusion"] = "failure"
        self.run_public()
        self.assertEqual(len(self.gh.posted), 3)

    def test_fail_after_five_misses(self):
        self.gh.add_issue(23)
        self.gh.drop_posted_marker = True
        self.gh.jobs[0]["conclusion"] = "failure"
        with self.assertRaises(SystemExit):
            self.run_public()
        self.assertEqual(len(self.gh.posted), 5)

    def test_all_four_ok_markers_close_the_issue(self):
        comments = [
            comment(marker_line(name) + "\n", comment_id=index)
            for index, name in enumerate(drift.MARKERS, start=1)
        ]
        self.gh.add_issue(23, comments=comments[1:])
        self.run_public()
        self.assertEqual(self.gh.closed, [23])
        self.assertEqual(self.gh.states[23], "CLOSED")

    def test_a_fail_marker_reopens_the_issue(self):
        comments = [
            comment(marker_line(name) + "\n", comment_id=index)
            for index, name in enumerate(drift.MARKERS, start=1)
        ]
        self.gh.add_issue(23, comments=comments)
        self.gh.fail_after_close = True
        self.run_public()
        self.assertEqual(self.gh.closed, [23])
        self.assertEqual(self.gh.reopened, [23])
        self.assertEqual(self.gh.states[23], "OPEN")

    def test_a_missing_marker_does_not_close(self):
        comments = [
            comment(marker_line("podval-infra") + "\n", comment_id=1),
            comment(marker_line("opentorah-infra") + "\n", comment_id=2),
        ]
        self.gh.add_issue(23, comments=comments)
        self.run_public()
        self.assertEqual(self.gh.closed, [])
        self.assertEqual(self.gh.states[23], "OPEN")

    def test_latest_comment_for_a_marker_on_that_date_wins(self):
        comments = [
            comment(marker_line("public", "fail") + "\n", created_at="2026-12-22T12:00:00Z", comment_id=1),
            comment(marker_line("public", "ok") + "\n", created_at="2026-12-22T13:00:00Z", comment_id=2),
            comment(marker_line("podval-infra") + "\n", comment_id=3),
            comment(marker_line("opentorah-infra") + "\n", comment_id=4),
            comment(marker_line("cognomath-infra") + "\n", comment_id=5),
        ]
        latest = drift.latest_today(comments, TODAY)
        self.assertEqual(latest["public"], "ok")
        self.assertTrue(drift.all_ok(latest))


class WorkflowFileTest(unittest.TestCase):
    def test_reusable_reporter_contract(self):
        text = REPORT.read_text(encoding="utf-8")
        self.assertIn("workflow_call:", text)
        self.assertIn("issues-token:", text)
        self.assertIn("required: true", text)
        self.assertIn("uses: $/.github/actions/checkout-workflow-tools", text)
        self.assertIn("sha: ${{ job.workflow_sha }}", text)
        self.assertNotIn("github.workflow_sha", text)
        self.assertIn("composite_drift.py", text)
        self.assertIn("contents: read", text)
        self.assertIn("actions: read", text)
        self.assertIn("GH_TOKEN: ${{ secrets.issues-token }}", text)
        self.assertIn("GITHUB_TOKEN: ${{ github.token }}", text)

    def test_public_report_job_runs_the_shared_script(self):
        text = WORKFLOW.read_text(encoding="utf-8")
        self.assertIn("python3 .github/workflows/composite_drift.py public", text)
        self.assertIn("pattern: composite-record-*", text)
        self.assertIn("path: composite-records", text)
        self.assertNotIn("python3 - <<'PY'", text)
        self.assertRegex(text, r"uses: actions/checkout@[0-9a-f]{40}\b")


if __name__ == "__main__":
    unittest.main()
