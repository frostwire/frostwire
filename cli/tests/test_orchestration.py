# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Exercise the release command with all external effects replaced."""
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch, call

from scripts import release as r


class OrchestrationTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.work = Path(temp.name)
        self.original_confirm = r.confirm
        self.tag = "fw-v1.0.0"
        self.sha = "a" * 40
        for name in ("run", "api", "gh", "preflight", "registry_checksum", "draft", "verify_files", "confirm", "link_blog"):
            obj = patch.object(r, name)
            setattr(self, name, obj.start())
            self.addCleanup(obj.stop)
        self.api.return_value = {"sha": self.sha}
        self.gh.return_value = "[]"
        self.registry_checksum.return_value = None
        self.run.side_effect = self.command

    def command(self, *args):
        if args[:2] == ("git", "rev-parse"):
            return self.sha
        if args[:2] == ("git", "remote"):
            return "git@github.com:" + args[-1].replace("origin", "frostwire") + "/frostwire.git"
        return ""

    def prepare(self):
        return r.prepare(self.work, "1.0.0", self.tag, "title", self.sha, False)

    @patch.object(r, "wait_for_run", return_value="101")
    def test_full_path_and_confirmation_order(self, wait):
        self.assertEqual(self.prepare(), "publish")
        self.assertEqual([c.args[0] for c in wait.call_args_list],
                         ["cli-ci.yml", "cli-audit.yml", "cli-release.yml"])
        wait.assert_called_with("cli-release.yml", self.sha, self.tag, tag_build=True)
        self.assertEqual(self.confirm.call_count, 2)
        self.assertIn(call("git", "tag", self.tag, self.sha), self.run.call_args_list)
        self.assertEqual([c.args[2] for c in self.run.call_args_list if c.args[:2] == ("git", "push")],
                         ["origin", "gubatron"])
        self.draft.assert_called_once_with(self.work, self.tag, "title", "101", self.sha)

    def test_resume_draft_or_public_without_signing(self):
        for draft, phase in [(True, "publish"), (False, "sync")]:
            self.gh.return_value = json.dumps([dict(tagName=self.tag, isDraft=draft)])
            self.assertEqual(self.prepare(), phase)
        self.preflight.assert_not_called()
        self.draft.assert_not_called()
        self.assertEqual(self.confirm.call_count, 2)

    def test_wrong_remote_tag_never_pushes(self):
        self.run.side_effect = lambda *a: ("wrong" if a[:2] == ("git", "ls-remote") and
                                         a[3] == "gubatron" else self.command(*a))
        with self.assertRaises(SystemExit):
            r.ensure_tags(self.tag, self.sha)
        self.confirm.assert_not_called()
        self.assertFalse(any(c.args[:2] == ("git", "push") for c in self.run.call_args_list))

    def test_partial_push_resumes_only_missing_remote(self):
        ref = "refs/tags/" + self.tag
        self.run.side_effect = lambda *a: (self.sha + "\t" + ref if a[:2] == ("git", "ls-remote") and
                                         a[3] == "origin" else self.command(*a))
        r.ensure_tags(self.tag, self.sha)
        self.assertEqual([c.args[2] for c in self.run.call_args_list if c.args[:2] == ("git", "push")],
                         ["gubatron"])

    def test_credential_failure_stops_before_tag(self):
        self.preflight.side_effect = SystemExit("no token")
        with self.assertRaises(SystemExit):
            self.prepare()
        self.confirm.assert_not_called()
        self.draft.assert_not_called()

    @patch.object(r.time, "sleep")
    def test_watch_only_successful_tag_push(self, sleep):
        job = dict(head_sha=self.sha, head_branch=self.tag, event="push", status="in_progress",
                   id=321, path=".github/workflows/cli-release.yml")
        self.api.side_effect = [{"workflow_runs": [dict(job, event="workflow_dispatch")]},
                                {"workflow_runs": [job]}, dict(job, conclusion="success")]
        self.assertEqual(r.wait_for_run("cli-release.yml", self.sha, self.tag, True), "321")
        sleep.assert_called_once()
        self.run.assert_called_once_with("gh", "run", "watch", "321", "--repo", r.REPO,
                                         "--interval", "30", "--exit-status")

    def test_failed_gate_stops_before_tag(self):
        self.api.side_effect = [{"sha": self.sha}, {"workflow_runs": [
            dict(head_sha=self.sha, head_branch="master", event="push", status="completed",
                 id=99, conclusion="failure")]}]
        with self.assertRaises(SystemExit):
            self.prepare()
        self.confirm.assert_not_called()

    def test_changed_checkout_stops_before_preflight(self):
        self.run.side_effect = None
        self.run.return_value = "other"
        with self.assertRaises(SystemExit):
            self.prepare()
        self.preflight.assert_not_called()

    @patch("builtins.input", return_value="no")
    def test_confirmation_rejects_wrong_tag(self, prompt):
        with self.assertRaises(SystemExit):
            self.original_confirm(self.tag, "Publish")

    @patch.object(r, "wordpress")
    @patch.object(r, "website")
    @patch.object(r, "verify_install")
    @patch.object(r, "publish_crate")
    @patch.object(r, "publish_docs")
    @patch.object(r, "wp_token", return_value="fake")
    @patch.object(r, "wait_for_run", return_value="101")
    def test_release_entrypoint(self, wait, token, docs, crate, install, site, blog):
        import sys
        (self.work / "releases").mkdir()
        (self.work / "releases/1.0.0.txt").write_text("fw 1.0.0\n\nExample")
        (self.work / "releases/1.0.0.png").write_bytes(b"\x89PNG\r\n\x1a\n")
        (self.work / "Cargo.toml").write_text('[package]\nversion = "1.0.0"')
        (self.work / "changelog.txt").write_text("1.0.0 2026-12-16\n - New")
        home = self.work / "home"
        with patch.object(r, "ROOT", self.work), patch.object(Path, "home", return_value=home), \
                patch.object(sys, "argv", ["fw", "release", "--version", "1.0.0"]):
            r.main()
        output = home / "Downloads/FrostWire-CLI-Releases/fw-v1.0.0"
        self.assertFalse((self.work / ".release").exists())
        self.assertTrue((output / "release.md").is_file())
        self.assertIn('src="1.0.0.png"', (output / "blog.html").read_text())
        self.assertEqual((output / "1.0.0.png").read_bytes(), (self.work / "releases/1.0.0.png").read_bytes())
        docs.assert_called_once_with("1.0.0", self.sha)
        self.gh.assert_any_call("edit", self.tag, "--draft=false", "--latest=false")
        crate.assert_called_once_with("1.0.0", self.sha)
        install.assert_called_once_with("1.0.0")
        site.assert_called_once_with("1.0.0")
        blog.assert_called_once()
