"""The Gradle that builds our apps: only from gradle.org, and only the file with the known checksum."""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OFFICIAL = r"https\\://services\.gradle\.org/distributions/gradle-[\w.-]+\.zip"


def read(app):
    lines = (ROOT / app / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8").splitlines()
    return dict(line.split("=", 1) for line in lines if "=" in line)


class GradleWrapperTest(unittest.TestCase):
    def test_the_download_is_official_and_has_its_checksum(self):
        sums = {}
        for app in ("desktop", "android"):
            wrapper = read(app)
            url = wrapper["distributionUrl"]
            checksum = wrapper.get("distributionSha256Sum", "")
            self.assertRegex(url, re.compile(rf"^{OFFICIAL}$"), app)
            self.assertRegex(checksum, r"^[0-9a-f]{64}$", f"{app}: copy it from gradle.org/release-checksums")
            self.assertEqual(checksum, sums.setdefault(url, checksum), "one file, two checksums")
