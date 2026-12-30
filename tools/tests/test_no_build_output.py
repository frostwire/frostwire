"""Git holds no output of a build: a search would find the outdated copies, and people edit them."""

import re
import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
# Cargo keeps the source of extra programs in src/bin.
OUTPUT = re.compile(r"(^|(?<!src)/)(bin|build|out|target)/|\.class$")


@unittest.skipUnless((ROOT / ".git").exists(), "not a git checkout")
class NoBuildOutputTest(unittest.TestCase):
    def test_git_holds_no_output_of_a_build(self):
        files = subprocess.run(["git", "ls-files", "-z"], cwd=ROOT, capture_output=True, text=True, check=True)
        tracked = files.stdout.split("\0")
        self.assertIn("Makefile", tracked)
        self.assertEqual([], [name for name in tracked if OUTPUT.search(name)])


if __name__ == "__main__":
    unittest.main()
