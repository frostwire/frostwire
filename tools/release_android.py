#!/usr/bin/env python3
"""Releases FrostWire for Android in one command, in phases that can be restarted.

    tools/release_android.py                  dry run: the plan, and the state of every phase
    tools/release_android.py --go             everything, from the first phase not done yet
    tools/release_android.py --go --from build        restart from a phase (it and the ones after run again)
    tools/release_android.py --go --only ota          run one phase
    tools/release_android.py --go --apk PATH          use an APK built by hand instead of the CI build
    tools/release_android.py --go --blog-url URL      record the blog post once it is published
    tools/release_android.py --go --skip-blog         an unattended run: do not stop for the blog post
    tools/release_android.py status

What it does, in order (the version comes from android/AndroidManifest.xml):

  preflight   clean tree, master equals both remotes, versions agree, release files exist, tools work
  changelog   dates the top "UNRELEASED" section of android/changelog.txt, commits and pushes it
  build       dispatches the signed "Build Android" workflow of frostwire-tools (the keystore is a
              secret of that repo, never on this machine) and downloads the APK, or takes --apk
  verify      signature, version, the Telluride libraries, R8's reflection target, sha256
  tag         waits for green CI on the commit, tags frostwire-android-<ver>-build-<build>, pushes it
  github      the GitHub release: the post in android/release/post.md, the full changelog, the APK
  website     frostwire.com's config.php (two values), pushed and pulled on virginia1
  ota         update.frostwire.com/android.php: version, highlights, update and market messages
  blog        writes the post as HTML; posting it is done in the browser, then --blog-url records it
  final       the release, the download link, the website and the OTA answer what they should

The copy lives in git for review: android/release/post.md (blog post and release body),
android/release/ota.json (highlights and the en/es/pt/fr messages). The Telluride libraries of the APK
are of the build that fw uses (cli/Cargo.toml). Nothing is ever tagged moved or forced.
"""
import argparse
import datetime
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLOUD = Path(os.environ.get("FROSTWIRE_CLOUD", Path.home() / "workspace" / "frostwire-cloud"))
SERVER = os.environ.get("FROSTWIRE_SERVER", "ubuntu@virginia1")
SERVER_CHECKOUT = "/mnt/ebs/frostwire-files/frostwire-cloud"
REPO = "frostwire/frostwire"
TOOLS_REPO = "frostwire/frostwire-tools"
WORKFLOW = "build-android.yml"
EXPECTED_SIGNER = "01618dba36532ffcf9d5cee90a49107c4dce5e6842c179ea8365839960f82dc1"
# What android/rust-native.gradle builds for each ABI.
RUST_LIBRARIES = ("libtelluride_jni.so", "libicebridge_jni.so")
CI_JOBS = ("android unit tests", "Build", "desktop tests")
MONTHS = ["JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"]
PHASES = ["preflight", "changelog", "build", "verify", "tag", "github", "website", "ota", "blog", "final"]


class ReleaseError(Exception):
    """Something that has to be fixed (or decided by a person) before the release goes on."""


# ----------------------------------------------------------------------------------------------
# Pure functions: versions, changelog, release body, the two PHP files, the blog's HTML
# ----------------------------------------------------------------------------------------------


def telluride_tag(cargo):
    """The Telluride release that cli/Cargo.toml uses; the bump workflow moves it with the changelogs."""
    match = re.search(r'^telluride = .*version = "(\d+)\.', cargo, re.MULTILINE)
    if not match:
        raise ReleaseError("cli/Cargo.toml does not say which Telluride build it uses")
    return f"telluride-build-{match.group(1)}"


def manifest_version(manifest_text):
    """(versionName, versionCode) of AndroidManifest.xml; a commented example never matches."""
    name = re.search(r'android:versionName="([^"]+)"', manifest_text)
    code = re.search(r'android:versionCode="(\d+)"', manifest_text)
    if not name or not code:
        raise ReleaseError("AndroidManifest.xml has no versionName/versionCode")
    return name.group(1), code.group(1)


HEADER_RE = re.compile(r"^FrostWire (\S+) build (\d+)(?: (\S+))?\s*$")


def parse_header(line):
    """(version, build, date) of a changelog header; date is 'UNRELEASED' or e.g. 'DEC/03/2026'."""
    m = HEADER_RE.match(line)
    if not m:
        raise ReleaseError(f"not a changelog header: {line!r}")
    return m.group(1), m.group(2), m.group(3)


def date_label(day):
    return f"{MONTHS[day.month - 1]}/{day.day:02d}/{day.year}"


def dated_changelog(text, version, build, day):
    """The changelog with its top header dated: 'FrostWire 3.3.0 build 782 DEC/03/2026'."""
    head, _, rest = text.partition("\n")
    v, b, date = parse_header(head)
    if (v, b) != (version, build):
        raise ReleaseError(f"changelog header is {v} build {b}, the manifest says {version} build {build}")
    if date != "UNRELEASED":
        return text
    return f"FrostWire {version} build {build} {date_label(day)}\n{rest}"


def changelog_section(text):
    """The entries under the top header, up to the next release's header, trailing blanks dropped."""
    lines = text.split("\n")[1:]
    out = []
    for line in lines:
        if line.startswith("FrostWire "):
            break
        out.append(line)
    while out and not out[-1].strip():
        out.pop()
    return out


def release_body(post_md, section, version, build):
    """The GitHub release body: the post, then the full changelog verbatim."""
    post = post_md.strip()
    if not post.startswith("#"):
        post = f"# FrostWire {version} build {build}\n\n{post}"
    return f"{post}\n\n## Full changelog\n\n" + "\n".join(section) + "\n"


def apk_url(version, build):
    return (
        f"https://github.com/{REPO}/releases/download/frostwire-android-{version}-build-{build}/"
        f"frostwire-android-release-{version}-b{build}-plus.apk"
    )


def edit_config_php(text, version, build):
    """frostwire.com's config.php with the two Android values changed, nothing else touched."""
    out, n1 = re.subn(
        r"(\$FROSTWIRE_VERSIONS = array\((?:.|\n)*?'apk' => ')[^']*(')", rf"\g<1>{version}\2", text, count=1
    )
    out, n2 = re.subn(r"(\$ANDROID_BUILD = ')[^']*(';)", rf"\g<1>{build}\2", out, count=1)
    if n1 != 1 or n2 != 1:
        raise ReleaseError("config.php does not have the 'apk' version and $ANDROID_BUILD this tool edits")
    return out


def _php_lines(strings, indent=" "):
    return ",\n".join(f"{indent}{json.dumps(s, ensure_ascii=False)}" for s in strings)


def _php_messages(messages):
    return ",\n".join(f"  {json.dumps(k)}:{json.dumps(v, ensure_ascii=False)}" for k, v in messages.items())


def edit_ota_php(text, ota, label):
    """update.frostwire.com/android.php for this release; the config block is left untouched."""
    version, build = ota["version"], ota["build"]
    fill = lambda s: s.replace("{version}", version).replace("{build}", build).replace("{date}", label)
    out, n = re.subn(r"\$version='[^']*';", f"$version='{version}';", text, count=1)
    out, m = re.subn(r"\$build='[^']*';", f"$build='{build}';", out, count=1)
    if n != 1 or m != 1:
        raise ReleaseError("android.php has no $version/$build line to edit")
    blocks = [
        (r'("changelog": \[\n)(?:.|\n)*?(\n\],)', _php_lines([fill(s) for s in ota["highlights"]])),
        (r'("updateMessages":\s*\{\n)(?:.|\n)*?(\n\},)', _php_messages({k: fill(v) for k, v in ota["updateMessages"].items()})),
        (r'("marketMessages":\s*\{\n)(?:.|\n)*?(\n\},)', _php_messages({k: fill(v) for k, v in ota["marketMessages"].items()})),
    ]
    for pattern, body in blocks:
        out, k = re.subn(pattern, lambda mm, body=body: mm.group(1) + body + mm.group(2), out, count=1)
        if k != 1:
            raise ReleaseError(f"android.php has no block matching {pattern[:24]}")
    return out


def post_title(post_md):
    """The blog post's title: its first line, without the '#'."""
    return post_md.strip().split("\n", 1)[0].lstrip("# ").strip()


def render_html(markdown):
    """The few Markdown forms the post uses (heading, paragraph, list, **bold**, link) as HTML."""
    esc = lambda s: s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    link = lambda s: re.sub(r"\[([^\]]+)\]\((https?://[^)\s]+)\)", r'<a href="\2">\1</a>', esc(s))
    bold = lambda s: re.sub(r"\*\*(.+?)\*\*", r"<strong>\1</strong>", link(s))
    out, items = [], []

    def flush():
        if items:
            out.append("<ul>" + "".join(f"<li>{bold(i)}</li>" for i in items) + "</ul>")
            items.clear()

    for block in re.split(r"\n\s*\n", markdown.strip()):
        lines = [l for l in block.split("\n") if l.strip()]
        if all(l.lstrip().startswith("- ") for l in lines):
            items.extend(l.lstrip()[2:] for l in lines)
            flush()
            continue
        flush()
        text = " ".join(l.strip() for l in lines)
        m = re.match(r"^(#{1,3}) (.+)$", text)
        if m:
            level = len(m.group(1)) + 1 if len(m.group(1)) > 1 else 1
            out.append(f"<h{level}>{bold(m.group(2))}</h{level}>")
        else:
            out.append(f"<p>{bold(text)}</p>")
    return "\n".join(out) + "\n"


# ----------------------------------------------------------------------------------------------
# The APK
# ----------------------------------------------------------------------------------------------


def build_tools(sdk=None):
    sdk = Path(sdk or os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or Path.home() / "Library/Android/sdk")
    versions = sorted((sdk / "build-tools").glob("*"), key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.name)])
    if not versions:
        raise ReleaseError(f"no Android build-tools under {sdk}")
    return versions[-1]


def run(cmd, cwd=None, check=True, env=None, capture=True):
    r = subprocess.run(cmd, cwd=cwd, text=True, capture_output=capture, env=env)
    if check and r.returncode != 0:
        raise ReleaseError(f"{' '.join(map(str, cmd))} failed ({r.returncode}): {(r.stderr or r.stdout).strip()[:400]}")
    return r


def real_rel(rel):
    """rel as a path inside the cloud checkout with symlinks resolved (git will not add through one)."""
    return os.path.relpath((CLOUD / rel).resolve(), CLOUD.resolve())


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def apk_facts(apk, tools):
    """What the APK says about itself: version, signer, native libraries, the R8 reflection target."""
    badging = run([tools / "aapt2", "dump", "badging", apk]).stdout
    name = re.search(r"versionName='([^']*)'", badging)
    code = re.search(r"versionCode='(\d+)'", badging)
    cert = run([tools / "apksigner", "verify", "--print-certs", apk]).stdout
    signer = re.search(r"Signer #1 certificate SHA-256 digest: ([0-9a-f]{64})", cert)
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        dex = b"".join(z.read(n) for n in names if re.fullmatch(r"classes\d*\.dex", n))
    return {
        "versionName": name.group(1) if name else None,
        "versionCode": code.group(1) if code else None,
        "signer": signer.group(1) if signer else None,
        "libs": sorted(n for n in names if n.endswith(RUST_LIBRARIES)),
        "fenceFallback": b"acquireFenceFallback" in dex,
        "sha256": sha256_file(apk),
        "size": os.path.getsize(apk),
    }


def check_facts(facts, version, build):
    """The reasons this APK must not ship; empty when it can."""
    problems = []
    if facts["versionName"] != version:
        problems.append(f"versionName is {facts['versionName']}, expected {version}")
    if not facts["versionCode"] or int(facts["versionCode"]) % 10000 != int(build):
        problems.append(f"versionCode {facts['versionCode']} does not end in build {build}")
    if facts["signer"] != EXPECTED_SIGNER:
        problems.append(f"signed by {facts['signer']}, not the FrostWire release key")
    for abi in ("arm64-v8a", "x86_64"):
        for library in RUST_LIBRARIES:
            if f"lib/{abi}/{library}" not in facts["libs"]:
                problems.append(f"lib/{abi}/{library} is not in the APK")
    if not facts["fenceFallback"]:
        problems.append("acquireFenceFallback was removed by R8 (Netty reflection target)")
    return problems


# ----------------------------------------------------------------------------------------------
# State, git, GitHub
# ----------------------------------------------------------------------------------------------


class Release:
    def __init__(self, args):
        self.args = args
        self.go = args.go
        manifest = (ROOT / "android/AndroidManifest.xml").read_text()
        self.version, self.build = manifest_version(manifest)
        self.state = ROOT / ".release-android" / self.build
        self.today = datetime.date.today()

    # -- state ------------------------------------------------------------------------------
    def done(self):
        f = self.state / "done"
        return [l for l in f.read_text().split() if l] if f.exists() else []

    def mark(self, phase):
        self.state.mkdir(parents=True, exist_ok=True)
        with open(self.state / "done", "a") as f:
            f.write(phase + "\n")

    def reset_from(self, phase):
        keep = [p for p in self.done() if PHASES.index(p) < PHASES.index(phase)]
        self.state.mkdir(parents=True, exist_ok=True)
        (self.state / "done").write_text("".join(p + "\n" for p in keep))

    def log(self, msg):
        print(f"release-android: {msg}", flush=True)

    # -- git --------------------------------------------------------------------------------
    def head(self):
        return run(["git", "rev-parse", "HEAD"], cwd=ROOT).stdout.strip()

    def tag(self):
        return f"frostwire-android-{self.version}-build-{self.build}"

    def release_commit(self):
        """The commit the release is made of: the one that dated the changelog. Later commits (the
        desktop's, say) do not change what was built, so the APK, the CI check and the tag all refer
        to this one and not to whatever HEAD is by then."""
        recorded = self.state / "release-commit.txt"
        if recorded.exists():
            return recorded.read_text().strip()
        subject = f"[android] Release FrostWire {self.version} build {self.build} changelog"
        found = run(["git", "log", "-1", "--format=%H", "--fixed-strings", f"--grep={subject}"], cwd=ROOT).stdout.strip()
        return found or self.head()

    def remember_release_commit_if_missing(self):
        self.state.mkdir(parents=True, exist_ok=True)
        (self.state / "release-commit.txt").write_text(self.release_commit() + "\n")

    def remember_release_commit(self):
        self.state.mkdir(parents=True, exist_ok=True)
        (self.state / "release-commit.txt").write_text(self.head() + "\n")

    def push_both(self, repo=ROOT, ref="HEAD"):
        run(["git", "push", "origin", ref], cwd=repo)
        if repo == ROOT:
            run(["git", "push", "gubatron", ref if ref == "HEAD" else ref], cwd=repo)

    def ci_state(self, sha):
        out = run(["gh", "run", "list", "--repo", REPO, "--commit", sha, "--json", "name,status,conclusion", "--limit", "20"]).stdout
        runs = json.loads(out or "[]")
        state = {}
        for r in runs:
            state.setdefault(r["name"], r)
        return state

    def wait_ci_green(self, sha, timeout=45 * 60):
        deadline = time.time() + timeout
        while True:
            state = self.ci_state(sha)
            missing = [j for j in CI_JOBS if j not in state]
            bad = [j for j in CI_JOBS if j in state and state[j]["status"] == "completed" and state[j]["conclusion"] != "success"]
            if bad:
                raise ReleaseError(f"CI is red for {sha[:9]}: {', '.join(bad)}")
            if not missing and all(state[j]["status"] == "completed" for j in CI_JOBS):
                return
            if time.time() > deadline:
                raise ReleaseError(f"CI for {sha[:9]} did not finish in {timeout // 60} minutes")
            self.log(f"waiting for CI on {sha[:9]} ({', '.join(missing) or 'running'})")
            time.sleep(30)

    # -- the phases -------------------------------------------------------------------------
    def phase_preflight(self):
        problems = []
        if run(["git", "status", "--porcelain", "--untracked-files=no"], cwd=ROOT).stdout.strip():
            problems.append("tracked files are modified: commit, or save and revert, them first")
        branch = run(["git", "branch", "--show-current"], cwd=ROOT).stdout.strip()
        if branch != "master":
            problems.append(f"on branch {branch}, release from master")
        run(["git", "fetch", "-q", "origin"], cwd=ROOT)
        run(["git", "fetch", "-q", "gubatron"], cwd=ROOT)
        heads = {r: run(["git", "rev-parse", r], cwd=ROOT).stdout.strip() for r in ("HEAD", "origin/master", "gubatron/master")}
        if len(set(heads.values())) != 1:
            problems.append("HEAD, origin/master and gubatron/master differ: push or pull first")
        changelog = (ROOT / "android/changelog.txt").read_text()
        v, b, _ = parse_header(changelog.split("\n", 1)[0])
        if (v, b) != (self.version, self.build):
            problems.append(f"changelog header is {v} build {b}, the manifest says {self.version} build {self.build}")
        for name in ("post.md", "ota.json"):
            if not (ROOT / "android/release" / name).exists():
                problems.append(f"android/release/{name} is missing")
        ota_file = ROOT / "android/release/ota.json"
        if ota_file.exists():
            ota = json.loads(ota_file.read_text())
            if (ota["version"], ota["build"]) != (self.version, self.build):
                problems.append(f"ota.json is for {ota['version']} build {ota['build']}")
        run(["gh", "auth", "status"])
        run(["php", "-v"])
        build_tools()
        run(["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=15", SERVER, "true"])
        if not (CLOUD / ".git").exists():
            problems.append(f"{CLOUD} is not a checkout of frostwire-cloud")
        elif run(["git", "status", "--porcelain", "--untracked-files=no"], cwd=CLOUD).stdout.strip():
            problems.append(f"{CLOUD} has modified tracked files")
        if self.go and self.args.apk is None:
            state = self.ci_state(heads["HEAD"])
            bad = [j for j in CI_JOBS if j in state and state[j]["status"] == "completed" and state[j]["conclusion"] != "success"]
            if bad:
                problems.append(f"CI is red for HEAD: {', '.join(bad)}")
        if problems:
            raise ReleaseError("preflight failed:\n  - " + "\n  - ".join(problems))
        self.log(f"preflight ok: {self.version} build {self.build} at {self.head()[:9]}")

    def phase_changelog(self):
        path = ROOT / "android/changelog.txt"
        text = path.read_text()
        dated = dated_changelog(text, self.version, self.build, self.today)
        if dated == text:
            self.log("changelog already dated")
            if not (self.state / "release-commit.txt").exists():
                self.remember_release_commit_if_missing()
            return
        path.write_text(dated)
        run(["git", "add", "android/changelog.txt"], cwd=ROOT)
        run(["git", "commit", "-q", "-m", f"[android] Release FrostWire {self.version} build {self.build} changelog"], cwd=ROOT)
        self.push_both()
        self.remember_release_commit()
        self.log(f"changelog dated and pushed: {self.head()[:9]}")

    def phase_build(self):
        self.state.mkdir(parents=True, exist_ok=True)
        dest = self.state / "apk"
        dest.mkdir(exist_ok=True)
        if self.args.apk:
            src = Path(self.args.apk).expanduser().resolve()
            if not src.exists():
                raise ReleaseError(f"{src} does not exist")
            target = dest / src.name
            target.write_bytes(src.read_bytes())
            (self.state / "build.json").write_text(json.dumps({"source": "local", "path": str(src)}))
            self.log(f"using the APK you built: {src}")
            return
        sha = self.release_commit()
        tag = telluride_tag(run(["git", "show", f"{sha}:cli/Cargo.toml"], cwd=ROOT).stdout)
        started = datetime.datetime.now(datetime.timezone.utc)
        self.log(f"dispatching {WORKFLOW} for frostwire {sha[:9]} with Telluride {tag}")
        run(["gh", "workflow", "run", WORKFLOW, "--repo", TOOLS_REPO, "-f", f"frostwire_ref={sha}", "-f", f"telluride_tag={tag}"])
        run_id = self.find_dispatched_run(started)
        self.log(f"build run {run_id}: https://github.com/{TOOLS_REPO}/actions/runs/{run_id}")
        watch = subprocess.run(["gh", "run", "watch", str(run_id), "--repo", TOOLS_REPO, "--exit-status", "--interval", "30"], text=True, capture_output=True)
        if watch.returncode != 0:
            raise ReleaseError(f"the build failed: https://github.com/{TOOLS_REPO}/actions/runs/{run_id}")
        for old in dest.glob("*"):
            old.unlink()
        run(["gh", "run", "download", str(run_id), "--repo", TOOLS_REPO, "-n", "frostwire-android-release", "-D", str(dest)])
        (self.state / "build.json").write_text(json.dumps({"source": "ci", "run": run_id, "frostwire_ref": sha, "telluride": tag}))

    def find_dispatched_run(self, started):
        for _ in range(30):
            time.sleep(6)
            out = run(["gh", "run", "list", "--repo", TOOLS_REPO, "--workflow", WORKFLOW, "--event", "workflow_dispatch", "--limit", "5", "--json", "databaseId,createdAt"]).stdout
            for r in json.loads(out or "[]"):
                created = datetime.datetime.fromisoformat(r["createdAt"].replace("Z", "+00:00"))
                if created >= started - datetime.timedelta(seconds=15):
                    return r["databaseId"]
        raise ReleaseError("the dispatched build never showed up in the workflow's runs")

    def apk_path(self):
        found = sorted((self.state / "apk").glob("frostwire-android-release-*-plus.apk"))
        if not found:
            raise ReleaseError("no APK in the state folder: run the build phase")
        return found[-1]

    def phase_verify(self):
        apk = self.apk_path()
        facts = apk_facts(apk, build_tools())
        problems = check_facts(facts, self.version, self.build)
        info = json.loads((self.state / "build.json").read_text())
        if info["source"] == "ci":
            if info["frostwire_ref"] != self.release_commit():
                problems.append(f"the CI APK was built from {info['frostwire_ref'][:9]}, the release commit is {self.release_commit()[:9]}")
        else:
            commit_time = int(run(["git", "log", "-1", "--format=%ct", self.release_commit()], cwd=ROOT).stdout.strip())
            if os.path.getmtime(apk) < commit_time:
                problems.append("the APK is older than the last commit: it is stale")
            newer = run(["find", "android/src", "common/src", "android/res", "android/AndroidManifest.xml", "-newer", str(apk), "-type", "f"], cwd=ROOT).stdout.split()
            if newer:
                problems.append(f"{len(newer)} source files are newer than the APK, for example {newer[0]}")
        if problems:
            raise ReleaseError("the APK must not ship:\n  - " + "\n  - ".join(problems))
        (self.state / "apk.json").write_text(json.dumps(facts, indent=2))
        self.log(f"APK verified: {apk.name} {facts['size'] // 1048576} MB sha256 {facts['sha256']}")

    def phase_tag(self):
        sha = self.release_commit()
        if run(["git", "merge-base", "--is-ancestor", sha, "HEAD"], cwd=ROOT, check=False).returncode != 0:
            raise ReleaseError(f"the release commit {sha[:9]} is not in this branch's history")
        self.wait_ci_green(sha)
        tag = self.tag()
        existing = run(["git", "rev-parse", "-q", "--verify", f"refs/tags/{tag}^{{commit}}"], cwd=ROOT, check=False).stdout.strip()
        if existing and existing != sha:
            raise ReleaseError(f"{tag} already exists at {existing[:9]}, HEAD is {sha[:9]}: tags are never moved by this tool")
        if not existing:
            run(["git", "tag", "-a", tag, sha, "-m", f"FrostWire for Android {self.version} build {self.build}"], cwd=ROOT)
        run(["git", "push", "origin", tag], cwd=ROOT)
        run(["git", "push", "gubatron", tag], cwd=ROOT)
        self.log(f"tagged {tag} at {sha[:9]}")

    def notes_path(self):
        return self.state / "release-notes.md"

    def phase_github(self):
        tag, apk = self.tag(), self.apk_path()
        facts = json.loads((self.state / "apk.json").read_text())
        body = release_body((ROOT / "android/release/post.md").read_text(), changelog_section((ROOT / "android/changelog.txt").read_text()), self.version, self.build)
        self.notes_path().write_text(body)
        exists = run(["gh", "release", "view", tag, "--repo", REPO], check=False).returncode == 0
        if not exists:
            run(["gh", "release", "create", tag, str(apk), "--repo", REPO, "--verify-tag", "--title", f"FrostWire for Android {self.version} build {self.build}", "--notes-file", str(self.notes_path()), "--latest"])
        info = json.loads(run(["gh", "release", "view", tag, "--repo", REPO, "--json", "url,assets,isDraft"]).stdout)
        assets = [a for a in info["assets"] if a["name"].endswith("-plus.apk")]
        if info["isDraft"] or len(assets) != 1:
            raise ReleaseError("the release is a draft or does not have exactly one APK")
        digest = assets[0].get("digest", "")
        if digest and digest != f"sha256:{facts['sha256']}":
            raise ReleaseError(f"the uploaded APK's digest {digest} differs from the verified {facts['sha256']}")
        if assets[0]["size"] != facts["size"]:
            raise ReleaseError("the uploaded APK's size differs from the verified file")
        self.log(f"GitHub release: {info['url']}")

    def deploy_cloud(self, message, files):
        run(["git", "pull", "-q", "--ff-only", "origin", "master"], cwd=CLOUD)
        # git refuses paths through a symlink (update.frostwire.com -> com/frostwire/update): use the real ones
        files = [(real_rel(rel), new) for rel, new in files]
        rels = [rel for rel, _ in files]
        for rel, new in files:
            (CLOUD / rel).write_text(new)
        try:
            for rel in rels:
                if rel.endswith(".php"):
                    run(["php", "-l", rel], cwd=CLOUD)
            if not run(["git", "status", "--porcelain", "--untracked-files=no"], cwd=CLOUD).stdout.strip():
                self.log("already deployed")
            else:
                run(["git", "add"] + rels, cwd=CLOUD)
                run(["git", "commit", "-q", "-m", message, "-m", "Done by frostwire/tools/release_android.py"], cwd=CLOUD)
        except ReleaseError:
            run(["git", "reset", "-q", "HEAD", "--"] + rels, cwd=CLOUD, check=False)
            run(["git", "checkout", "--"] + rels, cwd=CLOUD)  # leave the checkout as it was
            raise
        run(["git", "push", "-q", "origin", "master"], cwd=CLOUD)
        run(["ssh", "-o", "BatchMode=yes", SERVER, f"cd {SERVER_CHECKOUT} && git fetch -q origin && git merge --ff-only origin/master"])

    def phase_website(self):
        rel = "com/frostwire/www/includes/config.php"
        self.deploy_cloud(f"[www] android {self.version} build {self.build}", [(rel, edit_config_php((CLOUD / rel).read_text(), self.version, self.build))])
        shown = run(["ssh", "-o", "BatchMode=yes", SERVER, f"grep -n \"'apk' => '\\|ANDROID_BUILD = \" {SERVER_CHECKOUT}/{rel}"]).stdout
        if self.version not in shown or f"'{self.build}'" not in shown:
            raise ReleaseError(f"the server's config.php does not show {self.version} build {self.build}:\n{shown}")
        self.log("frostwire.com serves " + apk_url(self.version, self.build))

    def phase_ota(self):
        rel = "com/frostwire/update/android.php"  # update.frostwire.com is a symlink to com/frostwire/update
        ota = json.loads((ROOT / "android/release/ota.json").read_text())
        new = edit_ota_php((CLOUD / rel).read_text(), ota, date_label(self.today))
        self.deploy_cloud(f"[www] OTA: FrostWire {self.version} build {self.build} for Android", [(rel, new)])
        self.check_ota_answer(rel)

    def check_ota_answer(self, rel):
        """What android.php answers, run by PHP itself: valid JSON for this version."""
        out = run(["php", rel], cwd=CLOUD).stdout
        data = json.loads(out[out.index("{"):])
        if data["v"] != self.version or not data["vc"].endswith(self.build.zfill(4)):
            raise ReleaseError(f"android.php answers v={data['v']} vc={data['vc']}")
        if not all(data["updateMessages"].get(l) for l in ("en", "es", "pt", "fr")):
            raise ReleaseError("android.php lost an update message language")
        self.log(f"OTA answers {data['v']} ({data['vc']}) with {len(data['changelog'])} highlight lines")

    def phase_blog(self):
        self.state.mkdir(parents=True, exist_ok=True)
        post = (ROOT / "android/release/post.md").read_text()
        html = render_html(post)
        (self.state / "blog-post.html").write_text(html)
        if self.args.blog_url:
            (self.state / "blog-url.txt").write_text(self.args.blog_url + "\n")
            self.log(f"blog post recorded: {self.args.blog_url}")
            return
        if self.args.skip_blog:
            self.log(f"blog post NOT posted (--skip-blog): post {self.state / 'blog-post.html'} when you can")
            return
        if (self.state / "blog-url.txt").exists():
            return
        raise ReleaseError(
            f"HUMAN STEP: post {self.state / 'blog-post.html'} on blog.frostwire.com in the browser "
            f"(title: {post_title(post)!r}), "
            f"then run: tools/release_android.py --go --blog-url <the post's URL>"
        )

    def phase_final(self):
        tag = self.tag()
        facts = json.loads((self.state / "apk.json").read_text())
        code = run(["curl", "-sIL", "-o", "/dev/null", "-w", "%{http_code}", apk_url(self.version, self.build)]).stdout.strip()
        if code != "200":
            raise ReleaseError(f"the APK's download URL answers {code}")
        tagged = run(["git", "rev-parse", f"{tag}^{{commit}}"], cwd=ROOT).stdout.strip()
        if tagged != self.release_commit():
            raise ReleaseError(f"{tag} is at {tagged[:9]}, the release commit is {self.release_commit()[:9]}")
        for remote in ("origin/master", "gubatron/master"):
            if run(["git", "merge-base", "--is-ancestor", tagged, remote], cwd=ROOT, check=False).returncode != 0:
                raise ReleaseError(f"{tag} is not in the history of {remote}")
        for attempt in range(6):  # the server may take a moment to serve the new page
            page = run(["curl", "-s", f"https://update.frostwire.com/android.php?t={int(time.time())}"]).stdout
            data = json.loads(page[page.index("{"):])
            if data["v"] == self.version:
                break
            if attempt < 5:
                time.sleep(10)
        else:
            raise ReleaseError(f"update.frostwire.com answers {data['v']}")
        self.log(f"released {self.version} build {self.build}: APK sha256 {facts['sha256']} {apk_url(self.version, self.build)}")

    # -- driver -----------------------------------------------------------------------------
    def status(self):
        done = self.done()
        print(f"FrostWire for Android {self.version} build {self.build} (state in {self.state})")
        for p in PHASES:
            print(f"  {p:<10} {'done' if p in done else 'todo'}")

    def run(self):
        args = self.args
        if args.only:
            phases = [args.only]
        else:
            if args.from_phase:
                self.reset_from(args.from_phase)
            done = self.done()
            phases = [p for p in PHASES if p not in done]
        if not self.go:
            self.status()
            print("\nDry run. Phases that would run:", ", ".join(phases) or "none")
            return 0
        for phase in phases:
            self.log(f"=== {phase}")
            getattr(self, f"phase_{phase}")()
            if phase != "preflight":
                self.mark(phase)
        return 0


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("command", nargs="?", choices=["status"], help="status: the state of every phase")
    ap.add_argument("--go", action="store_true", help="do it (without it: a dry run)")
    ap.add_argument("--from", dest="from_phase", choices=PHASES, help="restart from this phase")
    ap.add_argument("--only", choices=PHASES, help="run only this phase")
    ap.add_argument("--apk", help="an APK built by hand, instead of the CI build")
    ap.add_argument("--blog-url", help="the published blog post, to record it")
    ap.add_argument("--skip-blog", action="store_true", help="do not stop for the blog post (an unattended run): the HTML is written, post it later")
    args = ap.parse_args(argv)
    release = Release(args)
    try:
        if args.command == "status":
            release.status()
            return 0
        return release.run()
    except ReleaseError as e:
        print(f"release-android: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
