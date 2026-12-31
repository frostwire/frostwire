"""What `make check` runs, so that a commit that passes it does not fail later in CI."""

import subprocess
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]


class MakeCheckTest(unittest.TestCase):
    def test_the_checks_of_a_commit_look_for_missing_javadoc(self):
        for target, modules in (("desktop-check", "common desktop"), ("android-check", "common android")):
            commands = subprocess.run(["make", "-n", target], cwd=ROOT, capture_output=True, text=True,
                                      check=True).stdout
            self.assertIn(f"tools/doc-coverage/run.sh {modules}\n", commands, target)


if __name__ == "__main__":
    unittest.main()
