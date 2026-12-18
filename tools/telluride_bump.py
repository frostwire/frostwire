#!/usr/bin/env python3
"""Point FrostWire's fw CLI and changelogs at a published Telluride build.

    tools/telluride_bump.py BUILD --summary "what changes for users"

Run by the Telluride bump workflow (.github/workflows/telluride-bump.yml) after it moved the
telluride submodule. It changes three kinds of files, and only when they need it, so running it
twice changes nothing more:

- cli/Cargo.toml: the telluride-rs dependency becomes BUILD.0.0 (cargo update follows in CI);
- desktop/changelog.txt and android/changelog.txt: one "update:Telluride BUILD" line under the
  UNRELEASED header. A changelog whose top version is already released stops the run, because
  starting the next version is the maintainer's decision;
- cli/changelog.txt: the same news under UNRELEASED, which is added when missing.

The summary is plain language for users: no site names, lower case first word, no final period.
"""

from __future__ import annotations

import argparse
import re
import sys
from pathlib import Path

CARGO_DEP = re.compile(r'^(telluride = \{ package = "telluride-rs", version = ")([0-9.]+)(" \})$', re.M)
ENGINE = "the engine that finds the videos behind links"


class BumpError(Exception):
    """A file is not in the shape this tool expects; nothing was written for it."""


def app_line(build: int, summary: str, indent: str) -> str:
    """The Desktop or Android changelog line for BUILD."""
    return f"{indent}- update:Telluride {build}, {ENGINE}: {summary}"


def cli_line(build: int, summary: str) -> str:
    """The fw CLI changelog line for BUILD."""
    return f" - update: fw video uses Telluride build {build} (telluride-rs {build}.0.0): {summary}"


def top_section(lines: list[str]) -> list[str]:
    """The header line and the entries under it, up to the first blank line."""
    out = []
    for line in lines:
        if out and not line.strip():
            break
        out.append(line)
    return out


def mentions(section: list[str], build: int) -> bool:
    """True when a line of SECTION already announces Telluride BUILD."""
    pattern = re.compile(rf"Telluride (build )?{build}\b")
    return any(pattern.search(line) for line in section)


def bump_cargo(text: str, build: int) -> str:
    """cli/Cargo.toml with the telluride-rs requirement set to BUILD.0.0."""
    if not CARGO_DEP.search(text):
        raise BumpError("cli/Cargo.toml has no `telluride = { package = \"telluride-rs\", version = ... }` line")
    return CARGO_DEP.sub(rf"\g<1>{build}.0.0\g<3>", text, count=1)


def bump_app_changelog(text: str, build: int, summary: str, name: str) -> str:
    """A Desktop or Android changelog with the Telluride line first under its UNRELEASED header."""
    lines = text.split("\n")
    if not lines or "UNRELEASED" not in lines[0]:
        raise BumpError(
            f"{name}: the top version ({lines[0] if lines else 'none'}) is released; "
            "start the next version first, then run this again"
        )
    if mentions(top_section(lines), build):
        return text
    entry = next((line for line in lines[1:] if line.strip()), "   - ")
    indent = entry[: len(entry) - len(entry.lstrip())] or "   "
    return "\n".join([lines[0], app_line(build, summary, indent), *lines[1:]])


def bump_cli_changelog(text: str, build: int, summary: str) -> str:
    """The fw CLI changelog with the Telluride line under UNRELEASED (added when missing)."""
    lines = text.split("\n")
    if lines and lines[0].strip() == "UNRELEASED":
        if mentions(top_section(lines), build):
            return text
        return "\n".join([lines[0], cli_line(build, summary), *lines[1:]])
    return "\n".join(["UNRELEASED", cli_line(build, summary), "", *lines])


def check_summary(summary: str) -> str:
    """The summary, trimmed; refuses an empty one and one ending in a period."""
    summary = " ".join(summary.split())
    if not summary:
        raise BumpError("the summary is empty")
    if summary.endswith("."):
        raise BumpError("the summary ends in a period: the changelog lines have none")
    return summary


def run(root: Path, build: int, summary: str) -> list[str]:
    """Apply every change under ROOT; returns the files that changed."""
    summary = check_summary(summary)
    edits = {
        "cli/Cargo.toml": lambda t: bump_cargo(t, build),
        "desktop/changelog.txt": lambda t: bump_app_changelog(t, build, summary, "desktop/changelog.txt"),
        "android/changelog.txt": lambda t: bump_app_changelog(t, build, summary, "android/changelog.txt"),
        "cli/changelog.txt": lambda t: bump_cli_changelog(t, build, summary),
    }
    # compute every new text first: a refusal leaves all files as they were
    new = {}
    for rel, edit in edits.items():
        path = root / rel
        if not path.is_file():
            raise BumpError(f"{rel} not found under {root}")
        old = path.read_text(encoding="utf-8")
        new[rel] = (path, old, edit(old))
    changed = []
    for rel, (path, old, text) in new.items():
        if text != old:
            path.write_text(text, encoding="utf-8")
            changed.append(rel)
    return changed


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("build", type=int, help="the Telluride build number, e.g. 54")
    parser.add_argument("--summary", required=True, help="what changes for users, in plain words")
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1], help="the FrostWire checkout")
    args = parser.parse_args(argv)
    try:
        changed = run(args.root, args.build, args.summary)
    except BumpError as e:
        print(f"telluride_bump: {e}", file=sys.stderr)
        return 1
    print("telluride_bump: changed " + (", ".join(changed) if changed else "nothing (already up to date)"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
