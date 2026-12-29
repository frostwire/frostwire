"""The check of the Java libraries for known vulnerabilities, against a pretend OSV database."""

import datetime
import http.client
import io
import sys
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
import java_audit  # noqa: E402

TODAY = datetime.date(2026, 12, 28)
GOOD = "\n".join([*(name + ":2.0" for name in java_audit.EXPECTED), "com.example:lib:1.0", "file:kept.jar"]) + "\n"


class Osv:
    """Knows the vulnerabilities given, and the old library that proves that the database answers."""

    def __init__(self, known=None, canary=True, pages=False):
        self.known = known or {}
        self.canary = canary
        self.pages = pages
        self.asked = []

    def __call__(self, path, body=None):
        if path.startswith("vulns/"):
            return {"summary": "Something bad", "affected": [
                {"ranges": [{"events": [{"introduced": "0"}, {"fixed": "1.1"}]}]}]}
        results = []
        for query in body["queries"]:
            name = f"{query['package']['name']}:{query['version']}"
            self.asked.append(name)
            ids = ["GHSA-old"] if name == java_audit.CANARY and self.canary else self.known.get(name, [])
            if self.pages and len(ids) > 1 and "page_token" not in query:
                results.append({"vulns": [{"id": ids[0]}], "next_page_token": "more"})
            else:
                rest = ids[1:] if "page_token" in query else ids
                results.append({"vulns": [{"id": i} for i in rest]} if rest else {})
        return {"results": results}


class JavaAuditTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)
        self.ignored = self.folder / "ignored.txt"
        self.ignored.write_text("# none\n")

    def run_audit(self, osv, *lists):
        files = []
        for number, text in enumerate(lists or [GOOD]):
            files.append(self.folder / f"list{number}.txt")
            files[-1].write_text(text)
        out = io.StringIO()
        with redirect_stdout(out):
            code = java_audit.audit(files, self.ignored, osv, TODAY)
        return code, out.getvalue()

    def test_clean_libraries_pass_and_what_was_not_checked_is_said(self):
        osv = Osv()
        code, out = self.run_audit(osv, GOOD, GOOD)
        self.assertEqual(0, code, out)
        self.assertIn("kept.jar", out)
        self.assertEqual(1, osv.asked.count("com.example:lib:1.0"), "asked once for both apps")
        self.assertNotIn("file:kept.jar", osv.asked)

    def test_a_known_vulnerability_fails_with_library_advisory_and_fix(self):
        code, out = self.run_audit(Osv({"com.example:lib:1.0": ["GHSA-1", "GHSA-2"]}, pages=True))
        self.assertEqual(1, code)
        for part in ("com.example:lib:1.0", "GHSA-1", "GHSA-2", "Something bad", "1.1"):
            self.assertIn(part, out)

    def test_an_ignored_advisory_passes_until_its_date(self):
        osv = Osv({"com.example:lib:1.0": ["GHSA-1"]})
        self.ignored.write_text("GHSA-1 2026-12-28 we never call it\n")
        code, out = self.run_audit(osv)
        self.assertEqual(0, code, out)
        self.assertIn("we never call it", out)
        self.ignored.write_text("GHSA-1 2026-12-27 we never call it\n")
        self.assertEqual(1, self.run_audit(osv)[0])

    def test_an_ignore_without_date_or_reason_is_refused(self):
        for line in ("GHSA-1", "GHSA-1 2027-01-01", "GHSA-1 soon because"):
            self.ignored.write_text(line + "\n")
            with self.assertRaises(java_audit.AuditError):
                self.run_audit(Osv())

    def test_an_empty_or_incomplete_list_is_no_pass(self):
        missing = GOOD.replace("net.i2p:router", "net.i2p:other")
        for bad in ("", "com.example:lib:1.0\n", missing, GOOD + "what is this\n"):
            with self.assertRaises(java_audit.AuditError, msg=bad):
                self.run_audit(Osv(), GOOD, bad)

    def test_a_database_that_knows_nothing_is_no_pass(self):
        with self.assertRaises(java_audit.AuditError):
            self.run_audit(Osv(canary=False))
        with self.assertRaises(java_audit.AuditError):
            self.run_audit(lambda path, body=None: {"results": []})

    def test_an_unexpected_answer_about_a_library_is_no_pass(self):
        real = Osv()

        def broken(path, body=None):
            answer = real(path, body)
            answer["results"][0] = {"error": "try again"}
            return answer
        with self.assertRaises(java_audit.AuditError):
            self.run_audit(broken)

    def test_a_summary_cannot_give_orders_to_the_github_runner(self):
        real = Osv({"com.example:lib:1.0": ["GHSA-1"]})

        def nasty(path, body=None):
            if path.startswith("vulns/"):
                return {"summary": "a\n::add-mask::b ##[error]c"}
            return real(path, body)
        code, out = self.run_audit(nasty)
        self.assertEqual(1, code)
        self.assertNotIn("\n::", out)
        self.assertNotIn("##[", out)

    def test_a_reply_that_breaks_off_is_no_answer(self):
        with mock.patch("urllib.request.urlopen", side_effect=http.client.IncompleteRead(b"")), \
                mock.patch("time.sleep"), self.assertRaises(java_audit.AuditError):
            java_audit.ask_osv("querybatch", {"queries": []})

    def test_the_ignore_file_in_the_repository_can_be_read(self):
        java_audit.read_ignored(java_audit.IGNORED)


if __name__ == "__main__":
    unittest.main()
