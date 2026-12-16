# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Check the release recipe's Intel Mac dependency override without compiling."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest


class PortableMacTest(unittest.TestCase):
    def test_explicit_openssl_prefix_needs_no_brew(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            lib = root / "openssl" / "lib"
            lib.mkdir(parents=True)
            for name in ("libssl.a", "libcrypto.a"):
                (lib / name).write_text("fixture")
            for name in ("brew", "codesign", "otool"):
                script = root / name
                script.write_text("#!/bin/sh\n" + ("touch brew-called\nexit 1\n" if name == "brew" else "exit 0\n"))
                script.chmod(0o755)
            env = dict(os.environ, PATH=tmp + os.pathsep + os.environ["PATH"],
                       OPENSSL_ROOT_DIR=str(lib.parent))
            makefile = Path(__file__).resolve().parents[1] / "Makefile"
            subprocess.run(["make", "-f", makefile, "portable-macos", "CARGO_CMD=true"],
                           cwd=root, env=env, check=True, stdout=subprocess.DEVNULL)
            self.assertFalse((root / "brew-called").exists())
            for name in ("libssl.a", "libcrypto.a"):
                self.assertEqual((root / "target/static" / name).read_text(), "fixture")
