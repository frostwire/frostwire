#!/usr/bin/env python3
# Created by Angel Leon (@gubatron)
# Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
"""Runs one command while holding an exclusive lock, so several agents working in the same
checkout never run Gradle at the same time.

    python3 tools/gradle_lock.py ./gradlew test --tests '...'

The lock is a file in the system temp dir; it is released when the command ends, even if it
crashes, because the operating system drops flock locks with the process.
"""

import fcntl
import os
import subprocess
import sys
import tempfile
import time


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: gradle_lock.py <command> [args...]", file=sys.stderr)
        return 2
    path = os.path.join(tempfile.gettempdir(), "frostwire-gradle.lock")
    with open(path, "w", encoding="utf-8") as lock:
        start = time.monotonic()
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            print("gradle_lock: another build is running, waiting...", file=sys.stderr, flush=True)
            fcntl.flock(lock, fcntl.LOCK_EX)
            print(f"gradle_lock: got the lock after {time.monotonic() - start:.0f}s", file=sys.stderr, flush=True)
        return subprocess.call(sys.argv[1:])


if __name__ == "__main__":
    sys.exit(main())
