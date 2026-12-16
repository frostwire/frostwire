# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Run the real CLI against FrostWire's production Java search classes on loopback."""
import json
import os
from pathlib import Path
import queue
import subprocess
import tempfile
import threading
import time

ROOT = Path(__file__).resolve().parents[1]
TOOLS = Path(os.environ.get("ICEBRIDGE_RS_DIR", ROOT.parents[1] / "icebridge-rs")) / "tools/interop"


def classpath(work):
    output = work / "cp.txt"
    subprocess.run(["./gradlew", "--offline", "-q", "-I", TOOLS / "classpath.init.gradle",
                    "printRuntimeClasspath"], cwd=ROOT.parent / "desktop", check=True,
                   env=dict(os.environ, ICEBRIDGE_CP_OUT=str(output)))
    cp = output.read_text().strip()
    subprocess.run(["javac", "-proc:none", "-cp", cp, "-d", work, TOOLS / "java/JavaPeer.java",
                    TOOLS / "java/ControlClient.java"], check=True)
    return str(work) + os.pathsep + cp


def exercise(work, peer):
    messages = queue.Queue()

    def read_lines():
        for line in peer.stdout:
            messages.put(line.strip())

    threading.Thread(target=read_lines, daemon=True).start()

    def expect(prefix, command=None):
        if command:
            print(command, file=peer.stdin, flush=True)
        deadline = time.monotonic() + 25
        while time.monotonic() < deadline:
            line = messages.get(timeout=max(.1, deadline - time.monotonic()))
            if line.startswith(prefix):
                return line
        raise TimeoutError(prefix)

    def fw(*args):
        out = subprocess.check_output([ROOT / "target/release/fw", "--home", work / "home",
                                       "--json", *args], timeout=120)
        return json.loads(out)["data"]

    _, public, port = expect("READY ").split()
    for name, value in [("listen_interfaces", "127.0.0.1:0"), ("dht", "off"), ("lsd", "off"),
                        ("upnp", "off"), ("natpmp", "off")]:
        fw("settings", "set", name, value)
    fw("start")
    try:
        key = fw("icebridge", "identity", "--create")["public_key"]
        addr = fw("icebridge", "start", "--local", "--peer", "127.0.0.1:" + port)
        expect("OK", f"register {key} 127.0.0.1 {addr['port']} BOTH")
        for _ in range(60):
            if fw("icebridge", "status")["peers"]:
                break
            time.sleep(.2)
        else:
            raise TimeoutError("Java peer handshake")
        content = work / "studio.wav"
        content.write_bytes(b"local data" * 4096)
        torrent = work / "studio.torrent"
        fw("create-torrent", content, "--no-default-trackers", "--output", torrent)
        fw("icebridge", "share", torrent)
        request = f"search {key} {b'studio'.hex()}"
        answer = expect("SEARCHED", request)
        assert "rows=1 " in answer and "verified=true" in answer and content.name.encode().hex() in answer, answer
        print("Java verified the CLI's signed search result")
        digest = "ab" * 20
        expect("SHARED", f"share {digest} {b'archive.zip'.hex()} 987 1 {public} -")
        rows = fw("search", "-e", "icebridge", "archive")["results"]
        assert len(rows) == 1 and rows[0]["name"] == "archive.zip", rows
        assert rows[0]["magnet"] == "magnet:?xt=urn:btih:" + digest, rows
        print("CLI verified Java's signed result and returned the expected magnet")
    finally:
        fw("stop")


if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)
        # Published, deterministic test identity. Never use it on the public network.
        fixture = "01" * 29 + "176f99"
        cmd = ["java", "--enable-native-access=ALL-UNNAMED", "-cp", classpath(root),
               "icebridge.interop.JavaPeer", fixture, "127.0.0.1", "0"]
        with subprocess.Popen(cmd, text=True, stdin=subprocess.PIPE, stdout=subprocess.PIPE) as java:
            try:
                exercise(root, java)
            finally:
                java.terminate()
                try:
                    java.wait(timeout=5)
                except subprocess.TimeoutExpired:
                    java.kill()
