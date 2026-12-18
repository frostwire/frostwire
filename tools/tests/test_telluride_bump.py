"""tools/telluride_bump.py on a scratch copy of the files it edits (no network, no git)."""

import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

import telluride_bump as tb  # noqa: E402

CARGO = '[dependencies]\nserde = "1"\ntelluride = { package = "telluride-rs", version = "52.0.0" }\n'
DESKTOP = "FrostWire 7.2.1 UNRELEASED\n   - update:Menus look better\n\nFrostWire 7.2.0 DEC/10/2026\n   - fix:old\n"
ANDROID = "FrostWire 3.3.2 build 784 UNRELEASED\n  - fix:a crash\n\nFrostWire 3.3.1 build 783 DEC/17/2026\n"
CLI = "0.1.1 2026-12-16\n - feature: fw update\n"
SUMMARY = "downloads that stopped partway finish"


class Checkout:
    def __init__(self, desktop=DESKTOP, android=ANDROID, cli=CLI, cargo=CARGO):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        for rel, text in {
            "cli/Cargo.toml": cargo,
            "desktop/changelog.txt": desktop,
            "android/changelog.txt": android,
            "cli/changelog.txt": cli,
        }.items():
            (self.root / rel).parent.mkdir(parents=True, exist_ok=True)
            (self.root / rel).write_text(text, encoding="utf-8")

    def read(self, rel):
        return (self.root / rel).read_text(encoding="utf-8")


class TellurideBumpTest(unittest.TestCase):
    def test_every_file_points_at_the_new_build(self):
        c = Checkout()
        changed = tb.run(c.root, 53, SUMMARY)
        self.assertEqual(
            sorted(changed),
            ["android/changelog.txt", "cli/Cargo.toml", "cli/changelog.txt", "desktop/changelog.txt"],
        )
        self.assertIn('version = "53.0.0" }', c.read("cli/Cargo.toml"))
        self.assertIn('serde = "1"', c.read("cli/Cargo.toml"))
        desktop = c.read("desktop/changelog.txt").split("\n")
        self.assertEqual(desktop[0], "FrostWire 7.2.1 UNRELEASED")
        self.assertEqual(desktop[1], f"   - update:Telluride 53, {tb.ENGINE}: {SUMMARY}")
        self.assertEqual(desktop[2], "   - update:Menus look better")
        android = c.read("android/changelog.txt").split("\n")
        self.assertEqual(android[1], f"  - update:Telluride 53, {tb.ENGINE}: {SUMMARY}", "keeps the file's indent")
        cli = c.read("cli/changelog.txt").split("\n")
        self.assertEqual(cli[:3], ["UNRELEASED", tb.cli_line(53, SUMMARY), ""])
        self.assertEqual(cli[3], "0.1.1 2026-12-16")

    def test_a_second_run_changes_nothing(self):
        c = Checkout()
        tb.run(c.root, 53, SUMMARY)
        before = {rel: c.read(rel) for rel in ("cli/Cargo.toml", "desktop/changelog.txt", "cli/changelog.txt")}
        self.assertEqual(tb.run(c.root, 53, SUMMARY), [])
        for rel, text in before.items():
            self.assertEqual(c.read(rel), text, rel)

    def test_an_existing_unreleased_cli_section_gets_the_line_first(self):
        c = Checkout(cli="UNRELEASED\n - fix: something\n\n0.1.1 2026-12-16\n")
        tb.run(c.root, 54, SUMMARY)
        self.assertEqual(
            c.read("cli/changelog.txt").split("\n")[:3],
            ["UNRELEASED", tb.cli_line(54, SUMMARY), " - fix: something"],
        )

    def test_a_released_top_version_stops_the_run_and_writes_nothing(self):
        released = "FrostWire 7.2.0 DEC/10/2026\n   - fix:old\n"
        c = Checkout(desktop=released)
        with self.assertRaises(tb.BumpError) as e:
            tb.run(c.root, 53, SUMMARY)
        self.assertIn("start the next version", str(e.exception))
        self.assertEqual(c.read("desktop/changelog.txt"), released)
        self.assertIn('"52.0.0"', c.read("cli/Cargo.toml"), "no file changes when one is refused")

    def test_a_cargo_file_without_the_dependency_is_refused(self):
        c = Checkout(cargo='[dependencies]\nserde = "1"\n')
        with self.assertRaises(tb.BumpError):
            tb.run(c.root, 53, SUMMARY)

    def test_the_summary_is_plain_text_without_a_final_period(self):
        self.assertEqual(tb.check_summary("  two\n words "), "two words")
        with self.assertRaises(tb.BumpError):
            tb.check_summary("   ")
        with self.assertRaises(tb.BumpError):
            tb.check_summary("it works.")

    def test_an_older_build_line_does_not_count_as_this_one(self):
        c = Checkout(desktop="FrostWire 7.2.1 UNRELEASED\n   - update:Telluride 52, old news\n")
        tb.run(c.root, 53, SUMMARY)
        self.assertIn("Telluride 53,", c.read("desktop/changelog.txt"))

    def test_main_reports_a_refusal_with_exit_code_1(self):
        c = Checkout(android="FrostWire 3.3.1 build 783 DEC/17/2026\n")
        self.assertEqual(tb.main(["53", "--summary", SUMMARY, "--root", str(c.root)]), 1)
        ok = Checkout()
        self.assertEqual(tb.main(["53", "--summary", SUMMARY, "--root", str(ok.root)]), 0)

    def test_a_missing_file_is_an_error_not_a_crash(self):
        with tempfile.TemporaryDirectory() as empty:
            self.assertEqual(tb.main(["53", "--summary", SUMMARY, "--root", empty]), 1)


if __name__ == "__main__":
    unittest.main()
