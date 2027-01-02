"""Tests for tools/release_android.py (run: python3 -m unittest discover -s tools/tests -v)."""
import datetime
import json
import re
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent))
import release_android as ra  # noqa: E402

CLOUD = Path(os.environ.get("FROSTWIRE_CLOUD", Path.home() / "workspace" / "frostwire-cloud"))
OTA_PHP = CLOUD / "update.frostwire.com" / "android.php"
ROOT = Path(__file__).resolve().parent.parent.parent

MANIFEST = '''<manifest
        android:versionCode="782"
        android:versionName="3.3.0">
    <!-- Plus  android:versionCode="9070xyz" (always commit like this, plus!)-->'''

CHANGELOG = """FrostWire 3.3.0 build 782 UNRELEASED
  - update:one
  - fix:two

FrostWire 3.2.5 build 781 NOV/26/2026
  - old
"""

CONFIG = """<?php
$FROSTWIRE_VERSIONS = array(
  'mac_arm64' => '7.1.6',
  'win' => '7.1.6',
  'apk' => '3.2.5');

$DESKTOP_BUILD = '339';
$ANDROID_BUILD = '781';
$FROSTWIRE_BUILDS = array(
  'apk' => $ANDROID_BUILD,
  'win' => $DESKTOP_BUILD);
"""


class VersionsAndChangelog(unittest.TestCase):
    def test_the_manifest_version_ignores_the_commented_example(self):
        self.assertEqual(("3.3.0", "782"), ra.manifest_version(MANIFEST))

    def test_a_manifest_without_a_version_is_refused(self):
        with self.assertRaises(ra.ReleaseError):
            ra.manifest_version("<manifest/>")

    def test_headers_parse_with_unreleased_and_with_a_date(self):
        self.assertEqual(("3.3.0", "782", "UNRELEASED"), ra.parse_header("FrostWire 3.3.0 build 782 UNRELEASED"))
        self.assertEqual(("3.2.5", "781", "NOV/26/2026"), ra.parse_header("FrostWire 3.2.5 build 781 NOV/26/2026"))
        with self.assertRaises(ra.ReleaseError):
            ra.parse_header("something else")

    def test_the_date_label_is_in_capitals_with_a_two_digit_day(self):
        self.assertEqual("DEC/03/2026", ra.date_label(datetime.date(2026, 12, 3)))

    def test_unreleased_becomes_the_release_date_and_nothing_else_changes(self):
        out = ra.dated_changelog(CHANGELOG, "3.3.0", "782", datetime.date(2026, 12, 3))
        self.assertEqual("FrostWire 3.3.0 build 782 DEC/03/2026", out.split("\n")[0])
        self.assertEqual(CHANGELOG.split("\n")[1:], out.split("\n")[1:])

    def test_an_already_dated_changelog_is_left_alone(self):
        dated = ra.dated_changelog(CHANGELOG, "3.3.0", "782", datetime.date(2026, 12, 3))
        self.assertEqual(dated, ra.dated_changelog(dated, "3.3.0", "782", datetime.date(2027, 1, 1)))

    def test_a_header_that_disagrees_with_the_manifest_is_refused(self):
        with self.assertRaises(ra.ReleaseError):
            ra.dated_changelog(CHANGELOG, "3.3.1", "783", datetime.date(2026, 12, 3))

    def test_the_section_stops_at_the_previous_release_and_drops_the_blank_line(self):
        self.assertEqual(["  - update:one", "  - fix:two"], ra.changelog_section(CHANGELOG))

    def test_the_release_body_is_the_post_then_the_full_changelog_verbatim(self):
        body = ra.release_body("# Title\n\nText.", ["  - update:one"], "3.3.0", "782")
        self.assertTrue(body.startswith("# Title\n\nText."))
        self.assertIn("## Full changelog\n\n  - update:one\n", body)

    def test_a_post_without_a_title_gets_one(self):
        self.assertTrue(ra.release_body("Text.", [], "3.3.0", "782").startswith("# FrostWire 3.3.0 build 782"))

    def test_the_download_url_is_the_one_the_site_builds(self):
        self.assertEqual(
            "https://github.com/frostwire/frostwire/releases/download/frostwire-android-3.3.0-build-782/"
            "frostwire-android-release-3.3.0-b782-plus.apk",
            ra.apk_url("3.3.0", "782"),
        )


class WebsiteConfig(unittest.TestCase):
    def test_only_the_two_android_values_change(self):
        out = ra.edit_config_php(CONFIG, "3.3.0", "782")
        self.assertIn("'apk' => '3.3.0');", out)
        self.assertIn("$ANDROID_BUILD = '782';", out)
        self.assertEqual(CONFIG.count("\n"), out.count("\n"))
        changed = [(a, b) for a, b in zip(CONFIG.split("\n"), out.split("\n")) if a != b]
        self.assertEqual(2, len(changed))

    def test_a_config_without_the_values_is_refused(self):
        with self.assertRaises(ra.ReleaseError):
            ra.edit_config_php("<?php // nothing", "3.3.0", "782")


@unittest.skipUnless(OTA_PHP.exists() and subprocess.run(["php", "-v"], capture_output=True).returncode == 0, "needs frostwire-cloud and php")
class OtaPage(unittest.TestCase):
    def setUp(self):
        self.ota = json.loads((ROOT / "android/release/ota.json").read_text())
        self.label = ra.date_label(datetime.date(2026, 12, 3))
        self.original = OTA_PHP.read_text()

    def answer(self, text):
        with tempfile.TemporaryDirectory() as d:
            path = Path(d) / "android.php"
            path.write_text(text)
            self.assertEqual(0, subprocess.run(["php", "-l", str(path)], capture_output=True).returncode)
            out = subprocess.run(["php", str(path)], capture_output=True, text=True).stdout
        return json.loads(out[out.index("{"):])

    def test_the_page_still_answers_valid_json_for_the_new_version(self):
        version, build = self.ota["version"], self.ota["build"]
        data = self.answer(ra.edit_ota_php(self.original, self.ota, self.label))
        self.assertEqual(version, data["v"])
        self.assertTrue(data["vc"].endswith(build.zfill(4)))
        self.assertIn("DEC/03/2026", data["changelog"][0])
        self.assertIn(f"BUILD {build}", data["changelog"][0])
        self.assertEqual(len(self.ota["highlights"]), len(data["changelog"]))
        for lang in ("en", "es", "pt", "fr"):
            self.assertIn(version, data["updateMessages"][lang])
            self.assertIn(version, data["marketMessages"][lang])
            self.assertNotIn("{version}", data["updateMessages"][lang])

    def test_the_config_block_and_the_download_link_are_untouched(self):
        before = self.answer(self.original)
        after = self.answer(ra.edit_ota_php(self.original, self.ota, self.label))
        self.assertEqual(before["config"], after["config"])
        self.assertEqual(before["u"], after["u"])
        self.assertEqual(before["sc_client_id"], after["sc_client_id"])

    def test_editing_twice_gives_the_same_page(self):
        once = ra.edit_ota_php(self.original, self.ota, self.label)
        self.assertEqual(once, ra.edit_ota_php(once, self.ota, self.label))

    def test_accents_survive(self):
        data = self.answer(ra.edit_ota_php(self.original, self.ota, self.label))
        self.assertIn("está listo", data["updateMessages"]["es"])
        self.assertIn("prêt", data["updateMessages"]["fr"])


class ReleaseFiles(unittest.TestCase):
    def test_the_release_copy_is_for_the_manifest_version_or_the_last_release(self):
        # Starting the next version bumps the manifest before its release copy is written; the
        # release preflight insists on an exact match when a release starts.
        def key(text):
            return tuple(int(part) for part in text.split("."))

        version, build = ra.manifest_version((ROOT / "android/AndroidManifest.xml").read_text())
        ota = json.loads((ROOT / "android/release/ota.json").read_text())
        self.assertLessEqual((key(ota["version"]), int(ota["build"])), (key(version), int(build)))
        self.assertTrue((ROOT / "android/release/post.md").read_text().startswith("# FrostWire " + ota["version"]))

    def test_the_apk_gets_the_telluride_build_that_the_changelog_announces(self):
        announced = re.findall(r"Telluride (?:build )?(\d+)", (ROOT / "android/changelog.txt").read_text())
        self.assertEqual(f"telluride-build-{max(map(int, announced))}",
                         ra.telluride_tag((ROOT / "cli/Cargo.toml").read_text()))
        with self.assertRaises(ra.ReleaseError):
            ra.telluride_tag('[dependencies]\nserde = "1"\n')

    def test_every_language_has_both_messages(self):
        ota = json.loads((ROOT / "android/release/ota.json").read_text())
        for key in ("updateMessages", "marketMessages"):
            self.assertEqual({"en", "es", "pt", "fr"}, set(ota[key]))


class Apk(unittest.TestCase):
    GOOD = {
        "versionName": "3.3.0", "versionCode": "9090782", "signer": ra.EXPECTED_SIGNER,
        "libs": [f"lib/{abi}/lib{name}_jni.so" for abi in ("arm64-v8a", "x86_64") for name in ("icebridge", "telluride")],
        "fenceFallback": True, "sha256": "0" * 64, "size": 1,
    }

    def test_a_good_apk_has_no_problems(self):
        self.assertEqual([], ra.check_facts(self.GOOD, "3.3.0", "782"))

    def test_each_wrong_fact_is_a_problem(self):
        for key, bad in (("versionName", "3.2.5"), ("versionCode", "9090781"), ("signer", "ab" * 32), ("libs", ["lib/x86_64/libtelluride_jni.so"]), ("libs", ["lib/arm64-v8a/libtelluride_jni.so", "lib/x86_64/libtelluride_jni.so"]), ("fenceFallback", False)):
            facts = dict(self.GOOD, **{key: bad})
            self.assertTrue(ra.check_facts(facts, "3.3.0", "782"), key)


class BlogHtml(unittest.TestCase):
    def test_headings_paragraphs_bold_and_lists(self):
        html = ra.render_html("# Title\n\n**Lead.** Body & <more>.\n\n**Fixes**\n\n- one **bold**\n- two\n")
        self.assertIn("<h1>Title</h1>", html)
        self.assertIn("<p><strong>Lead.</strong> Body &amp; &lt;more&gt;.</p>", html)
        self.assertIn("<ul><li>one <strong>bold</strong></li><li>two</li></ul>", html)


class Deploy(unittest.TestCase):
    """deploy_cloud against a throwaway remote: it commits the edit, pushes it and pulls on the server."""

    def test_the_edit_is_committed_pushed_and_the_server_asked_to_pull(self):
        import types

        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            bare, work = d / "origin.git", d / "cloud"
            subprocess.run(["git", "init", "-q", "--bare", "-b", "master", str(bare)], check=True)
            subprocess.run(["git", "clone", "-q", str(bare), str(work)], check=True, capture_output=True)
            for k, v in (("user.email", "t@example.com"), ("user.name", "t")):
                subprocess.run(["git", "config", k, v], cwd=work, check=True)
            (work / "a.php").write_text("<?php $x = 1;\n")
            subprocess.run(["git", "add", "."], cwd=work, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "first"], cwd=work, check=True)
            subprocess.run(["git", "push", "-q", "origin", "HEAD:master"], cwd=work, check=True, capture_output=True)

            args = types.SimpleNamespace(go=True, apk=None, from_phase=None, only=None, blog_url=None)
            release = ra.Release(args)
            asked = []
            real_run, real_cloud = ra.run, ra.CLOUD

            def fake_run(cmd, *a, **kw):
                if cmd[0] == "ssh":
                    asked.append(cmd[-1])
                    return subprocess.CompletedProcess(cmd, 0, "", "")
                return real_run(cmd, *a, **kw)

            ra.run, ra.CLOUD = fake_run, work
            try:
                release.deploy_cloud("[www] test", [("a.php", "<?php $x = 2;\n")])
                release.deploy_cloud("[www] test", [("a.php", "<?php $x = 2;\n")])  # a second run changes nothing
            finally:
                ra.run, ra.CLOUD = real_run, real_cloud
            remote = subprocess.run(["git", "--git-dir", str(bare), "show", "master:a.php"], capture_output=True, text=True).stdout
            self.assertEqual("<?php $x = 2;\n", remote)
            count = subprocess.run(["git", "--git-dir", str(bare), "rev-list", "--count", "master"], capture_output=True, text=True).stdout.strip()
            self.assertEqual("2", count)
            self.assertEqual(2, len(asked))
            self.assertIn("merge --ff-only origin/master", asked[0])

    def test_a_path_through_a_symlinked_directory_is_deployed_by_its_real_path(self):
        import types

        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            bare, work = d / "origin.git", d / "cloud"
            subprocess.run(["git", "init", "-q", "--bare", "-b", "master", str(bare)], check=True)
            subprocess.run(["git", "clone", "-q", str(bare), str(work)], check=True, capture_output=True)
            for k, v in (("user.email", "t@example.com"), ("user.name", "t")):
                subprocess.run(["git", "config", k, v], cwd=work, check=True)
            (work / "sub").mkdir()
            (work / "sub" / "a.php").write_text("<?php $x = 1;\n")
            (work / "link").symlink_to("sub")
            subprocess.run(["git", "add", "."], cwd=work, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "first"], cwd=work, check=True)
            subprocess.run(["git", "push", "-q", "origin", "HEAD:master"], cwd=work, check=True, capture_output=True)

            release = ra.Release(types.SimpleNamespace(go=True, apk=None, from_phase=None, only=None, blog_url=None))
            real_run, real_cloud = ra.run, ra.CLOUD

            def fake_run(cmd, *a, **kw):
                if cmd[0] == "ssh":
                    return subprocess.CompletedProcess(cmd, 0, "", "")
                return real_run(cmd, *a, **kw)

            ra.run, ra.CLOUD = fake_run, work
            try:
                release.deploy_cloud("[www] test", [("link/a.php", "<?php $x = 2;\n")])
                with self.assertRaises(ra.ReleaseError):  # a syntax error leaves the checkout as it was
                    release.deploy_cloud("[www] bad", [("link/a.php", "<?php $x = ;\n")])
            finally:
                ra.run, ra.CLOUD = real_run, real_cloud
            remote = subprocess.run(["git", "--git-dir", str(bare), "show", "master:sub/a.php"], capture_output=True, text=True).stdout
            self.assertEqual("<?php $x = 2;\n", remote)
            self.assertEqual("<?php $x = 2;\n", (work / "sub" / "a.php").read_text())

    def test_a_php_syntax_error_is_not_pushed(self):
        import types

        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            bare, work = d / "origin.git", d / "cloud"
            subprocess.run(["git", "init", "-q", "--bare", "-b", "master", str(bare)], check=True)
            subprocess.run(["git", "clone", "-q", str(bare), str(work)], check=True, capture_output=True)
            for k, v in (("user.email", "t@example.com"), ("user.name", "t")):
                subprocess.run(["git", "config", k, v], cwd=work, check=True)
            (work / "a.php").write_text("<?php $x = 1;\n")
            subprocess.run(["git", "add", "."], cwd=work, check=True)
            subprocess.run(["git", "commit", "-q", "-m", "first"], cwd=work, check=True)
            subprocess.run(["git", "push", "-q", "origin", "HEAD:master"], cwd=work, check=True, capture_output=True)
            release = ra.Release(types.SimpleNamespace(go=True, apk=None, from_phase=None, only=None, blog_url=None))
            real = ra.CLOUD
            ra.CLOUD = work
            try:
                with self.assertRaises(ra.ReleaseError):
                    release.deploy_cloud("[www] bad", [("a.php", "<?php $x = ;\n")])
            finally:
                ra.CLOUD = real
            count = subprocess.run(["git", "--git-dir", str(bare), "rev-list", "--count", "master"], capture_output=True, text=True).stdout.strip()
            self.assertEqual("1", count)
            self.assertEqual("", subprocess.run(["git", "status", "--porcelain"], cwd=work, capture_output=True, text=True).stdout)


class Blog(unittest.TestCase):
    def release(self, **kw):
        import types

        args = types.SimpleNamespace(go=True, apk=None, from_phase=None, only=None, blog_url=None, skip_blog=False)
        for k, v in kw.items():
            setattr(args, k, v)
        r = ra.Release(args)
        r.state = Path(tempfile.mkdtemp())
        return r

    def test_without_a_url_the_blog_phase_stops_for_a_person(self):
        r = self.release()
        with self.assertRaises(ra.ReleaseError) as cm:
            r.phase_blog()
        self.assertIn("HUMAN STEP", str(cm.exception))
        self.assertTrue((r.state / "blog-post.html").exists())

    def test_links_in_the_post_become_html_links(self):
        self.assertEqual(
            '<p><strong>Read <a href="https://example.com/a#b">this</a>.</strong></p>\n',
            ra.render_html("**Read [this](https://example.com/a#b).**"),
        )

    def test_the_blog_title_is_the_first_line_of_the_post(self):
        self.assertEqual("FrostWire 9.9.9: news", ra.post_title("\n# FrostWire 9.9.9: news\n\nText.\n"))
        r = self.release()
        title = ra.post_title((ra.ROOT / "android/release/post.md").read_text())
        with self.assertRaisesRegex(ra.ReleaseError, re.escape(title)):
            r.phase_blog()

    def test_skip_blog_writes_the_html_and_does_not_stop(self):
        r = self.release(skip_blog=True)
        r.phase_blog()
        self.assertTrue((r.state / "blog-post.html").exists())
        self.assertFalse((r.state / "blog-url.txt").exists())

    def test_a_blog_url_is_recorded(self):
        r = self.release(blog_url="https://blog.frostwire.com/x")
        r.phase_blog()
        self.assertEqual("https://blog.frostwire.com/x\n", (r.state / "blog-url.txt").read_text())


class ReleaseCommit(unittest.TestCase):
    """The release is the commit that dated the changelog, not whatever HEAD is later."""

    def test_it_is_found_by_its_subject_even_after_other_commits(self):
        import types

        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "android").mkdir()
            (d / "android/AndroidManifest.xml").write_text(MANIFEST)
            git = lambda *a: subprocess.run(["git", *a], cwd=d, check=True, capture_output=True, text=True).stdout.strip()
            git("init", "-q", "-b", "master")
            git("config", "user.email", "t@example.com")
            git("config", "user.name", "t")
            git("add", ".")
            git("commit", "-q", "-m", "first")
            (d / "x").write_text("1")
            git("add", ".")
            git("commit", "-q", "-m", "[android] Release FrostWire 3.3.0 build 782 changelog")
            release = git("rev-parse", "HEAD")
            (d / "y").write_text("2")
            git("add", ".")
            git("commit", "-q", "-m", "[desktop] something later")
            real = ra.ROOT
            ra.ROOT = d
            try:
                r = ra.Release(types.SimpleNamespace(go=True, apk=None, from_phase=None, only=None, blog_url=None, skip_blog=False))
                r.state = d / "state"
                self.assertEqual(release, r.release_commit())
                self.assertNotEqual(release, r.head())
                r.state.mkdir()
                (r.state / "release-commit.txt").write_text("abc123\n")
                self.assertEqual("abc123", r.release_commit())  # a recorded one wins
            finally:
                ra.ROOT = real


class DryRun(unittest.TestCase):
    def test_the_default_is_a_dry_run_that_changes_nothing(self):
        before = subprocess.run(["git", "status", "--porcelain"], cwd=ROOT, capture_output=True, text=True).stdout
        out = subprocess.run([sys.executable, str(ROOT / "tools/release_android.py")], capture_output=True, text=True)
        after = subprocess.run(["git", "status", "--porcelain"], cwd=ROOT, capture_output=True, text=True).stdout
        self.assertEqual(0, out.returncode, out.stderr)
        self.assertIn("Dry run", out.stdout)
        self.assertEqual(before, after)


if __name__ == "__main__":
    unittest.main()
