#!/usr/bin/env python3
# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Write THIRD_PARTY.txt: the licenses of everything inside the fw programs we publish.

notices/native.txt, kept by hand, covers what does not come from crates.io: Boost, OpenSSL, musl,
the C++ runtimes and Rust's standard library. The rest comes from the license files of the crates
that end up in fw on any release platform, and from the first comment of the JavaScript they bundle. `fw licenses` prints the result.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys

CLI = Path(__file__).resolve().parent.parent
OUTPUT = CLI / "THIRD_PARTY.txt"
NATIVE = CLI / "notices" / "native.txt"
# The platforms of .github/workflows/cli-release.yml.
TARGETS = (
    "aarch64-apple-darwin",
    "x86_64-apple-darwin",
    "aarch64-unknown-linux-musl",
    "x86_64-unknown-linux-musl",
    "x86_64-pc-windows-msvc",
)
# Crates published without their license file, and the crate of the same project that has it.
SAME_PROJECT = {"rquickjs-core": "rquickjs", "rquickjs-sys": "rquickjs"}
# Folders whose code is not compiled into fw.
NOT_SHIPPED = {"test", "tests", "examples", "benches", "fuzz", "wasi-libc"}
LICENSE_FILE = re.compile(
    r"(un)?licen[cs]e|copying|copyright|notice|patents|third[-_]party.*\.(md|txt)$", re.I
)
CODE = {".rs", ".py", ".h", ".c", ".go", ".json", ".toml", ".yml", ".html"}
MIT_OR_APACHE = re.compile(r"\bMIT\s*(OR|/)\s*Apache-2\.0|Apache-2\.0\s*(OR|/)\s*MIT\b")
RULE = "=" * 78


class MissingLicense(Exception):
    """A crate that ships in fw has no license text."""


def shipped_crates():
    """(name, version) of every crate linked into fw on any release platform."""
    crates = set()
    for target in TARGETS:
        tree = subprocess.run(
            ["cargo", "tree", "--locked", "--edges", "normal,no-proc-macro", "--target", target,
             "--prefix", "none", "--format", "{p}"],
            cwd=CLI, check=True, capture_output=True, text=True, encoding="utf-8").stdout
        for line in filter(None, tree.splitlines()):
            name, version = line.split(" ")[:2]
            crates.add((name, version.removeprefix("v")))
    metadata = json.loads(subprocess.run(
        ["cargo", "metadata", "--locked", "--format-version", "1"],
        cwd=CLI, check=True, capture_output=True, text=True, encoding="utf-8").stdout)
    return [p for p in metadata["packages"]
            if (p["name"], p["version"]) in crates and p["name"] != "frostwire"]


def license_files(folder):
    """The license files of a crate, its own first, then those of the code it bundles."""
    found = []
    for path in folder.rglob("*"):
        inside = path.relative_to(folder)
        if not path.is_file() or path.suffix.lower() in CODE:
            continue
        if NOT_SHIPPED.intersection(inside.parts[:-1]):
            continue
        if LICENSE_FILE.match(path.name) or inside.parts[0] == "LICENSES":
            found.append(inside)
    return sorted(found, key=lambda p: (len(p.parts), str(p)))


def script_notice(path):
    """The first comment of a bundled script: it names the libraries inside and their licenses."""
    comment = re.match(r"/\*!?(.*?)\*/", path.read_text(encoding="utf-8"), re.S)
    if not comment or "icense" not in comment[1]:
        raise MissingLicense(f"{path} does not start with a license comment")
    return "\n".join(re.sub(r"^ \* ?", "", line) for line in comment[1].splitlines()).strip()


def texts_of(package):
    """The license texts that come with a crate. Of "MIT or Apache 2.0", fw takes MIT."""
    folder = Path(package["manifest_path"]).parent
    files = license_files(folder)
    if package["name"] not in SAME_PROJECT and not any(
            len(f.parts) == 1 or f.parts[0] == "LICENSES" for f in files):
        raise MissingLicense(f"{package['name']} {package['version']} has no license file: "
                             "see SAME_PROJECT in scripts/notices.py")
    own = [f for f in files if len(f.parts) == 1]
    if MIT_OR_APACHE.search(package["license"] or "") and any("MIT" in f.name.upper() for f in own):
        files = [f for f in files if f not in own or "APACHE" not in f.name.upper()]
    scripts = [f for f in sorted(folder.rglob("*.min.js"))
               if not NOT_SHIPPED.intersection(f.relative_to(folder).parts)]
    return [(folder / f).read_text(encoding="utf-8", errors="replace") for f in files] + [
        script_notice(f) for f in scripts]


def render(packages, native):
    """The whole page. Crates have no version, so that most updates leave it as it is."""
    names, licenses, used_by = {p["name"] for p in packages}, {}, {}
    for package in sorted(packages, key=lambda p: (p["name"], p["version"])):
        name = package["name"]
        licenses.setdefault(name, package["license"] or "see its text")
        if SAME_PROJECT.get(name, name) not in names:
            raise MissingLicense(f"{SAME_PROJECT[name]}, whose license {name} uses, is not in fw")
        for text in texts_of(package):
            # The same text can be wrapped or indented in another way.
            users = used_by.setdefault(" ".join(text.split()), (text, []))[1]
            if name not in users:
                users.append(name)
    for name, other in SAME_PROJECT.items():
        if name in names:
            for _, users in used_by.values():
                if other in users and name not in users:
                    users.append(name)
    width = max(map(len, licenses), default=0)
    page = [
        "fw (FrostWire for the command line) is under the MIT license. Its programs contain the",
        "software below, under these licenses. Some of it is only in the programs for one system.",
        "", native.strip(), "", RULE, "RUST LIBRARIES", RULE, "",
        "Their source code is at https://crates.io/crates/NAME.", "",
        *(f"{name:<{width}}  {text}" for name, text in licenses.items()),
    ]
    for text, users in used_by.values():
        lines = [line.rstrip() for line in text.replace("\f", "").splitlines()]
        page += ["", RULE, *wrap(users), RULE, "", "\n".join(lines).strip("\n")]
    return "\n".join(page) + "\n"


def wrap(names):
    lines = [""]
    for name in names:
        if lines[-1] and len(lines[-1]) + len(name) + 2 > len(RULE):
            lines.append("")
        lines[-1] += (", " if lines[-1] else "") + name
    return [line + "," for line in lines[:-1]] + lines[-1:]


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="fail if the file is out of date")
    args = parser.parse_args(argv)
    try:
        page = render(shipped_crates(), NATIVE.read_text(encoding="utf-8"))
    except MissingLicense as e:
        sys.exit(str(e))
    if not args.check:
        OUTPUT.write_text(page, encoding="utf-8", newline="\n")
    elif not OUTPUT.is_file() or OUTPUT.read_text(encoding="utf-8") != page:
        sys.exit("THIRD_PARTY.txt is out of date: run make notices and commit it")


if __name__ == "__main__":
    main()
