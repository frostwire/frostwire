#!/usr/bin/env python3
# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Write or check the Rust license notices for fw, desktop or Android."""
import argparse
from dataclasses import dataclass
import json
import os
from pathlib import Path
import re
import subprocess
import sys

CLI = Path(__file__).resolve().parent.parent
ROOT = CLI.parent
NOTICES = CLI / "notices"
NATIVE = (NOTICES / "native.txt").read_text(encoding="utf-8")
RULE = "=" * 78
# The shared LLVM, musl (also used by libm) and Rust texts follow fw's Boost license.
RUST = RULE + "\n" + NATIVE[NATIVE.index("LLVM's compiler-rt and libunwind"):]
# cli-release.yml and Telluride's rs-release.yml use the same platforms.
DESKTOP_TARGETS = (
    "aarch64-apple-darwin",
    "x86_64-apple-darwin",
    "aarch64-unknown-linux-musl",
    "x86_64-unknown-linux-musl",
    "x86_64-pc-windows-msvc",
)


@dataclass(frozen=True)
class Product:
    """What one page covers: the Cargo folders built into it, and where it is written."""
    builds: tuple[Path, ...]
    targets: tuple[str, ...]
    heading: str
    native: str
    output: Path


PRODUCTS = {
    "fw": Product(
        (CLI,), DESKTOP_TARGETS,
        "fw (FrostWire for the command line) is under the MIT license. Its programs contain the\n"
        "software below, under these licenses. Some of it is only in the programs for one system.",
        NATIVE, CLI / "THIRD_PARTY.txt"),
    "desktop": Product(
        (ROOT / "telluride", ROOT / "icebridge-rs"), DESKTOP_TARGETS,
        "Rust libraries in telluride and icebridge-relay for FrostWire Desktop.",
        RUST, ROOT / "desktop/resources/licenses/RUST.txt"),
    "android": Product(
        (ROOT / "telluride/jni", ROOT / "icebridge-rs/jni"),
        ("aarch64-linux-android", "x86_64-linux-android"),
        "Rust libraries in FrostWire for Android (libtelluride_jni.so and libicebridge_jni.so).",
        RUST, ROOT / "android/assets/licenses/RUST.txt"),
}

# Packages that only wrap the ones listed: they bring no code of other people.
WRAPPERS = {"frostwire", "telluride-jni", "icebridge-jni"}
# Crates published without their license file, and the crate of the same project that has it.
SAME_PROJECT = {"rquickjs-core": "rquickjs", "rquickjs-sys": "rquickjs"}
# Folders whose code is not compiled into the products.
NOT_SHIPPED = {"test", "tests", "examples", "benches", "fuzz", "wasi-libc", "target", ".git"}
LICENSE_FILE = re.compile(
    r"(un)?licen[cs]e|copying|copyright|notice|patents|third[-_]party.*\.(md|txt)$", re.I
)
CODE = {".rs", ".py", ".h", ".c", ".go", ".json", ".toml", ".yml", ".html"}
MIT_OR_APACHE = re.compile(r"\bMIT\s*(OR|/)\s*Apache-2\.0|Apache-2\.0\s*(OR|/)\s*MIT\b")


class MissingLicense(Exception):
    """A shipped crate has no license text."""


def dependencies(build, targets):
    """The packages linked into one build on any of the targets."""
    def cargo(*args):
        return subprocess.check_output(["cargo", *args, "--locked"], cwd=build, encoding="utf-8")

    crates = set()
    for target in targets:
        tree = cargo("tree", "--edges", "normal,no-proc-macro", "--target", target,
                     "--prefix", "none", "--format", "{p}")
        for line in filter(None, tree.splitlines()):
            name, version = line.split(" ")[:2]
            crates.add((name, version.removeprefix("v")))
    metadata = json.loads(cargo("metadata", "--format-version", "1"))
    return [p for p in metadata["packages"]
            if (p["name"], p["version"]) in crates and p["name"] not in WRAPPERS]


def shipped_crates(product):
    return {p["id"]: p for build in product.builds
            for p in dependencies(build, product.targets)}.values()


def notice_files(folder):
    """Own licenses first, then bundled licenses and scripts. Skip local build outputs."""
    files, scripts = [], []
    for root, dirs, names in os.walk(folder):
        dirs[:] = [d for d in dirs if d not in NOT_SHIPPED]
        for name in names:
            path = Path(root) / name
            inside = path.relative_to(folder)
            if name.endswith(".min.js"):
                scripts.append(path)
            if path.suffix.lower() not in CODE and (
                    LICENSE_FILE.match(name) or inside.parts[0] == "LICENSES"):
                files.append(inside)
    return sorted(files, key=lambda p: (len(p.parts), str(p))), sorted(scripts)


def script_notice(path):
    """The first comment of a bundled script: it names the libraries inside and their licenses."""
    comment = re.match(r"/\*!?(.*?)\*/", path.read_text(encoding="utf-8"), re.S)
    if not comment or "icense" not in comment[1]:
        raise MissingLicense(f"{path} does not start with a license comment")
    return "\n".join(re.sub(r"^ \* ?", "", line) for line in comment[1].splitlines()).strip()


def texts_of(package):
    """The license texts that come with a crate. Of "MIT or Apache 2.0", we take MIT."""
    folder = Path(package["manifest_path"]).parent
    files, scripts = notice_files(folder)
    if package["name"] not in SAME_PROJECT and not any(
            len(f.parts) == 1 or f.parts[0] == "LICENSES" for f in files):
        # jni 0.22.5 omits the repository's LICENSE-MIT (jni-rs/jni-rs@f396f5a9).
        if (package["name"], package["version"]) == ("jni", "0.22.5"):
            return [(NOTICES / "jni-MIT.txt").read_text(encoding="utf-8")]
        raise MissingLicense(f"{package['name']} {package['version']} has no license file: "
                             "see SAME_PROJECT in scripts/notices.py")
    own = [f for f in files if len(f.parts) == 1]
    if MIT_OR_APACHE.search(package["license"] or "") and any("MIT" in f.name.upper() for f in own):
        files = [f for f in files if f not in own or "APACHE" not in f.name.upper()]
    return [(folder / f).read_text(encoding="utf-8", errors="replace") for f in files] + [
        script_notice(f) for f in scripts]


def render(packages, product):
    """The whole page. Crates have no version, so that most updates leave it as it is."""
    names, licenses, used_by = {p["name"] for p in packages}, {}, {}
    for package in sorted(packages, key=lambda p: (p["name"], p["version"])):
        name = package["name"]
        licenses.setdefault(name, package["license"] or "see its text")
        if SAME_PROJECT.get(name, name) not in names:
            raise MissingLicense(f"{SAME_PROJECT[name]}, whose license {name} uses, is not shipped")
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
        product.heading, "", product.native.strip(), "", RULE, "RUST LIBRARIES", RULE, "",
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
    parser.add_argument("product", nargs="?", choices=PRODUCTS, default="fw")
    args = parser.parse_args(argv)
    product = PRODUCTS[args.product]
    output = product.output
    try:
        page = render(shipped_crates(product), product)
    except MissingLicense as e:
        sys.exit(str(e))
    if not args.check:
        output.write_text(page, encoding="utf-8", newline="\n")
    elif not output.is_file() or output.read_text(encoding="utf-8") != page:
        command = "make notices"
        if args.product != "fw":
            command = f"python3 scripts/notices.py {args.product}"
        sys.exit(f"{output} is out of date: run {command} in cli and commit it")


if __name__ == "__main__":
    main()
