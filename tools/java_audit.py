#!/usr/bin/env python3
"""Check the Java libraries that go in the desktop and Android apps for known vulnerabilities.

    make java-audit        (writes both lists with Gradle, then runs this)
    tools/java_audit.py desktop/build/shipped-libraries.txt android/build/shipped-libraries.txt

It asks the public OSV database (https://osv.dev), which has GitHub's advisories, about each library
and version. Exit status: 0 when nothing is known, 1 when something is, 2 when it could not find out:
a list that is empty or incomplete, or a database that doesn't answer, is never reported as clean.

An advisory that can't hurt us goes in tools/java-audit-ignored.txt, with a last day and the reason.
"""

from __future__ import annotations

import argparse
import datetime
import http.client
import json
import re
import ssl
import sys
import time
import urllib.parse
import urllib.request
from pathlib import Path

IGNORED = Path(__file__).resolve().parent / "java-audit-ignored.txt"
# Both apps ship these; the first comes with netty-all and the second is added in its own way.
EXPECTED = ("io.netty:netty-codec-http", "net.i2p:router")
# Has published vulnerabilities: if the database knows none, its answers mean nothing.
CANARY = "io.netty:netty-codec-http:4.1.100.Final"
# What ships without being a library that Gradle knows.
NOT_LISTED = ("the native code in our own libraries; the sources of Apache Commons IO and Lang and of "
              "MigLayout copied into common/ and desktop/; what the I2P router packs (json-simple, "
              "minidns, MaxMind, cybergarage, part of BouncyCastle)")
LIBRARY = re.compile(r"[\w.-]+:[\w.-]+:[\w.+-]+")
IGNORE = re.compile(r"(\S+)\s+(\d{4}-\d\d-\d\d)\s+(\S.*)")


class AuditError(Exception):
    """The check could not be done."""


def certificates():
    """The usual ones, or those of macOS: Python from python.org comes without any."""
    context = ssl.create_default_context()
    system = Path("/etc/ssl/cert.pem")
    if not context.get_ca_certs() and system.exists():
        context.load_verify_locations(system)
    return context


def ask_osv(path, body=None):
    """One request to the OSV database, tried three times."""
    data = None if body is None else json.dumps(body).encode()
    request = urllib.request.Request(
        f"https://api.osv.dev/v1/{path}", data, {"Content-Type": "application/json"})
    for attempt in range(3):
        try:
            with urllib.request.urlopen(request, timeout=30, context=certificates()) as reply:
                return json.load(reply)
        except (OSError, ValueError, http.client.HTTPException) as error:
            problem = error
            time.sleep(5 * (attempt + 1) if attempt < 2 else 0)
    raise AuditError(f"the OSV database did not answer: {problem}")


def read_libraries(file):
    """The libraries (group:name:version) and the jars kept in the repository that a list names."""
    lines = [line for line in file.read_text(encoding="utf-8").splitlines() if line]
    libraries = [line for line in lines if not line.startswith("file:")]
    for line in libraries:
        if not LIBRARY.fullmatch(line):
            raise AuditError(f"{file}: not a library: {line}")
    names = {line.rsplit(":", 1)[0] for line in libraries}
    missing = [name for name in EXPECTED if name not in names]
    if missing:
        raise AuditError(f"{file} is incomplete, it lacks {', '.join(missing)}")
    return libraries, [line[len("file:"):] for line in lines if line.startswith("file:")]


def read_ignored(file):
    """Advisory -> (last day, reason)."""
    ignored = {}
    for line in file.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        match = IGNORE.fullmatch(line.strip())
        if not match:
            raise AuditError(f"{file.name}: write 'advisory last-day reason', not: {line}")
        try:
            ignored[match[1]] = datetime.date.fromisoformat(match[2]), match[3]
        except ValueError as error:
            raise AuditError(f"{file.name}: {error}: {line}") from error
    return ignored


def find(libraries, osv):
    """Library -> the advisories known for it."""
    found = {}
    queries = [{"package": {"ecosystem": "Maven", "name": name}, "version": version}
               for name, version in (library.rsplit(":", 1) for library in libraries)]
    while queries:
        batch, queries = queries[:500], queries[500:]
        results = osv("querybatch", {"queries": batch}).get("results", [])
        if len(results) != len(batch):
            raise AuditError(f"the OSV database answered {len(results)} of {len(batch)} questions")
        for query, result in zip(batch, results):
            library = f"{query['package']['name']}:{query['version']}"
            if not set(result) <= {"vulns", "next_page_token"}:
                raise AuditError(f"unexpected answer about {library}: {result!r}")
            found.setdefault(library, []).extend(v["id"] for v in result.get("vulns", []))
            if result.get("next_page_token"):
                queries.append({**query, "page_token": result["next_page_token"]})
    return {library: sorted(set(ids)) for library, ids in found.items() if ids}


def describe(advisory, osv):
    """What it is and the versions that repair it."""
    details = osv(f"vulns/{urllib.parse.quote(advisory, safe='')}")
    fixed = sorted({event["fixed"] for affected in details.get("affected", [])
                    for span in affected.get("ranges", []) for event in span.get("events", [])
                    if "fixed" in event})
    # The text is from outside: on one line and without # it can't give orders to GitHub's runner.
    summary = " ".join(details.get("summary", "no summary").replace("#", " ").split())
    return f"{summary} (fixed in: {', '.join(fixed) or 'no version yet'})"


def audit(files, ignored_file, osv, today):
    ignored = read_ignored(ignored_file)
    libraries, kept = set(), set()
    for file in files:
        more_libraries, more_kept = read_libraries(file)
        libraries.update(more_libraries)
        kept.update(more_kept)
    found = find(sorted(libraries | {CANARY}), osv)
    if CANARY not in found:
        raise AuditError(f"the OSV database knows nothing about {CANARY}, so its answers mean nothing")
    if CANARY not in libraries:
        del found[CANARY]

    bad = 0
    for library, advisories in sorted(found.items()):
        for advisory in advisories:
            last_day, reason = ignored.get(advisory, (None, None))
            if last_day and today <= last_day:
                print(f"ignored until {last_day}: {library} {advisory}: {reason}")
                continue
            bad += 1
            print(f"VULNERABLE: {library}\n  https://osv.dev/{advisory}: {describe(advisory, osv)}")
            if last_day:
                print(f"  it was ignored until {last_day}: {reason}")
    print(f"{len(libraries)} libraries checked, {bad} open advisories.")
    print(f"Not checked: {NOT_LISTED}; and these jars that are kept or made in the repository: "
          f"{', '.join(sorted(kept)) or 'none'}")
    return 1 if bad else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("lists", nargs="+", type=Path, help="files written by the Gradle task shippedLibraries")
    args = parser.parse_args()
    try:
        return audit(args.lists, IGNORED, ask_osv, datetime.date.today())
    except (AuditError, OSError) as error:
        print(f"java_audit: could not check: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
