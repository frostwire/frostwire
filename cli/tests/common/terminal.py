# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Run one fw command with terminal streams on Linux and macOS."""
import errno
import os
import pty
import subprocess
import sys

master, slave = pty.openpty()
with subprocess.Popen(sys.argv[2:], stdin=slave, stdout=slave, stderr=slave) as child:
    os.close(slave)
    try:
        if sys.argv[1]:
            os.write(master, sys.argv[1].encode())
        while True:
            try:
                block = os.read(master, 8192)
            except OSError as error:
                if error.errno != errno.EIO:
                    raise
                break
            if not block:
                break
            sys.stdout.buffer.write(block)
    finally:
        os.close(master)
    sys.exit(child.wait())
