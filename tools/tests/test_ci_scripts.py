"""The scripts in .github/scripts that turn a CI run red, run as CI runs them on small reports."""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[2] / ".github" / "scripts"


def run_script(name, report, *args, before=()):
    with tempfile.TemporaryDirectory() as folder:
        path = Path(folder) / "report.xml"
        path.write_text(report, encoding="utf-8")
        return subprocess.run(
            [sys.executable, "-I", str(SCRIPTS / name), *before, str(path), *args],
            capture_output=True, text=True, cwd=folder, env={"GITHUB_WORKSPACE": folder},
        )


def package(name, covered, missed):
    return f'<package name="{name}"><counter type="LINE" covered="{covered}" missed="{missed}"/></package>'


def coverage(*packages, total=(0, 0)):
    return (f'<report name="r">{"".join(packages)}'
            f'<counter type="LINE" covered="{total[0]}" missed="{total[1]}"/></report>')


class CoverageSummaryTest(unittest.TestCase):
    def summary(self, report, *args):
        return run_script("coverage_summary.py", report, *args, before=("Coverage",))

    def test_below_the_minimum_fails(self):
        run = self.summary(coverage(package("com/a", 899, 101), total=(899, 101)), "--fail-under-line", "90")
        self.assertEqual(1, run.returncode, run.stderr)
        self.assertIn("89.9% is below", run.stdout)

    def test_exactly_the_minimum_passes(self):
        run = self.summary(coverage(package("com/a", 9, 1), total=(9, 1)), "--fail-under-line", "90")
        self.assertEqual(0, run.returncode, run.stdout + run.stderr)

    def test_a_report_without_lines_fails(self):
        run = self.summary('<report name="r"/>', "--fail-under-line", "90")
        self.assertEqual(1, run.returncode, run.stderr)
        self.assertIn("no lines", run.stdout)

    def test_only_leaves_other_packages_out_of_the_minimum(self):
        report = coverage(package("com/app/ui", 10, 0), package("com/shared", 0, 90), total=(10, 90))
        self.assertEqual(1, self.summary(report, "--fail-under-line", "90").returncode)
        run = self.summary(report, "--fail-under-line", "90", "--only", "com.app")
        self.assertEqual(0, run.returncode, run.stdout + run.stderr)
        self.assertNotIn("com.shared", run.stdout)
        self.assertIn("10 of 10 lines", run.stdout)

    def test_only_that_matches_nothing_fails(self):
        report = coverage(package("com/shared", 90, 0), total=(90, 0))
        run = self.summary(report, "--fail-under-line", "90", "--only", "com/app")
        self.assertEqual(1, run.returncode, run.stdout + run.stderr)


class CheckAndroidLintTest(unittest.TestCase):
    def check(self, *issues):
        return run_script("check_android_lint.py", f"<issues>{''.join(issues)}</issues>")

    def test_every_kind_of_issue_fails_with_its_file_and_line(self):
        run = self.check(
            '<issue id="NewApi" message="needs 33"><location file="src/A.java" line="7"/></issue>',
            '<issue id="MissingSuperCall" message="call super"><location file="src/B.java" line="9"/></issue>')
        self.assertEqual(1, run.returncode, run.stderr)
        self.assertIn("src/A.java,line=7::needs 33 [NewApi]", run.stdout)
        self.assertIn("src/B.java,line=9::call super [MissingSuperCall]", run.stdout)

    def test_an_issue_without_a_line_or_a_location_fails(self):
        run = self.check('<issue id="UnknownIssueId" message="no such&#10;check"><location file="build.gradle"/></issue>',
                         '<issue id="NewApi" message="needs 33"/>')
        self.assertEqual(1, run.returncode, run.stderr)
        self.assertIn("build.gradle::no such check", run.stdout)
        self.assertIn("::error::needs 33", run.stdout)

    def test_an_empty_report_passes(self):
        run = self.check()
        self.assertEqual(0, run.returncode, run.stdout + run.stderr)


if __name__ == "__main__":
    unittest.main()
