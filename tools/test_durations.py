#!/usr/bin/env python3
"""Writes desktop/test-durations.txt from the JUnit XML of a full desktop test run.

    cd desktop && ./gradlew test && python3 ../tools/test_durations.py

Balanced for CI instead: download the "test-results-N" artifacts of a green "desktop tests" run
(gh run download <run-id> -D /tmp/results -p 'test-results-*') and pass the folders:

    python3 tools/test_durations.py /tmp/results/test-results-1 /tmp/results/test-results-2 ...

CI shards the desktop tests (-PtestShard=i/n in desktop/build.gradle) and balances the slices with this
file: one "seconds class" line per test class, slowest first. A class missing from the file still runs
(it goes to a slice by the hash of its name); regenerate the file now and then so the slices stay even.
"""
import glob
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
RESULTS = os.path.join(HERE, "..", "desktop", "build", "test-results", "test")
OUT = os.path.join(HERE, "..", "desktop", "test-durations.txt")


def durations(results_dir):
    """{test class: seconds} from the TEST-*.xml files of a Gradle run."""
    rows = {}
    for path in glob.glob(os.path.join(results_dir, "TEST-*.xml")):
        with open(path, errors="ignore") as f:
            head = f.read(4000)
        m = re.search(r'<testsuite name="([^"$]+)[^"]*" tests="\d+".*?time="([\d.]+)"', head)
        if m:
            rows[m.group(1)] = rows.get(m.group(1), 0.0) + float(m.group(2))
    return rows


def render(rows):
    lines = ["# seconds class: written by tools/test_durations.py, read by -PtestShard in desktop/build.gradle"]
    for name, secs in sorted(rows.items(), key=lambda kv: (-kv[1], kv[0])):
        lines.append(f"{secs:.2f} {name}")
    return "\n".join(lines) + "\n"


def main(argv):
    rows = {}
    for folder in argv[1:] or [RESULTS]:
        for name, secs in durations(folder).items():
            rows[name] = rows.get(name, 0.0) + secs
    if not rows:
        print("no test results found - run ./gradlew test first, or pass the result folders", file=sys.stderr)
        return 1
    with open(OUT, "w") as f:
        f.write(render(rows))
    print(f"{len(rows)} classes, {sum(rows.values()):.0f} s -> {OUT}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
