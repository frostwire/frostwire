# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Offline tests for the maintainer's release tooling."""
import io
import json
from pathlib import Path
import tempfile
import unittest
import zipfile
from unittest.mock import patch
from urllib.error import HTTPError
from urllib.parse import parse_qs

from scripts import release


class ReleaseTest(unittest.TestCase):
    def test_only_current_changelog_and_escaped_article(self):
        changes = "1.2.1 2026-12-16\n - feature: current\n1.1.0 2026-11-01\n - fix: older"
        article = "FrostWire 1.2.1\n\nTry fw download <magnet>"
        _, notes, blog = release.notes("1.2.1", changes, article)
        self.assertIn("/fw-v1.2.1/cli/releases/1.2.1.png", notes)
        self.assertIn("current", notes)
        self.assertNotIn("older", notes)
        self.assertIn("&lt;magnet&gt;", blog)
        self.assertIn("releases/tag/fw-v1.2.1", blog)
        for header in ("UNRELEASED 1.2.0", "1.1.0 2026-12-16"):
            with self.assertRaises(SystemExit):
                release.notes("1.2.0", header + "\n - feature: current", article)

    def test_build_sequence_survives_minor_and_major_changes(self):
        def render(version, previous):
            log = f"{version} 2027-01-07\n - new\n{previous} 2026-12-31\n - previous"
            return release.notes(version, log, f"FrostWire CLI {version}\n\nNew release")
        for version in ("0.1.6", "0.2.6", "1.0.6"):
            render(version, "0.1.5")
        render("1.0.100", "0.9.99")
        for version in ("0.2.0", "1.0.0", "0.1.5", "0.1.7", "0.0.6"):
            with self.assertRaisesRegex(SystemExit, "MAJOR.MINOR.6"):
                render(version, "0.1.5")

    def test_article_links_are_https_and_escape_the_label_and_url(self):
        self.assertEqual(release.blog_block("[A & B](https://example.org/?a=1&b=2)"),
                         '<p><a href="https://example.org/?a=1&amp;b=2">A &amp; B</a></p>')
        self.assertNotIn("<a ", release.blog_block("[link](javascript:alert)"))
        self.assertNotIn("<a ", release.blog_block("`[label](https://example.org/)`"))
        self.assertNotIn('href="https://example.org/"', release.blog_block('[x](https://example.org/"oops)'))

    def test_a_list_in_the_story_stays_a_list(self):
        self.assertEqual(release.blog_block("- use `fw`\n- a < b"),
                         "<ul><li>use <code>fw</code></li><li>a &lt; b</li></ul>")
        self.assertEqual(release.blog_block("- one\nnot a list"), "<p>- one\nnot a list</p>")

    def test_python_without_certificates_gets_those_of_the_system(self):
        with patch.object(release.ssl, "create_default_context") as context, \
                patch.object(release.Path, "exists", return_value=True):
            for own, expected in (([], "/etc/ssl/cert.pem"), ([{}], None)):
                context.return_value.get_ca_certs.return_value = own
                with patch.dict(release.os.environ, clear=True):
                    release.trust_system_certificates()
                    self.assertEqual(release.os.environ.get("SSL_CERT_FILE"), expected)

    def test_only_successful_tag_build_of_exact_commit(self):
        run = dict(path=".github/workflows/cli-release.yml", head_branch="fw-v1.2.0",
                   head_sha="abc", event="push", conclusion="success")
        release.verify_run(run, "fw-v1.2.0", "abc")
        for key in run:
            with self.subTest(key=key), self.assertRaises(SystemExit):
                release.verify_run({**run, key: "other"}, "fw-v1.2.0", "abc")

    def test_the_builds_are_tried_before_the_tag(self):
        workflow = Path(__file__).parents[2] / ".github/workflows/cli-release.yml"
        triggers = workflow.read_text().split("\npermissions:")[0]
        for trigger in ("  schedule:\n", "    branches: [master]\n", "    tags: ['fw-v*']\n",
                        "    paths:"):
            self.assertIn(trigger, triggers)
        for file in ("cli/Cargo.toml", "cli/Cargo.lock", "cli/build.rs", "cli/Makefile",
                     ".github/workflows/cli-release.yml"):
            self.assertIn(f"- {file}\n", triggers)

    def test_site_change_is_scoped_and_repeatable(self):
        config = "$FW_CLI_VERSION = '';\n$TELLURIDE_BUILD = '52';\n"
        new = release.update_config(config, "1.10.0")
        self.assertEqual(new, config.replace("''", "'1.10.0'"))
        self.assertEqual(new, release.update_config(new, "1.10.0"))
        for bad in ("", new, config * 2):
            with self.assertRaises(SystemExit):
                release.update_config(bad, "1.9.0")

    def test_unix_zips_keep_the_exact_signed_executable(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name in release.ASSETS:
                (root / name).write_bytes(name.encode())
            release.package_unix(root)
            self.assertEqual(len(release.ARCHIVES), 4)
            for name in release.ARCHIVES:
                with zipfile.ZipFile(root / name) as archive:
                    self.assertEqual(archive.namelist(), ["fw"])
                    self.assertEqual(archive.getinfo("fw").external_attr >> 16, 0o100755)
                    self.assertEqual(archive.read("fw"), name[:-4].encode())
            (root / "fw_linux.arm64").write_bytes(b"other")
            with self.assertRaisesRegex(SystemExit, "Wrong executable"):
                release.verify_unix(root)
            with zipfile.ZipFile(root / "fw_linux.arm64.zip", "a") as archive:
                archive.writestr("extra", b"unexpected")
            with self.assertRaisesRegex(SystemExit, "Unexpected contents"):
                release.verify_unix(root)

    def test_downloads_must_match_local_signed_files_even_if_checksums_replaced(self):
        with tempfile.TemporaryDirectory() as folder:
            work = Path(folder)
            def fixtures(path):
                for name in release.ASSETS:
                    (path / name).write_bytes(name.encode())
                (path / release.CHECKSUMS).write_text(release.checksums(path))
                release.package_unix(path)
            with self.assertRaises(SystemExit):
                release.checksums(work)
            fixtures(work)
            def github(action, *args):
                if action == "view":
                    return json.dumps(dict(isDraft=True, isPrerelease=False,
                                           assets=[dict(name=n) for n in release.RELEASE_FILES]))
                self.assertEqual(action, "download")
                dest = Path(args[-1])
                fixtures(dest)
                if modified:
                    (dest / "fw.exe").write_bytes(b"different")
                    (dest / release.CHECKSUMS).write_text(release.checksums(dest))
            with patch.object(release, "gh", github):
                modified = False
                release.verify_files(work, "fw-v1.2.0", False)
                modified = True
                with self.assertRaises(SystemExit):
                    release.verify_files(work, "fw-v1.2.0", False)

    @patch.dict("os.environ", FW_WORDPRESS_TOKEN="fake")
    @patch("urllib.request.urlopen")
    @patch.object(release, "run")
    @patch.object(release, "featured_media", return_value=42)
    def test_blog_post_is_published_once(self, media, command, request):
        post = dict(ID=7, featured_image="https://example.org/cover.png", post_thumbnail={"ID": 42}, status="publish", slug="frostwire-cli-1-2-0", title="New fw", URL="http://blog.frostwire.com/example")
        request.side_effect = [HTTPError("test", 404, "missing", {}, io.BytesIO(b'{"error":"unknown_post"}')),
                               io.BytesIO(json.dumps(post).encode()), io.BytesIO(json.dumps(post).encode())]
        for _ in range(2):
            release.wordpress("1.2.0", "New fw", "body")
        calls = [call.args[0] for call in request.call_args_list]
        self.assertEqual(["GET", "POST", "GET"], [req.get_method() for req in calls])
        self.assertEqual(["publish"], parse_qs(calls[1].data.decode())["status"])
        media.assert_called_once()
        self.assertEqual(["42"], parse_qs(calls[1].data.decode())["featured_image"])
        self.assertEqual(release.POSTS + "new", calls[1].full_url)
        buttons = [c.args for c in command.call_args_list if c.args[0].endswith("bin/blog-x-share")]
        self.assertEqual([("post", "7", "--apply")] * 2, [args[1:] for args in buttons])
        fetched = [c.args[-1] for c in command.call_args_list if c.args[0] == "curl"]
        self.assertIn("https://blog.frostwire.com/example", fetched, "WordPress answers with http addresses")

    @patch.object(release, "gh")
    def test_release_notes_link_to_the_blog_post_once(self, github):
        notes = {"body": "Text\n\n[Downloads](https://www.frostwire.com/downloads#fw) · guide\n"}
        written = []
        def fake(*args):
            if args[0] == "view":
                return json.dumps(notes)
            self.assertEqual(("edit", "fw-v1.2.0", "--notes-file"), args[:3])
            notes["body"] = Path(args[3]).read_text()
            written.append(notes["body"])
        github.side_effect = fake
        for _ in range(2):
            release.link_blog("fw-v1.2.0", "https://blog.frostwire.com/example")
        self.assertEqual(["Text\n\n[Blog post](https://blog.frostwire.com/example) · [Downloads](https://www.frostwire.com/downloads#fw) · guide\n"], written)

    @patch("scripts.release.run")
    def test_website_deploys_only_cli_version_after_tests(self, command):
        with tempfile.TemporaryDirectory() as folder, patch.dict("os.environ", FROSTWIRE_CLOUD_DIR=folder):
            config = Path(folder) / release.CONFIG
            config.parent.mkdir(parents=True)
            config.write_text("$FW_CLI_VERSION = '';\n")
            def fake(*args, **kwargs):
                if args[0] == "curl":
                    return '/releases/tag/fw-v1.2.0"' + "/download/?tool=fw-" * 5
                if args[1] == "branch":
                    return "master"
                return ""
            command.side_effect = fake
            release.website("1.2.0")
            self.assertEqual(config.read_text(), "$FW_CLI_VERSION = '1.2.0';\n")
            calls = [item.args[:2] for item in command.call_args_list]
            self.assertLess(calls.index(("bash", "tests/www/run_tests.sh")), calls.index(("git", "push")))
            command.reset_mock()
            release.website("1.2.0")
            self.assertNotIn(("git", "push"), [item.args[:2] for item in command.call_args_list])

    @patch("urllib.request.urlopen")
    @patch.object(release, "registry_checksum")
    @patch.object(release, "dispatch")
    @patch.dict("os.environ", FW_CRATES_CI="1")
    def test_publish_once_then_verify_the_registry_package(self, dispatch, registry, request):
        import hashlib
        import tarfile
        data = io.BytesIO()
        info = json.dumps({"git": {"sha1": "abc"}, "path_in_vcs": "cli"}).encode()
        with tarfile.open(fileobj=data, mode="w:gz") as archive:
            entry = tarfile.TarInfo("frostwire-1.2.0/.cargo_vcs_info.json")
            entry.size = len(info)
            archive.addfile(entry, io.BytesIO(info))
        checksum = hashlib.sha256(data.getvalue()).hexdigest()
        registry.side_effect = [None, checksum, checksum, "wrong"]
        request.side_effect = [io.BytesIO(data.getvalue()) for _ in range(3)]
        release.publish_crate("1.2.0", "abc")
        for sha in ["other", "abc"]:
            with self.assertRaises(SystemExit):
                release.publish_crate("1.2.0", sha)
        dispatch.assert_called_once_with(release.REPO, "cli-publish.yml", "version=1.2.0")

    @patch.object(release, "api", return_value={"sha": "abc"})
    @patch.object(release, "dispatch")
    @patch.object(release, "run")
    def test_docs_checks_exact_commit_version_and_gate(self, run, dispatch, api):
        good = json.dumps({"frostwire-cli": {"commit": "abc", "gate": "ok", "version": "1.2.0"}})
        run.side_effect = ["{}", good, "", "", good, "", "", "{}", good.replace("ok", "FAIL")]
        release.publish_docs("1.2.0", "abc")
        release.publish_docs("1.2.0", "abc")
        dispatch.assert_called_once_with("frostwire/frostwire-cloud", "docs.yml", "project=frostwire-cli")
        with self.assertRaises(SystemExit):
            release.publish_docs("1.2.0", "abc")

    @patch.object(release, "wp")
    def test_media_reused_after_post_failure(self, wp):
        media = dict(ID=12, title="demo", mime_type="image/png")
        wp.side_effect = [{"media": [media]}, media, dict(media, title="other")]
        with tempfile.TemporaryDirectory() as tmp, patch.object(Path, "home", return_value=Path(tmp)):
            (Path(tmp) / "Downloads/FrostWire-CLI-Releases/fw-v1.0.0").mkdir(parents=True)
            for _ in range(2):
                self.assertEqual(release.featured_media("1.0.0", "demo"), 12)
            with self.assertRaises(SystemExit):
                release.featured_media("1.0.0", "demo")
        self.assertEqual([c.args[0] for c in wp.call_args_list], ["media/new", "media/12", "media/12"])

    def test_story_headings_commands_and_literal_markup(self):
        article = "fw 1.0.0\n\n## First steps\n\nUse `fw --help` & <try>\n\n```sh\nfw start\nfw <show>\n```"
        _, notes, blog = release.notes("1.0.0", "1.0.0 2026-12-16\n - first", article)
        self.assertIn("## First steps", notes)
        self.assertIn("```sh\nfw start", notes)
        self.assertIn("<h2>First steps</h2>", blog)
        self.assertIn("Use <code>fw --help</code> &amp; &lt;try&gt;", blog)
        self.assertIn("<pre><code>fw start\nfw &lt;show&gt;</code></pre>", blog)
        self.assertNotIn("`", blog)
