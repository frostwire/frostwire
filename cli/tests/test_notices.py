# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Check the page of third-party licenses that fw carries, without cargo."""
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "scripts"))
import notices  # noqa: E402


class NoticesTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)

    def crate(self, name, license_id, **files):
        folder = self.root / name
        folder.mkdir()
        for path, text in files.items():
            file = folder / path.replace("__", "/").replace("_", "-")
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(text, encoding="utf-8")
        return {"name": name, "version": "1.0.0", "license": license_id,
                "manifest_path": str(folder / "Cargo.toml")}

    def test_equal_texts_appear_once_with_every_crate_that_uses_them(self):
        page = notices.render([self.crate("a", "MIT", LICENSE="Be  kind.\n"),
                               self.crate("b", "MIT", LICENSE="Be\nkind.\n")], "NATIVE")
        self.assertIn("NATIVE", page)
        self.assertIn("\na, b\n", page)
        self.assertEqual(page.count("kind."), 1)

    def test_a_crate_without_a_license_text_is_an_error(self):
        for files in ({}, {"bundled__LICENSE": "only the bundled code"}):
            with self.subTest(files):
                crate = self.crate(f"bare{len(files)}", "MIT", **files)
                with self.assertRaises(notices.MissingLicense):
                    notices.render([crate], "")

    def test_bundled_code_and_the_choice_of_mit(self):
        page = notices.render([self.crate(
            "c", "MIT OR Apache-2.0", LICENSE_MIT="mit text", LICENSE_APACHE="apache text",
            engine__LICENSE="engine text", tests__LICENSE="test text")], "")
        self.assertIn("mit text", page)
        self.assertIn("engine text", page)
        self.assertNotIn("apache text", page)
        self.assertNotIn("test text", page)

    def test_the_notice_of_bundled_javascript(self):
        crate = self.crate("js", "MIT", LICENSE="crate text", **{
            "src__lib.min.js": "/*!\n * Name: parser\n * License: ISC\n */\nvar a=1;"})
        page = notices.render([crate], "")
        self.assertIn("Name: parser\nLicense: ISC", page)
        self.assertNotIn("var a", page)
        (self.root / "js" / "src" / "lib.min.js").write_text("var a=1;", encoding="utf-8")
        with self.assertRaises(notices.MissingLicense):
            notices.render([crate], "")

    def test_check_fails_when_one_more_crate_ships(self):
        a, b = self.crate("a", "MIT", LICENSE="one"), self.crate("b", "MIT", LICENSE="two")
        with mock.patch.object(notices, "OUTPUT", self.root / "THIRD_PARTY.txt"):
            with mock.patch.object(notices, "shipped_crates", return_value=[a]):
                notices.main([])
                notices.main(["--check"])
            with mock.patch.object(notices, "shipped_crates", return_value=[a, b]):
                with self.assertRaisesRegex(SystemExit, "make notices"):
                    notices.main(["--check"])


if __name__ == "__main__":
    unittest.main()
