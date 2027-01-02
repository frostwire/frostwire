# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Check the bundled license pages without Cargo."""
from dataclasses import replace
import json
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
        self.product = replace(notices.PRODUCTS["fw"], native="NATIVE")

    def crate(self, name, license_id, **files):
        folder = self.root / name
        folder.mkdir()
        for path, text in files.items():
            file = folder / path.replace("__", "/").replace("_", "-")
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_text(text, encoding="utf-8")
        return {"id": name, "name": name, "version": "1.0.0", "license": license_id,
                "manifest_path": str(folder / "Cargo.toml")}

    def test_equal_texts_appear_once_with_every_crate_that_uses_them(self):
        page = notices.render([self.crate("a", "MIT", LICENSE="Be  kind.\n"),
                               self.crate("b", "MIT", LICENSE="Be\nkind.\n")], self.product)
        self.assertIn("NATIVE", page)
        self.assertIn("\na, b\n", page)
        self.assertEqual(page.count("kind."), 1)

    def test_a_crate_without_a_license_text_is_an_error(self):
        for files in ({}, {"bundled__LICENSE": "only the bundled code"}):
            with self.subTest(files):
                crate = self.crate(f"bare{len(files)}", "MIT", **files)
                with self.assertRaises(notices.MissingLicense):
                    notices.render([crate], self.product)

    def test_bundled_code_and_the_choice_of_mit(self):
        page = notices.render([self.crate(
            "c", "MIT OR Apache-2.0", LICENSE_MIT="mit text", LICENSE_APACHE="apache text",
            engine__LICENSE="engine text", tests__LICENSE="test text",
            target__LICENSE="test text")], self.product)
        self.assertIn("mit text", page)
        self.assertIn("engine text", page)
        self.assertNotIn("apache text", page)
        self.assertNotIn("test text", page)

    def test_the_notice_of_bundled_javascript(self):
        crate = self.crate("js", "MIT", LICENSE="crate text", **{
            "src__lib.min.js": "/*!\n * Name: parser\n * License: ISC\n */\nvar a=1;"})
        page = notices.render([crate], self.product)
        self.assertIn("Name: parser\nLicense: ISC", page)
        self.assertNotIn("var a", page)
        (self.root / "js" / "src" / "lib.min.js").write_text("var a=1;", encoding="utf-8")
        with self.assertRaises(notices.MissingLicense):
            notices.render([crate], self.product)

    def test_a_program_of_ours_is_listed_and_a_wrapper_is_not(self):
        wrapper = self.crate("icebridge-jni", None)
        program = self.crate("icebridge-rs", "MIT", LICENSE="one")
        metadata = {"packages": [wrapper, program]}
        tree = "icebridge-jni v1.0.0\nicebridge-rs v1.0.0\n"
        with mock.patch("subprocess.check_output", side_effect=[tree, json.dumps(metadata)]):
            self.assertEqual(notices.dependencies(self.root, ["target"]), [program])

    def test_the_pages_cover_what_the_apps_ship(self):
        for name, folders in {"desktop": ("telluride", "icebridge-rs"),
                              "android": ("telluride/jni", "icebridge-rs/jni")}.items():
            product = notices.PRODUCTS[name]
            self.assertEqual(product.builds, tuple(notices.ROOT / f for f in folders))
            page = product.output.read_text(encoding="utf-8")
            for shipped in ("\ntelluride-rs ", "\nicebridge-rs ", "meriyah", "astring"):
                with self.subTest(page=name, shipped=shipped):
                    self.assertIn(shipped, page)

    def test_jni_uses_the_upstream_license_for_the_pinned_release(self):
        crate = self.crate("jni", "MIT OR Apache-2.0")
        crate["version"] = "0.22.5"
        page = notices.render([crate], self.product)
        self.assertIn("Prevoty, Inc. and jni-rs contributors", page)

    def test_two_builds_share_a_crate_and_a_license_text(self):
        a = self.crate("a", "MIT", LICENSE="one")
        b = self.crate("b", "MIT", LICENSE="two")
        c = self.crate("c", "MIT", LICENSE="one")
        product = notices.PRODUCTS["desktop"]
        with mock.patch.object(notices, "dependencies", side_effect=[[a, b], [b, c]]) as deps:
            crates = notices.shipped_crates(product)
        self.assertEqual(deps.call_args_list, [mock.call(build, product.targets)
                                               for build in product.builds])
        self.assertEqual(list(crates), [a, b, c])
        page = notices.render(crates, product)
        self.assertIn("\na, c\n", page)
        self.assertEqual(page.count("\none\n"), 1)

    def test_each_product_checks_its_own_file(self):
        a = self.crate("a", "MIT", LICENSE="one")
        b = self.crate("b", "MIT", LICENSE="two")
        products = {name: replace(p, output=self.root / p.output.relative_to(notices.ROOT))
                    for name, p in notices.PRODUCTS.items()}
        with mock.patch.dict(notices.PRODUCTS, products), mock.patch.object(
                notices, "shipped_crates", return_value=[a]) as crates:
            for name, product in products.items():
                product.output.parent.mkdir(parents=True)
                args = [] if name == "fw" else [name]
                with self.assertRaisesRegex(SystemExit, "out of date"):
                    notices.main([*args, "--check"])
                notices.main(args)
                self.assertIn(product.heading, product.output.read_text(encoding="utf-8"))
                notices.main([*args, "--check"])
            crates.return_value = [a, b]
            for name in products:
                with self.assertRaisesRegex(SystemExit, "make notices" if name == "fw" else name):
                    notices.main([name, "--check"])


if __name__ == "__main__":
    unittest.main()
