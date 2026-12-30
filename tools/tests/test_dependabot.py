"""How Dependabot groups the updates of the Java libraries."""

import re
import unittest
from pathlib import Path

CONFIG = Path(__file__).resolve().parents[2] / ".github" / "dependabot.yml"


def groups_by_app(text):
    """The names and settings of the groups of each Gradle project, in the order of the file."""
    apps = {}
    for entry in text.split("\n  - package-ecosystem: ")[1:]:
        if entry.startswith('"gradle"'):
            directory = re.search(r'directory: "/(.+)"', entry).group(1)
            groups = entry.split("\n    groups:\n", 1)[1]
            apps[directory] = re.findall(r"^      ([\w-]+):\n((?:        .+\n?)+)", groups, re.MULTILINE)
    return apps


class DependabotTest(unittest.TestCase):
    def test_i2p_is_taken_out_before_the_group_of_all_libraries(self):
        apps = groups_by_app(CONFIG.read_text(encoding="utf-8"))
        self.assertEqual({"desktop", "android"}, set(apps))
        for app, groups in apps.items():
            with self.subTest(app):
                # A library goes to the first group that it matches.
                self.assertEqual(["i2p", f"{app}-minor-patch"], [name for name, _ in groups])
                self.assertIn('patterns: ["net.i2p*"]', groups[0][1])


if __name__ == "__main__":
    unittest.main()
