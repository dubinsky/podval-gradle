import contextlib
import io
import os
import subprocess
import tempfile
import unittest
from unittest import mock

import composites


def hx(n: int) -> str:
    return f"{n:02x}" * 20


PG = "dubinsky/podval-gradle"
XML = "dubinsky/xml"
SP = "dubinsky/site-publisher"
SJ = "dubinsky/scalajs-gradle"
PU = "dubinsky/pulumi"
CC = "dubinsky/cross-compile-example"
GP = "dubinsky/gphoto-sync"
DU = "dubinsky/dubinsky"
WWW = "dubinsky/www.podval.org"
PI = "dubinsky/podval-infra"
OP = "opentorah/opentorah"
AR = "opentorah/alter-rebbe.org"
CQ = "opentorah/chumashquestions.org"
OI = "opentorah/infra"
MW = "cognomath/mathworlds-site"
CI = "cognomath/infra"

PATH = {
    PG: "Podval/podval-gradle",
    XML: "Podval/xml",
    SP: "Podval/site-publisher",
    SJ: "Podval/scalajs-gradle",
    PU: "Podval/pulumi",
    CC: "Podval/cross-compile-example",
    GP: "Podval/gphoto-sync",
    DU: "Podval/dub.podval.org",
    WWW: "Podval/www.podval.org",
    PI: "Podval/infra",
    OP: "OpenTorah/opentorah.org",
    AR: "OpenTorah/alter-rebbe.org",
    CQ: "OpenTorah/chumashquestions.org",
    OI: "OpenTorah/infra",
    MW: "CognoMath/mathworlds-site",
    CI: "CognoMath/infra",
}

PROPERTY = {
    PG: "podvalGradleDir",
    XML: "xmlDir",
    SP: "sitePublisherDir",
    PU: "pulumiDir",
    SJ: "scalajsGradleDir",
}

INCLUDES = {
    PG: [],
    XML: [PG],
    SJ: [PG],
    PU: [PG],
    SP: [PG, XML],
    CC: [PG, SJ],
    GP: [PG],
    DU: [PG, SP],
    WWW: [PG, SP],
    PI: [PG, PU],
    OP: [PG, SP, XML],
    AR: [PG, SP],
    CQ: [PG, SP],
    OI: [PG, PU],
    MW: [PG, SP],
    CI: [PG, PU],
}


def render(repo: str, includes: list[str]) -> str:
    lines = [f"repo: {repo}", f"self: {PATH[repo]}"]
    if not includes:
        lines.append("includes: []")
    else:
        lines.append("includes:")
        for dep in includes:
            lines.append(f"  - repo: {dep}")
            lines.append(f"    path: {PATH[dep]}")
            lines.append(f"    property: {PROPERTY[dep]}")
    return "\n".join(lines) + "\n"


def closure() -> dict[str, str]:
    return {repo: render(repo, includes) for repo, includes in INCLUDES.items()}


class Fake:
    def __init__(self, shas=None, errors=None):
        self.shas = dict(shas or {})
        self.errors = dict(errors or {})
        self.calls = []

    def __call__(self, repo: str, branch: str):
        self.calls.append((repo, branch))
        # An errors entry is a transport failure, not an absent ref.
        if (repo, branch) in self.errors:
            raise composites.RemoteError(self.errors[(repo, branch)])
        if repo in self.errors:
            raise composites.RemoteError(self.errors[repo])
        # A stored None is absence. Do not fall through to another key.
        if (repo, branch) in self.shas:
            return self.shas[(repo, branch)]
        if repo in self.shas:
            return self.shas[repo]
        return None


def repos(plan) -> list[str]:
    return [item.repo for item in plan.checkouts]


class WalkerTest(unittest.TestCase):
    def test_branch_all_absent_is_primary_only(self):
        head = hx(1)
        master = {PG: hx(3), SP: hx(4), XML: hx(5)}
        present = Fake({(repo, "master"): sha for repo, sha in master.items()})
        plan = composites.walk(
            primary_repo=OP,
            manifests=closure(),
            ls_remote=present,
            mode="branch",
            primary_sha=head,
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(plan.mode, "branch")
        self.assertEqual(repos(plan), [OP, PG, SP, XML])
        self.assertEqual(plan.checkouts[0].sha, head)
        self.assertEqual(plan.checkouts[0].ref, "event")
        self.assertEqual(plan.checkouts[0].path, "OpenTorah/opentorah.org")
        self.assertEqual(plan.joined, [])
        for item in plan.checkouts[1:]:
            self.assertEqual(item.sha, master[item.repo])
            self.assertEqual(item.ref, "master")
        self.assertEqual(
            present.calls,
            [
                (PG, "feature-x"),
                (PG, "master"),
                (SP, "feature-x"),
                (SP, "master"),
                (XML, "feature-x"),
                (XML, "master"),
            ],
        )
        absent = Fake()
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=OP,
                manifests=closure(),
                ls_remote=absent,
                mode="branch",
                primary_sha=head,
                join_key="feature-x",
                default_branch="master",
            )
        self.assertEqual(str(caught.exception), f"{PG} has no refs/heads/master")
        self.assertEqual(absent.calls, [(PG, "feature-x"), (PG, "master")])

    def test_branch_xml_only_skips_listed_site_publisher(self):
        head = hx(1)
        xml_sha = hx(4)
        pg_master = hx(7)
        sp_master = hx(8)
        fake = Fake(
            {
                (XML, "feature-x"): xml_sha,
                (PG, "master"): pg_master,
                (SP, "master"): sp_master,
            }
        )
        plan = composites.walk(
            primary_repo=OP,
            manifests=closure(),
            ls_remote=fake,
            mode="branch",
            primary_sha=head,
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(repos(plan), [OP, PG, SP, XML])
        xml = next(item for item in plan.checkouts if item.repo == XML)
        self.assertEqual(xml.path, "Podval/xml")
        self.assertEqual(xml.sha, xml_sha)
        self.assertEqual(xml.ref, "feature-x")
        self.assertNotEqual(xml.sha, head)
        self.assertNotEqual(xml.sha, "master")
        by_repo = {item.repo: item for item in plan.checkouts}
        self.assertEqual(by_repo[PG].sha, pg_master)
        self.assertEqual(by_repo[PG].ref, "master")
        self.assertEqual(by_repo[SP].sha, sp_master)
        self.assertEqual(by_repo[SP].ref, "master")
        self.assertEqual(plan.joined, [XML])
        self.assertEqual(
            fake.calls,
            [
                (PG, "feature-x"),
                (PG, "master"),
                (SP, "feature-x"),
                (SP, "master"),
                (XML, "feature-x"),
            ],
        )

    def test_branch_walks_transitive_xml_from_site_publisher(self):
        head = hx(1)
        sp_sha = hx(5)
        xml_sha = hx(6)
        pg_master = hx(7)
        fake = Fake(
            {
                (SP, "feature-x"): sp_sha,
                (XML, "feature-x"): xml_sha,
                (PG, "master"): pg_master,
            }
        )
        plan = composites.walk(
            primary_repo=AR,
            manifests=closure(),
            ls_remote=fake,
            mode="branch",
            primary_sha=head,
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(repos(plan), [AR, PG, SP, XML])
        by_repo = {item.repo: item for item in plan.checkouts}
        self.assertEqual(by_repo[PG].sha, pg_master)
        self.assertEqual(by_repo[PG].ref, "master")
        self.assertEqual(by_repo[SP].sha, sp_sha)
        self.assertEqual(by_repo[SP].ref, "feature-x")
        self.assertEqual(by_repo[XML].sha, xml_sha)
        self.assertEqual(by_repo[XML].ref, "feature-x")
        self.assertNotEqual(sp_sha, head)
        self.assertNotEqual(xml_sha, "master")
        self.assertEqual(plan.joined, [SP, XML])
        self.assertEqual(
            fake.calls,
            [(PG, "feature-x"), (PG, "master"), (SP, "feature-x"), (XML, "feature-x")],
        )

    def test_weekly_alter_rebbe_includes_transitive_xml_not_pulumi(self):
        consumer = hx(2)
        shas = {AR: hx(11), PG: hx(12), SP: hx(13), XML: hx(14), PU: hx(15), SJ: hx(16)}
        fake = Fake(shas)
        plan = composites.walk(
            primary_repo=AR,
            manifests=closure(),
            ls_remote=fake,
            mode="weekly",
            primary_sha=consumer,
            join_key="ignored",
            default_branch="master",
            triggering_repo=PG,
            ref="master",
            github_sha=consumer,
            github_ref_name="master",
        )
        self.assertEqual(repos(plan), [AR, PG, SP, XML])
        self.assertNotIn(PU, repos(plan))
        self.assertNotIn((PU, "master"), fake.calls)
        for item in plan.checkouts:
            self.assertEqual(item.sha, shas[item.repo])
            self.assertNotEqual(item.sha, consumer)
            self.assertNotEqual(item.sha, "master")
            self.assertEqual(item.ref, "master")
        self.assertEqual(plan.joined, [])

    def test_weekly_cross_compile_includes_scalajs_and_xml_does_not(self):
        consumer = hx(2)
        shas = {CC: hx(21), PG: hx(22), SJ: hx(23), XML: hx(24)}
        cross = composites.walk(
            primary_repo=CC,
            manifests=closure(),
            ls_remote=Fake(shas),
            mode="weekly",
            primary_sha=consumer,
            triggering_repo=PG,
            ref="master",
            github_sha=consumer,
            github_ref_name="master",
            default_branch="master",
        )
        scalajs = next(item for item in cross.checkouts if item.repo == SJ)
        self.assertEqual(scalajs.sha, shas[SJ])
        self.assertEqual(scalajs.ref, "master")
        self.assertNotEqual(scalajs.sha, consumer)
        self.assertNotEqual(scalajs.sha, "master")
        self.assertEqual(cross.checkouts[0].sha, shas[CC])
        self.assertEqual(cross.checkouts[0].ref, "master")
        self.assertEqual(cross.joined, [])
        xml_fake = Fake(shas)
        xml = composites.walk(
            primary_repo=XML,
            manifests=closure(),
            ls_remote=xml_fake,
            mode="weekly",
            primary_sha=consumer,
            triggering_repo=PG,
            ref="master",
            github_sha=consumer,
            github_ref_name="master",
            default_branch="master",
        )
        self.assertEqual(repos(xml), [XML, PG])
        self.assertNotIn(SJ, repos(xml))
        self.assertNotIn(SJ, [repo for repo, _branch in xml_fake.calls])
        self.assertEqual(xml.checkouts[0].sha, shas[XML])
        self.assertEqual(xml.checkouts[0].ref, "master")
        self.assertEqual(xml.checkouts[1].sha, shas[PG])
        self.assertEqual(xml.checkouts[1].ref, "master")
        self.assertNotEqual(xml.checkouts[1].sha, consumer)
        self.assertEqual(xml.joined, [])

    def test_source_alter_rebbe_keeps_the_event_sha(self):
        consumer = hx(2)
        shas = {AR: hx(11), PG: hx(12), SP: hx(13), XML: hx(14), PU: hx(15), SJ: hx(16)}
        for mode in ("auto", "branch"):
            fake = Fake(shas)
            plan = composites.walk(
                primary_repo=AR,
                manifests=closure(),
                ls_remote=fake,
                mode=mode,
                primary_sha=consumer,
                join_key="master",
                default_branch="master",
                triggering_repo=PG,
                github_sha=consumer,
                github_ref_name="master",
            )
            self.assertEqual(plan.mode, "source", mode)
            self.assertEqual(repos(plan), [AR, PG, SP, XML], mode)
            self.assertNotIn(PU, repos(plan))
            self.assertEqual(plan.checkouts[0].sha, consumer, mode)
            self.assertEqual(plan.checkouts[0].ref, "event", mode)
            self.assertNotEqual(plan.checkouts[0].sha, shas[AR], mode)
            for item in plan.checkouts[1:]:
                self.assertEqual(item.sha, shas[item.repo], mode)
                self.assertEqual(item.ref, "master", mode)
            self.assertEqual(plan.joined, [], mode)
            self.assertEqual(fake.calls, [(PG, "master"), (SP, "master"), (XML, "master")], mode)
            self.assertNotIn((AR, "master"), fake.calls, mode)

    def test_join_key_master_or_default_branch_is_source(self):
        head = hx(1)
        shas = {PG: hx(3), SP: hx(4), XML: hx(5)}
        for join, default in (("master", ""), ("trunk", "trunk")):
            fake = Fake(shas)
            plan = composites.walk(
                primary_repo=OP,
                manifests=closure(),
                ls_remote=fake,
                mode="branch",
                primary_sha=head,
                join_key=join,
                default_branch=default,
            )
            self.assertEqual(plan.mode, "source", join)
            self.assertEqual(plan.checkouts[0].sha, head, join)
            self.assertEqual(plan.checkouts[0].ref, "event", join)
            self.assertEqual(repos(plan), [OP, PG, SP, XML], join)
            for item in plan.checkouts[1:]:
                self.assertEqual(item.sha, shas[item.repo], join)
                self.assertEqual(item.ref, "master", join)
            self.assertEqual(plan.joined, [], join)
            self.assertEqual(fake.calls, [(PG, "master"), (SP, "master"), (XML, "master")], join)

    def test_empty_join_key_is_not_pins(self):
        for default in ("", "master"):
            fake = Fake({XML: hx(4), SP: hx(5), PG: hx(6)})
            with self.assertRaises(composites.WalkError) as caught:
                composites.walk(
                    primary_repo=OP,
                    manifests=closure(),
                    ls_remote=fake,
                    mode="branch",
                    primary_sha=hx(1),
                    join_key="",
                    default_branch=default,
                )
            self.assertEqual(str(caught.exception), "join key is empty")
            self.assertEqual(fake.calls, [])

    def test_explicit_pins_does_not_call_ls_remote(self):
        fake = Fake({XML: hx(4), SP: hx(5), PG: hx(6)})
        plan = composites.walk(
            primary_repo=OP,
            manifests=closure(),
            ls_remote=fake,
            mode="pins",
            primary_sha=hx(1),
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(plan.mode, "pins")
        self.assertEqual(repos(plan), [OP])
        self.assertEqual(fake.calls, [])

    def test_path_conflict_names_both_paths_and_shas_and_does_not_check_out_twice(self):
        primary = hx(1)
        xml_sha = hx(7)
        sp_sha = hx(8)
        manifests = {
            OP: render(OP, [XML, SP]),
            XML: render(XML, []),
            SP: "\n".join(
                [
                    f"repo: {SP}",
                    f"self: {PATH[SP]}",
                    "includes:",
                    f"  - repo: {XML}",
                    "    path: Podval/other",
                    "    property: xmlDir",
                    "",
                ]
            ),
        }
        fake = Fake({XML: xml_sha, SP: sp_sha})
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=OP,
                manifests=manifests,
                ls_remote=fake,
                mode="branch",
                primary_sha=primary,
                join_key="feature-x",
                default_branch="master",
            )
        message = str(caught.exception)
        self.assertIn("Podval/xml", message)
        self.assertIn("Podval/other", message)
        self.assertIn(xml_sha, message)
        self.assertIn(sp_sha, message)
        xml_paths = [item.path for item in caught.exception.checkouts if item.repo == XML]
        self.assertEqual(xml_paths, ["Podval/xml"])
        self.assertNotIn("Podval/other", [item.path for item in caught.exception.checkouts])

    def test_path_taken_by_another_repo_fails_before_ls_remote(self):
        primary = hx(1)
        xml_sha = hx(7)
        sp_sha = hx(8)
        manifests = {
            OP: render(OP, [XML, SP]),
            XML: render(XML, []),
            SP: "\n".join(
                [
                    f"repo: {SP}",
                    f"self: {PATH[SP]}",
                    "includes:",
                    f"  - repo: {PG}",
                    f"    path: {PATH[XML]}",
                    "    property: podvalGradleDir",
                    "",
                ]
            ),
        }
        fake = Fake({XML: xml_sha, SP: sp_sha, PG: hx(9)})
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=OP,
                manifests=manifests,
                ls_remote=fake,
                mode="branch",
                primary_sha=primary,
                join_key="feature-x",
                default_branch="master",
            )
        message = str(caught.exception)
        self.assertIn(XML, message)
        self.assertIn(PG, message)
        self.assertIn(PATH[XML], message)
        self.assertIn(xml_sha, message)
        self.assertIn(sp_sha, message)
        self.assertNotIn(PG, [item.repo for item in caught.exception.checkouts])
        self.assertNotIn(PG, [repo for repo, _branch in fake.calls])

    def test_self_path_mismatch_names_both_and_does_not_move(self):
        parent = hx(1)
        dep = hx(9)
        renamed = "\n".join(
            [
                f"repo: {XML}",
                "self: Podval/xml-renamed",
                "includes: []",
                "",
            ]
        )
        parsed = composites.parse_manifest(renamed)
        self.assertEqual(parsed.self_path, "Podval/xml-renamed")
        manifests = {SP: render(SP, [XML]), XML: renamed}
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=SP,
                manifests=manifests,
                ls_remote=Fake({XML: dep}),
                mode="branch",
                primary_sha=parent,
                join_key="feature-x",
                default_branch="master",
            )
        message = str(caught.exception)
        self.assertIn("Podval/xml", message)
        self.assertIn("Podval/xml-renamed", message)
        self.assertIn(parent, message)
        self.assertIn(dep, message)
        self.assertNotIn("Podval/xml-renamed", [item.path for item in caught.exception.checkouts])
        self.assertEqual(
            [item.path for item in caught.exception.checkouts if item.repo == XML],
            ["Podval/xml"],
        )

    def test_weekly_same_repo_uses_github_sha_and_rejects_ref_or_other_branch(self):
        github_sha = hx(30)
        remote_sha = hx(31)
        manifests = closure()
        ok = Fake({PG: remote_sha, XML: remote_sha})
        plan = composites.walk(
            primary_repo=XML,
            manifests=manifests,
            ls_remote=ok,
            mode="weekly",
            primary_sha=hx(99),
            triggering_repo=XML,
            ref="",
            github_sha=github_sha,
            github_ref_name="master",
            default_branch="master",
        )
        self.assertEqual(plan.checkouts[0].sha, github_sha)
        self.assertEqual(plan.checkouts[0].ref, "event")
        self.assertNotIn((XML, "master"), ok.calls)
        dependency = next(item for item in plan.checkouts if item.repo == PG)
        self.assertEqual(dependency.sha, remote_sha)
        self.assertEqual(dependency.ref, "master")
        self.assertEqual(plan.joined, [])
        self.assertIn((PG, "master"), ok.calls)
        self.assertNotEqual(dependency.sha, github_sha)

        for ref_name, default, ref, text in (
            ("master", "master", "master", "same-repo weekly primary is github.sha; do not pass ref"),
            (
                "feature",
                "master",
                "",
                "same-repo weekly primary is github.sha only because this event is the default branch "
                "(github.ref_name=feature, default_branch=master)",
            ),
            (
                "master",
                "",
                "",
                "same-repo weekly primary is github.sha only because this event is the default branch "
                "(github.ref_name=master, default_branch=)",
            ),
        ):
            fake = Fake({PG: remote_sha, XML: remote_sha})
            with self.assertRaises(composites.WalkError) as caught:
                composites.walk(
                    primary_repo=XML,
                    manifests=manifests,
                    ls_remote=fake,
                    mode="weekly",
                    triggering_repo=XML,
                    ref=ref,
                    github_sha=github_sha,
                    github_ref_name=ref_name,
                    default_branch=default,
                )
            self.assertIn(text, str(caught.exception))
            self.assertEqual(fake.calls, [])

    def test_weekly_different_primary_uses_ls_remote_not_event_sha(self):
        event_sha = hx(2)
        xml_sha = hx(40)
        pg_sha = hx(41)
        fake = Fake({XML: xml_sha, PG: pg_sha})
        plan = composites.walk(
            primary_repo=XML,
            manifests=closure(),
            ls_remote=fake,
            mode="weekly",
            primary_sha=event_sha,
            triggering_repo=PG,
            ref="master",
            github_sha=event_sha,
            github_ref_name="master",
            default_branch="master",
        )
        self.assertEqual(plan.checkouts[0].sha, xml_sha)
        self.assertEqual(plan.checkouts[0].ref, "master")
        self.assertEqual(plan.checkouts[1].sha, pg_sha)
        self.assertEqual(plan.checkouts[1].ref, "master")
        self.assertEqual(plan.joined, [])
        self.assertNotEqual(xml_sha, event_sha)
        self.assertNotEqual(pg_sha, event_sha)
        self.assertNotEqual(xml_sha, "master")
        self.assertIn((XML, "master"), fake.calls)
        self.assertIn((PG, "master"), fake.calls)

    def test_missing_dependency_manifest(self):
        sha = hx(8)
        manifests = closure()
        del manifests[XML]
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=OP,
                manifests=manifests,
                # PG and SP resolve, so the failure is still the missing XML manifest.
                ls_remote=Fake({XML: sha, PG: hx(3), SP: hx(4)}),
                mode="branch",
                primary_sha=hx(1),
                join_key="feature-x",
                default_branch="master",
            )
        self.assertEqual(
            str(caught.exception),
            f"checked out {XML} at feature-x {sha} but .podval/composites.yml is missing",
        )

    def test_cycle_with_agreeing_paths_checks_out_once(self):
        left = "dubinsky/cycle-a"
        right = "dubinsky/cycle-b"
        manifests = {
            left: "\n".join(
                [
                    f"repo: {left}",
                    "self: Podval/cycle-a",
                    "includes:",
                    f"  - repo: {right}",
                    "    path: Podval/cycle-b",
                    "    property: podvalGradleDir",
                    "",
                ]
            ),
            right: "\n".join(
                [
                    f"repo: {right}",
                    "self: Podval/cycle-b",
                    "includes:",
                    f"  - repo: {left}",
                    "    path: Podval/cycle-a",
                    "    property: podvalGradleDir",
                    "",
                ]
            ),
        }
        plan = composites.walk(
            primary_repo=left,
            manifests=manifests,
            ls_remote=Fake({right: hx(17), left: hx(18)}),
            mode="branch",
            primary_sha=hx(1),
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(repos(plan), [left, right])
        self.assertEqual([item.path for item in plan.checkouts], ["Podval/cycle-a", "Podval/cycle-b"])

    def test_duplicate_repo_is_a_parse_error(self):
        text = "\n".join(
            [
                f"repo: {PG}",
                f"self: {PATH[PG]}",
                "includes:",
                f"  - repo: {XML}",
                f"    path: {PATH[XML]}",
                "    property: xmlDir",
                f"  - repo: {XML}",
                "    path: Podval/other",
                "    property: podvalGradleDir",
                "",
            ]
        )
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), f"duplicate repo: {XML}")

    def test_include_property_is_accepted(self):
        text = render(OP, [PG])
        parsed = composites.parse_manifest(text)
        self.assertEqual(parsed.includes[0].repo, PG)
        self.assertEqual(parsed.includes[0].path, PATH[PG])
        self.assertEqual(parsed.includes[0].property, "podvalGradleDir")
        plan = composites.walk(
            primary_repo=OP,
            manifests={OP: text, PG: render(PG, [])},
            ls_remote=Fake({PG: hx(4)}),
            mode="branch",
            primary_sha=hx(1),
            join_key="feature-x",
            default_branch="master",
        )
        self.assertEqual(
            [(item.repo, item.sha, item.path) for item in plan.checkouts],
            [(OP, hx(1), PATH[OP]), (PG, hx(4), PATH[PG])],
        )

    def test_invalid_property_is_a_parse_error(self):
        long_name = "A" * 62 + "Dir"
        self.assertGreater(len(long_name), 64)
        for value in (
            "../podval-gradle",
            "podval-gradle",
            "xml.Dir",
            "Dir",
            "1podvalGradleDir",
            long_name,
        ):
            text = "\n".join(
                [
                    f"repo: {OP}",
                    f"self: {PATH[OP]}",
                    "includes:",
                    f"  - repo: {PG}",
                    f"    path: {PATH[PG]}",
                    f"    property: {value}",
                    "",
                ]
            )
            with self.assertRaises(composites.ParseError) as caught:
                composites.parse_manifest(text)
            self.assertEqual(str(caught.exception), f"invalid property: {value}")

    def test_duplicate_property_is_a_parse_error(self):
        text = "\n".join(
            [
                f"repo: {OP}",
                f"self: {PATH[OP]}",
                "includes:",
                f"  - repo: {PG}",
                f"    path: {PATH[PG]}",
                "    property: podvalGradleDir",
                f"  - repo: {XML}",
                f"    path: {PATH[XML]}",
                "    property: podvalGradleDir",
                "",
            ]
        )
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "duplicate property: podvalGradleDir")

    def test_top_level_property_is_rejected(self):
        text = f"repo: {PG}\nself: {PATH[PG]}\nproperty: podvalGradleDir\nincludes: []\n"
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "unknown key: property")

    def test_owner_and_group_are_not_an_allow_list(self):
        manifest = composites.parse_manifest("repo: evil/xml\nself: Widgets/xml\nincludes: []\n")
        self.assertEqual(manifest.repo, "evil/xml")
        self.assertEqual(manifest.self_path, "Widgets/xml")

    def test_repo_with_three_segments_is_a_parse_error(self):
        text = "repo: evil/xml/extra\nself: Podval/xml\nincludes: []\n"
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "invalid repo: evil/xml/extra")

    def test_segment_charset_includes_digits_dot_underscore_and_hyphen(self):
        manifest = composites.parse_manifest(
            "repo: a1._-b/c2._-d\nself: e3._-f/g4._-h\nincludes: []\n"
        )
        self.assertEqual(manifest.repo, "a1._-b/c2._-d")
        self.assertEqual(manifest.self_path, "e3._-f/g4._-h")

    def test_empty_segment_is_a_parse_error(self):
        text = "repo: evil/\nself: Podval/xml\nincludes: []\n"
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "invalid repo: evil/")

    def test_character_outside_segment_charset_is_a_parse_error(self):
        text = "repo: evil/xml!\nself: Podval/xml\nincludes: []\n"
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "invalid repo: evil/xml!")

    def test_parent_path_is_a_parse_error(self):
        text = f"repo: {XML}\nself: ../xml\nincludes: []\n"
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertIn("../xml", str(caught.exception))

    def test_empty_includes_is_primary_only_in_every_mode(self):
        text = f"repo: {PG}\nself: {PATH[PG]}\nincludes: []\n"
        self.assertEqual(composites.parse_manifest(text).includes, [])
        manifests = {PG: text}
        head = hx(1)
        github_sha = hx(2)
        for mode, kwargs in (
            ("pins", {"primary_sha": head, "join_key": "feature-x"}),
            ("branch", {"primary_sha": head, "join_key": "feature-x", "default_branch": "master"}),
            (
                "weekly",
                {
                    "primary_sha": hx(99),
                    "triggering_repo": PG,
                    "ref": "",
                    "github_sha": github_sha,
                    "github_ref_name": "master",
                    "default_branch": "master",
                },
            ),
        ):
            fake = Fake({PG: hx(50), XML: hx(51)})
            plan = composites.walk(primary_repo=PG, manifests=manifests, ls_remote=fake, mode=mode, **kwargs)
            self.assertEqual(repos(plan), [PG], mode)
            self.assertEqual(plan.joined, [], mode)
            self.assertEqual(fake.calls, [], mode)
            expected = github_sha if mode == "weekly" else head
            self.assertEqual(plan.checkouts[0].sha, expected, mode)

    def test_other_flow_collections_fail_at_parse(self):
        for value in ("[dubinsky/xml]", "[a, b]", "{}", "{ }", "{a: 1}"):
            text = f"repo: {PG}\nself: {PATH[PG]}\nincludes: {value}\n"
            with self.assertRaises(composites.ParseError):
                composites.parse_manifest(text)

    def test_anchors_multiline_and_unknown_keys_fail_at_parse(self):
        samples = [
            f"repo: &id {XML}\nself: {PATH[XML]}\nincludes: []\n",
            f"repo: {XML}\nself: |\n  {PATH[XML]}\nincludes: []\n",
            f"repo: {XML}\nself: {PATH[XML]}\nnote: extra\nincludes: []\n",
        ]
        for text in samples:
            with self.assertRaises(composites.ParseError):
                composites.parse_manifest(text)
        include_note = (
            f"repo: {XML}\n"
            f"self: {PATH[XML]}\n"
            "includes:\n"
            f"  - repo: {PG}\n"
            f"    path: {PATH[PG]}\n"
            "    note: extra\n"
        )
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(include_note)
        self.assertEqual(str(caught.exception), "unknown key: note")

    def test_design_example_parses(self):
        text = """\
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
        manifest = composites.parse_manifest(text)
        self.assertEqual([item.repo for item in manifest.includes], [PG, SP, XML])
        self.assertEqual(
            [item.property for item in manifest.includes],
            ["podvalGradleDir", "sitePublisherDir", "xmlDir"],
        )

    def test_missing_property_is_a_parse_error(self):
        text = "\n".join(
            [
                f"repo: {OP}",
                f"self: {PATH[OP]}",
                "includes:",
                f"  - repo: {PG}",
                f"    path: {PATH[PG]}",
                "",
            ]
        )
        with self.assertRaises(composites.ParseError) as caught:
            composites.parse_manifest(text)
        self.assertEqual(str(caught.exception), "include is missing property")

    def test_edges_prints_manifest_and_includes(self):
        with tempfile.TemporaryDirectory() as directory:
            empty = os.path.join(directory, "empty.yml")
            opentorah = os.path.join(directory, "opentorah.yml")
            with open(empty, "w", encoding="utf-8") as handle:
                handle.write(render(PG, []))
            with open(opentorah, "w", encoding="utf-8") as handle:
                handle.write(
                    "repo: opentorah/opentorah\n"
                    "self: OpenTorah/opentorah.org\n"
                    "includes:\n"
                    "  - repo: dubinsky/podval-gradle\n"
                    "    path: Podval/podval-gradle\n"
                    "    property: podvalGradleDir\n"
                    "  - repo: dubinsky/site-publisher\n"
                    "    path: Podval/site-publisher\n"
                    "    property: sitePublisherDir\n"
                    "  - repo: dubinsky/xml\n"
                    "    path: Podval/xml\n"
                    "    property: xmlDir\n"
                )
            stdout = io.StringIO()
            with contextlib.redirect_stdout(stdout):
                composites.main(["composites.py", "edges", empty, opentorah])
        lines = stdout.getvalue().splitlines()
        self.assertEqual(
            lines,
            [
                f"M\t{empty}\t{PG}\t{PATH[PG]}",
                f"M\t{opentorah}\t{OP}\t{PATH[OP]}",
                f"E\t{opentorah}\t{PG}\t{PATH[PG]}\tpodvalGradleDir\t../../{PATH[PG]}",
                f"E\t{opentorah}\t{SP}\t{PATH[SP]}\tsitePublisherDir\t../../{PATH[SP]}",
                f"E\t{opentorah}\t{XML}\t{PATH[XML]}\txmlDir\t../../{PATH[XML]}",
            ],
        )

    def test_edges_parse_error_writes_no_stdout(self):
        with tempfile.TemporaryDirectory() as directory:
            good = os.path.join(directory, "good.yml")
            bad = os.path.join(directory, "bad.yml")
            with open(good, "w", encoding="utf-8") as handle:
                handle.write(render(PG, []))
            with open(bad, "w", encoding="utf-8") as handle:
                handle.write("repo: dubinsky/xml\nself:\tPodval/xml\nincludes: []\n")
            stdout = io.StringIO()
            stderr = io.StringIO()
            with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
                with self.assertRaises(SystemExit) as caught:
                    composites.main(["composites.py", "edges", good, bad])
        self.assertEqual(caught.exception.code, 1)
        self.assertEqual(stdout.getvalue(), "")
        self.assertEqual(stderr.getvalue(), f"{bad}: line 2: tabs are not allowed\n")

    def test_edges_does_not_run_git(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "composites.yml")
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(render(OP, [PG, SP, XML]))
            stdout = io.StringIO()
            with mock.patch("composites.subprocess.run") as run:
                with mock.patch.dict(os.environ, {}, clear=False):
                    os.environ.pop("GITHUB_WORKSPACE", None)
                    self.assertNotIn("GITHUB_WORKSPACE", os.environ)
                    with contextlib.redirect_stdout(stdout):
                        composites.main(["composites.py", "edges", path])
            run.assert_not_called()
        self.assertIn(f"M\t{path}\t{OP}\t{PATH[OP]}", stdout.getvalue())

    def test_ls_remote_exit_2_is_not_a_missing_branch(self):
        for mode, ref, kwargs in (
            ("branch", "refs/heads/feature-x", {"primary_sha": hx(1), "join_key": "feature-x", "default_branch": "master"}),
            (
                "weekly",
                "refs/heads/master",
                {
                    "primary_sha": hx(2),
                    "triggering_repo": PG,
                    "ref": "master",
                    "github_sha": hx(2),
                    "github_ref_name": "master",
                    "default_branch": "master",
                },
            ),
        ):
            fake = Fake({OP: hx(3)}, errors={PG: 2})
            with self.assertRaises(composites.WalkError) as caught:
                composites.walk(
                    primary_repo=OP,
                    manifests=closure(),
                    ls_remote=fake,
                    mode=mode,
                    **kwargs,
                )
            message = str(caught.exception)
            self.assertIn("https://github.com/dubinsky/podval-gradle.git", message)
            self.assertIn(ref, message)
            self.assertIn("exit code 2", message)
            self.assertNotIn("has no", message)
            self.assertNotIn(PG, [item.repo for item in caught.exception.checkouts])
            if mode == "branch":
                self.assertEqual(fake.calls, [(PG, "feature-x")])
                self.assertNotIn((PG, "master"), fake.calls)

    def test_weekly_absent_master_names_the_ref(self):
        fake = Fake({AR: hx(3)})
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=AR,
                manifests=closure(),
                ls_remote=fake,
                mode="weekly",
                triggering_repo=PG,
                ref="master",
                github_sha=hx(2),
                github_ref_name="master",
                default_branch="master",
            )
        self.assertEqual(str(caught.exception), f"{PG} has no refs/heads/master")

    def test_cap_refuses_a_ninth_repository(self):
        repos_in_chain = [f"dubinsky/n{index}" for index in range(9)]
        manifests = {}
        shas = {}
        for index, repo in enumerate(repos_in_chain):
            nxt = [] if index == len(repos_in_chain) - 1 else [repos_in_chain[index + 1]]
            body = [f"repo: {repo}", f"self: Podval/n{index}"]
            if nxt:
                body.extend(
                    [
                        "includes:",
                        f"  - repo: {nxt[0]}",
                        f"    path: Podval/n{index + 1}",
                        "    property: podvalGradleDir",
                    ]
                )
            else:
                body.append("includes: []")
            manifests[repo] = "\n".join(body) + "\n"
            shas[repo] = hx(60 + index)
        manifest = composites.parse_manifest(manifests[repos_in_chain[0]])
        state = composites.init_state(manifest, shas[repos_in_chain[0]], "weekly", "master")

        def load(repo: str, _path: str):
            return manifests.get(repo)

        with self.assertRaises(composites.WalkError) as caught:
            while not state.done:
                composites.advance(state, load, Fake(shas), cap=composites.CHECKOUT_CAP)
        self.assertIn("9th", str(caught.exception))
        self.assertEqual([item.repo for item in caught.exception.checkouts], repos_in_chain[:8])
        self.assertNotIn(repos_in_chain[8], [item.repo for item in caught.exception.checkouts])

    def test_advance_reads_the_workspace_manifest_with_repo_and_path(self):
        with tempfile.TemporaryDirectory() as workspace:
            for repo in (XML, PG):
                directory = os.path.join(workspace, PATH[repo], ".podval")
                os.makedirs(directory)
                with open(os.path.join(directory, "composites.yml"), "w", encoding="utf-8") as handle:
                    handle.write(render(repo, INCLUDES[repo]))
            manifest = composites.parse_manifest(render(XML, INCLUDES[XML]))
            state = composites.init_state(manifest, hx(1), "weekly", "master")
            with mock.patch.dict(os.environ, {"GITHUB_WORKSPACE": workspace}):
                checkout = composites.advance(state, composites._workspace_manifest, Fake({PG: hx(2)}))
                done = composites.advance(state, composites._workspace_manifest, Fake({PG: hx(2)}))
        self.assertEqual(checkout.repo, PG)
        self.assertEqual(checkout.path, PATH[PG])
        self.assertIsNone(done)
        self.assertTrue(state.done)
        self.assertEqual([item.repo for item in state.checkouts], [XML, PG])

    def test_primary_manifest_accepts_equal_repos_and_the_canonical_repo(self):
        composites.check_primary_manifest(SJ, SJ)
        composites.check_primary_manifest(SJ, SJ, "")
        composites.check_primary_manifest(SJ, "lolgab/scalajs-gradle", SJ)

    def test_primary_manifest_rejects_a_different_allowlisted_repo_on_a_fork(self):
        with self.assertRaises(composites.WalkError) as caught:
            composites.check_primary_manifest(PG, "lolgab/scalajs-gradle", SJ)
        self.assertEqual(
            str(caught.exception),
            f"manifest repo {PG} does not match lolgab/scalajs-gradle or {SJ}",
        )

    def test_primary_manifest_rejects_a_same_repository_mismatch_without_canonical(self):
        with self.assertRaises(composites.WalkError) as caught:
            composites.check_primary_manifest(PG, SJ)
        self.assertEqual(str(caught.exception), f"manifest repo {PG} does not match {SJ}")

    def test_primary_manifest_rejects_when_canonical_repo_is_empty(self):
        with self.assertRaises(composites.WalkError) as caught:
            composites.check_primary_manifest(SJ, "lolgab/scalajs-gradle", "")
        self.assertEqual(
            str(caught.exception),
            f"manifest repo {SJ} does not match lolgab/scalajs-gradle",
        )

    def test_fork_owner_parses(self):
        manifest = composites.parse_manifest(
            "repo: lolgab/scalajs-gradle\nself: Podval/scalajs-gradle\nincludes: []\n"
        )
        self.assertEqual(manifest.repo, "lolgab/scalajs-gradle")

    def test_walk_rejects_a_fork_head_even_when_the_manifest_is_allowlisted(self):
        fork = "lolgab/scalajs-gradle"
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=fork,
                manifests={fork: render(SJ, [])},
                ls_remote=Fake(),
                mode="branch",
                primary_sha=hx(5),
                join_key="feature-x",
                default_branch="master",
            )
        self.assertEqual(str(caught.exception), f"manifest repo {SJ} does not match {fork}")

    def test_advance_rejects_a_dependency_manifest_repo_mismatch(self):
        xml_sha = hx(4)
        manifests = {
            SP: render(SP, [XML]),
            XML: f"repo: {PG}\nself: {PATH[XML]}\nincludes: []\n",
        }
        fake = Fake({XML: xml_sha})
        with self.assertRaises(composites.WalkError) as caught:
            composites.walk(
                primary_repo=SP,
                manifests=manifests,
                ls_remote=fake,
                mode="branch",
                primary_sha=hx(1),
                join_key="feature-x",
                default_branch="master",
            )
        self.assertEqual(str(caught.exception), f"manifest repo {PG} does not match {XML}")
        scheduled = [item for item in caught.exception.checkouts if item.repo == XML]
        self.assertEqual(scheduled, [composites.Checkout(XML, xml_sha, PATH[XML], "feature-x")])
        self.assertEqual(fake.calls, [(XML, "feature-x")])
        self.assertNotIn(PG, [item.repo for item in caught.exception.checkouts])

    def test_fork_primary_is_visited_as_the_canonical_repo(self):
        composites.check_primary_manifest(SJ, "lolgab/scalajs-gradle", SJ)
        manifest = composites.parse_manifest(render(SJ, [PG]))
        head = hx(5)
        state = composites.init_state(manifest, head, "branch", "feature-x")
        self.assertIn(SJ, state.visited)
        self.assertNotIn("lolgab/scalajs-gradle", state.visited)
        self.assertEqual(state.checkouts[0], composites.Checkout(SJ, head, PATH[SJ], "event"))
        calls = []

        def load(repo: str, _path: str) -> str:
            self.assertEqual(repo, PG)
            return render(PG, [SJ])

        def ls_remote(repo: str, branch: str) -> str:
            calls.append((repo, branch))
            if repo in (SJ, "lolgab/scalajs-gradle"):
                self.fail(repo)
            return hx(8)

        first = composites.advance(state, load, ls_remote)
        second = composites.advance(state, load, ls_remote)
        self.assertEqual(first, composites.Checkout(PG, hx(8), PATH[PG], "feature-x"))
        self.assertIsNone(second)
        self.assertEqual(calls, [(PG, "feature-x")])
        self.assertNotIn((PG, "master"), calls)
        self.assertEqual([item.repo for item in state.checkouts], [SJ, PG])
        self.assertEqual(state.checkouts[0].sha, head)
        self.assertNotEqual(state.checkouts[0].sha, hx(8))

        master_sha = hx(9)
        fallback = composites.init_state(manifest, head, "branch", "feature-x")
        fallback_calls = []

        def ls_remote_absent(repo: str, branch: str):
            fallback_calls.append((repo, branch))
            if repo in (SJ, "lolgab/scalajs-gradle"):
                self.fail(repo)
            if branch == "feature-x":
                return None
            if branch == "master":
                return master_sha
            self.fail(branch)

        checked_out = composites.advance(fallback, load, ls_remote_absent)
        done = composites.advance(fallback, load, ls_remote_absent)
        self.assertEqual(fallback_calls, [(PG, "feature-x"), (PG, "master")])
        self.assertEqual(checked_out, composites.Checkout(PG, master_sha, PATH[PG], "master"))
        self.assertIsNone(done)
        self.assertEqual(fallback.joined, [])
        self.assertNotIn("lolgab/scalajs-gradle", [repo for repo, _branch in fallback_calls])


class ActionHelperTest(unittest.TestCase):
    def test_git_ls_remote_is_unauthenticated(self):
        completed = subprocess.CompletedProcess(args=[], returncode=0, stdout=hx(4) + "\trefs/heads/master\n", stderr="")
        with mock.patch.dict(os.environ, {"GIT_ASKPASS": "print-secret"}, clear=False):
            with mock.patch("composites.subprocess.run", return_value=completed) as run:
                found = composites.git_ls_remote("dubinsky/xml", "master")
        self.assertEqual(found, hx(4))
        argv = run.call_args.args[0]
        self.assertEqual(
            argv,
            [
                "git",
                "-c",
                "credential.helper=",
                "-c",
                "http.extraheader=",
                "ls-remote",
                "https://github.com/dubinsky/xml.git",
                "refs/heads/master",
            ],
        )
        self.assertNotIn("GIT_ASKPASS", run.call_args.kwargs["env"])
        self.assertNotIn("print-secret", argv)
        self.assertNotIn("@", argv[-2])

    def test_git_ls_remote_exit_codes(self):
        def run(returncode, stdout):
            completed = subprocess.CompletedProcess(args=[], returncode=returncode, stdout=stdout, stderr="nope")
            with mock.patch("composites.subprocess.run", return_value=completed):
                return composites.git_ls_remote("dubinsky/xml", "master")

        self.assertIsNone(run(0, ""))
        with self.assertRaises(composites.RemoteError) as caught:
            run(2, "")
        self.assertEqual(caught.exception.code, 2)
        with self.assertRaises(composites.WalkError):
            run(0, hx(1) + "\trefs/heads/master\n" + hx(2) + "\trefs/heads/master\n")

    def test_checked_out_output_uses_heredoc(self):
        with tempfile.TemporaryDirectory() as directory:
            path = os.path.join(directory, "output")
            composites.write_github_output("checked-out", "a\tb\tc\nd\te\tf", path)
            composites.write_github_output("mode", "pins", path)
            with open(path, encoding="utf-8") as handle:
                text = handle.read()
        self.assertEqual(text, "checked-out<<EOF\na\tb\tc\nd\te\tf\nEOF\nmode=pins\n")

    def test_path_must_stay_in_the_workspace(self):
        with tempfile.TemporaryDirectory() as workspace:
            composites.assert_within_workspace(workspace, "Podval/xml")
            with self.assertRaises(composites.WalkError):
                composites.assert_within_workspace(workspace, "../outside")
            with self.assertRaises(composites.WalkError):
                composites.assert_within_workspace(workspace, "/etc/passwd")

    def test_read_primary_rejects_symlink_escaping_workspace(self):
        with tempfile.TemporaryDirectory() as outer:
            outside = os.path.join(outer, "outside.yml")
            with open(outside, "w", encoding="utf-8") as handle:
                handle.write(f"repo: {XML}\nself: Podval/xml\nincludes: []\n")
            workspace = os.path.join(outer, "workspace")
            runner_temp = os.path.join(outer, "temp")
            os.makedirs(os.path.join(workspace, ".podval-scratch", ".podval"))
            os.makedirs(runner_temp)
            os.symlink(
                outside,
                os.path.join(workspace, ".podval-scratch", ".podval", "composites.yml"),
            )
            env = {
                "GITHUB_WORKSPACE": workspace,
                "RUNNER_TEMP": runner_temp,
            }
            with mock.patch.dict(os.environ, env, clear=False):
                composites._write_state(
                    composites._dump_preflight_state(
                        composites.PreflightState(
                            mode="pins",
                            join_key="master",
                            primary_repo=XML,
                            primary_sha=hx(1),
                            primary_ref="event",
                            canonical_repo="",
                        )
                    )
                )
                with self.assertRaises(composites.WalkError) as caught:
                    composites._cmd_read_primary()
            self.assertIn("path escapes the workspace", str(caught.exception))

    def test_preflight_rejects_an_existing_git_dir_before_ls_remote(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            os.mkdir(os.path.join(workspace, ".git"))
            with self.assertRaises(composites.WalkError) as caught:
                composites.preflight(_env(workspace, mode="weekly", repository=XML, ref="master"), ls_remote)
        self.assertIn(".git exists", str(caught.exception))
        self.assertEqual(calls, [])

    def test_preflight_weekly_same_repo_ref_is_before_ls_remote(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            with self.assertRaises(composites.WalkError) as caught:
                composites.preflight(
                    _env(workspace, mode="weekly", repository=PG, ref="master", ref_name="master"),
                    ls_remote,
                )
        self.assertIn("do not pass ref", str(caught.exception))
        self.assertEqual(calls, [])

    def test_preflight_weekly_other_repository_uses_ls_remote(self):
        def ls_remote(repo, branch):
            self.assertEqual((repo, branch), (XML, "master"))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            result = composites.preflight(
                _env(workspace, mode="weekly", repository=XML, ref="master", sha=hx(9)),
                ls_remote,
            )
        self.assertEqual(result.primary_sha, hx(4))
        self.assertEqual(result.primary_ref, "master")
        self.assertEqual(result.primary_repo, XML)
        self.assertEqual(result.mode, "weekly")
        self.assertNotEqual(result.primary_sha, hx(9))

    def test_preflight_pull_request_uses_the_head_and_ignores_repository_input(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            result = composites.preflight(
                _env(
                    workspace,
                    event="pull_request",
                    mode="auto",
                    repository=XML,
                    sha=hx(9),
                    ref_name="7/merge",
                    head_ref="feature-x",
                    pr_repo=OP,
                    pr_sha=hx(5),
                ),
                ls_remote,
            )
        self.assertEqual(result.primary_repo, OP)
        self.assertEqual(result.primary_sha, hx(5))
        self.assertEqual(result.mode, "branch")
        self.assertEqual(result.join_key, "feature-x")
        self.assertEqual(result.canonical_repo, "")
        self.assertEqual(calls, [])

    def test_preflight_fork_pull_request_records_canonical_repo_and_keeps_the_head(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            result = composites.preflight(
                _env(
                    workspace,
                    event="pull_request",
                    github_repository=SJ,
                    pr_repo="lolgab/scalajs-gradle",
                    pr_fork="true",
                    pr_sha=hx(5),
                    sha=hx(9),
                    repository=XML,
                    head_ref="feature-x",
                ),
                ls_remote,
            )
        self.assertEqual(result.primary_repo, "lolgab/scalajs-gradle")
        self.assertNotEqual(result.primary_repo, XML)
        self.assertNotEqual(result.primary_repo, SJ)
        self.assertEqual(result.primary_sha, hx(5))
        self.assertNotEqual(result.primary_sha, hx(9))
        self.assertEqual(result.canonical_repo, SJ)
        self.assertNotEqual(result.canonical_repo, XML)
        self.assertEqual(calls, [])

    def test_preflight_same_repository_pull_request_leaves_canonical_repo_empty(self):
        with tempfile.TemporaryDirectory() as workspace:
            for pr_fork in ("false", "true"):
                result = composites.preflight(
                    _env(
                        workspace,
                        event="pull_request",
                        github_repository=SJ,
                        pr_repo=SJ,
                        pr_fork=pr_fork,
                        pr_sha=hx(5),
                        head_ref="feature-x",
                    ),
                    Fake(),
                )
                self.assertEqual(result.canonical_repo, "", pr_fork)
                self.assertEqual(result.primary_repo, SJ, pr_fork)

    def test_preflight_fork_flag_other_than_true_leaves_canonical_repo_empty(self):
        with tempfile.TemporaryDirectory() as workspace:
            for pr_fork in ("", "false", "True", "1", "yes"):
                result = composites.preflight(
                    _env(
                        workspace,
                        event="pull_request",
                        github_repository=SJ,
                        pr_repo="lolgab/scalajs-gradle",
                        pr_fork=pr_fork,
                        pr_sha=hx(5),
                        head_ref="feature-x",
                    ),
                    Fake(),
                )
                self.assertEqual(result.canonical_repo, "", pr_fork)
                self.assertEqual(result.primary_repo, "lolgab/scalajs-gradle", pr_fork)

    def test_preflight_push_ignores_a_fork_flag(self):
        with tempfile.TemporaryDirectory() as workspace:
            result = composites.preflight(
                _env(
                    workspace,
                    event="push",
                    pr_fork="true",
                    pr_repo="lolgab/scalajs-gradle",
                    repository=SJ,
                    sha=hx(9),
                ),
                Fake(),
            )
        self.assertEqual(result.primary_repo, SJ)
        self.assertNotEqual(result.primary_repo, "lolgab/scalajs-gradle")
        self.assertEqual(result.canonical_repo, "")

    def test_preflight_push_of_default_branch_is_source(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        with tempfile.TemporaryDirectory() as workspace:
            master = composites.preflight(
                _env(workspace, event="push", mode="auto", repository=PG, sha=hx(7), ref_name="master"),
                ls_remote,
            )
            feature = composites.preflight(
                _env(workspace, event="push", mode="auto", repository=PG, sha=hx(7), ref_name="feature-x"),
                ls_remote,
            )
        self.assertEqual(master.mode, "source")
        self.assertEqual(master.primary_sha, hx(7))
        self.assertEqual(master.primary_ref, "event")
        self.assertEqual(feature.mode, "branch")
        self.assertEqual(feature.join_key, "feature-x")
        self.assertEqual(feature.primary_ref, "event")
        self.assertEqual(calls, [])

    def test_preflight_empty_join_key_is_not_pins(self):
        calls = []

        def ls_remote(repo, branch):
            calls.append((repo, branch))
            return hx(4)

        for default in ("", "master"):
            with tempfile.TemporaryDirectory() as workspace:
                with self.assertRaises(composites.WalkError) as caught:
                    composites.preflight(
                        _env(
                            workspace,
                            event="push",
                            mode="branch",
                            repository=PG,
                            sha=hx(7),
                            ref_name="",
                            default_branch=default,
                        ),
                        ls_remote,
                    )
            self.assertEqual(str(caught.exception), "join key is empty")
        self.assertEqual(calls, [])

    def test_repository_manifest_parses(self):
        root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
        with open(os.path.join(root, ".podval", "composites.yml"), encoding="utf-8") as handle:
            manifest = composites.parse_manifest(handle.read())
        self.assertEqual(manifest.repo, PG)
        self.assertEqual(manifest.self_path, PATH[PG])
        self.assertEqual(manifest.includes, [])

    def test_shared_corpus_matches_expected_results(self):
        root = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
        directory = os.path.join(root, "src", "test", "resources", "composites-manifest")
        self.assertTrue(os.path.isdir(directory), directory)
        # Fixture order is the sorted file name, not directory listing order.
        names = sorted(name for name in os.listdir(directory) if name.endswith(".yml"))
        self.assertTrue(names, directory)
        for name in names:
            manifest_path = os.path.join(directory, name)
            expect_path = os.path.join(directory, name[: -len(".yml")] + ".expect")
            self.assertTrue(os.path.isfile(expect_path), expect_path)
            # Read bytes so CR and CRLF reach parse_manifest. Text-mode open()
            # translates those line breaks to LF before the parser sees them.
            with open(manifest_path, "rb") as handle:
                text = handle.read().decode("utf-8")
            with open(expect_path, "rb") as handle:
                expect_text = handle.read().decode("utf-8")
            # Expect files use LF. str.splitlines() would also split on NEL in a message.
            if expect_text.endswith("\n"):
                expect_text = expect_text[:-1]
            lines = expect_text.split("\n")
            self.assertTrue(lines, expect_path)
            if lines[0] == "ok":
                parsed = composites.parse_manifest(text)
                self.assertEqual(parsed.repo, _corpus_field(lines, "repo: "), name)
                self.assertEqual(parsed.self_path, _corpus_field(lines, "self: "), name)
                self.assertEqual(
                    [(item.repo, item.path, item.property) for item in parsed.includes],
                    _corpus_includes(lines),
                    name,
                )
            else:
                self.assertEqual(lines[0], "err", expect_path)
                self.assertEqual(len(lines), 2, expect_path)
                with self.assertRaises(composites.ParseError) as caught:
                    composites.parse_manifest(text)
                self.assertEqual(str(caught.exception), lines[1], name)


def _corpus_field(lines: list[str], prefix: str) -> str:
    for line in lines:
        if line.startswith(prefix):
            return line[len(prefix) :]
    raise AssertionError(f"missing {prefix}")


def _corpus_includes(lines: list[str]) -> list[tuple[str, str, str]]:
    includes = []
    for line in lines:
        if not line.startswith("include: "):
            continue
        parts = line[len("include: ") :].split("\t")
        if len(parts) != 3:
            raise AssertionError(line)
        includes.append((parts[0], parts[1], parts[2]))
    return includes


def _env(
    workspace: str,
    *,
    event: str = "schedule",
    mode: str = "auto",
    repository: str = PG,
    ref: str = "",
    sha: str = "",
    ref_name: str = "master",
    head_ref: str = "",
    pr_repo: str = "",
    pr_sha: str = "",
    default_branch: str = "master",
    github_repository: str = PG,
    pr_fork: str = "",
) -> dict[str, str]:
    return {
        "GITHUB_WORKSPACE": workspace,
        "GITHUB_EVENT_NAME": event,
        "GITHUB_REPOSITORY": github_repository,
        "GITHUB_SHA": sha,
        "GITHUB_REF_NAME": ref_name,
        "GITHUB_HEAD_REF": head_ref,
        "INPUT_MODE": mode,
        "INPUT_REPOSITORY": repository,
        "INPUT_REF": ref,
        "INPUT_BRANCH": "",
        "DEFAULT_BRANCH": default_branch,
        "PR_HEAD_SHA": pr_sha,
        "PR_HEAD_REPO": pr_repo,
        "PR_HEAD_FORK": pr_fork,
    }


class ActionYamlTest(unittest.TestCase):
    def test_fetch_depth_defaults_to_1_and_primary_checkouts_use_it(self) -> None:
        path = os.path.join(os.path.dirname(__file__), "action.yml")
        with open(path, encoding="utf-8") as handle:
            text = handle.read()
        self.assertIn("fetch-depth:\n", text)
        self.assertIn("default: 1", text.split("fetch-depth:", 1)[1].split("outputs:", 1)[0])
        self.assertEqual(text.count("fetch-depth: ${{ inputs.fetch-depth }}"), 2)
        self.assertEqual(text.count("fetch-depth: 1"), 7)


if __name__ == "__main__":
    unittest.main()
