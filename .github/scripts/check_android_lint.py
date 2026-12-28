#!/usr/bin/env python3
"""Fails when Android lint, run with -PlintCrashChecks, reports anything.

That property limits lint to the checks in android/build.gradle that predict a crash, such as a call
to an API newer than minSdk (frostwire/frostwire#1400). They compile and can pass every test. Lint's
own abortOnError ignores those that are only warnings, so this reads the report. A check that lint
doesn't know, because its name is wrong or lint dropped it, is in the report too and fails.

Usage: check_android_lint.py android/build/reports/lint-results-plus1Debug.xml
"""
import os
import sys
import xml.etree.ElementTree as ET

issues = list(ET.parse(sys.argv[1]).getroot().iter("issue"))
for issue in issues:
    # One line: GitHub ends an annotation at the first line break.
    message = " ".join(f"{issue.get('message')} [{issue.get('id')}]".split())
    location = next(issue.iter("location"), None)
    if location is None:
        print(f"::error::{message}")
        continue
    # GitHub annotations want a repository-relative path and a separate line field.
    path = os.path.relpath(location.get("file"), os.environ.get("GITHUB_WORKSPACE", os.getcwd()))
    line = f",line={location.get('line')}" if location.get("line") else ""
    print(f"::error file={path}{line}::{message}")
if issues:
    print(f"{len(issues)} lint issue(s) that can crash the app.")
    sys.exit(1)
print("No lint issues that can crash the app.")
