#!/usr/bin/env python3
# Created by Angel Leon (@gubatron)
# Copyright FrostWire, LLC. SPDX-License-Identifier: MIT
"""Prepare, sign and publish a tagged fw release from the maintainer's Mac."""
import argparse
import datetime
import hashlib
import html
import io
import json
import os
from pathlib import Path
import re
import shutil
import ssl
import subprocess
import tarfile
import tempfile
import time
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
REPO = "frostwire/frostwire"
ASSETS = ("fw.exe", "fw_macos.arm64", "fw_macos.x86_64", "fw_linux.arm64", "fw_linux.x86_64")
CHECKSUMS = "SHA256SUMS.txt"
ARCHIVES = tuple(name + ".zip" for name in ASSETS if name != "fw.exe")
ZIP_CHECKSUMS = "ZIP_SHA256SUMS.txt"
RELEASE_FILES = (*ASSETS, CHECKSUMS, *ARCHIVES, ZIP_CHECKSUMS)
DOWNLOADS = "https://www.frostwire.com/downloads"
SITE = "https://public-api.wordpress.com/rest/v1.1/sites/2359367/"
POSTS = SITE + "posts/"
CONFIG = "com/frostwire/www/includes/config.php"


def release_dir(version):
    return Path.home() / "Downloads" / "FrostWire-CLI-Releases" / ("fw-v" + version)


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def run(*args, cwd=ROOT):
    env = os.environ.copy()
    env.pop("FW_WORDPRESS_TOKEN", None)
    return subprocess.check_output(args, cwd=cwd, text=True, env=env).strip()


def gh(*args):
    return run("gh", "release", *args, "--repo", REPO)


def api(path):
    return json.loads(run("gh", "api", f"repos/{REPO}/{path}"))


def cover(version):
    return f"https://raw.githubusercontent.com/{REPO}/fw-v{version}/cli/releases/{version}.png"


def blog_block(block):
    """Render the small Markdown subset used in release stories, escaping all author text."""
    if block.startswith("```sh\n") and block.endswith("\n```"):
        return f"<pre><code>{html.escape(block[6:-4])}</code></pre>"
    def inline(text):
        def render(match):
            code, label, url = match.groups()
            if code is not None:
                return f"<code>{code}</code>"
            return f'<a href="{url}">{label}</a>'
        return re.sub(r"`([^`\n]+)`|\[([^\]\n]+)\]\((https://[^\s()]+)\)", render, html.escape(text))
    lines = block.split("\n")
    if all(line.startswith("- ") for line in lines):
        return "<ul>" + "".join(f"<li>{inline(line[2:])}</li>" for line in lines) + "</ul>"
    tag = "h2" if block.startswith("## ") else "p"
    return f"<{tag}>{inline(block.removeprefix('## '))}</{tag}>"


def notes(version, changelog, article, preview=False):
    header, body = changelog.split("\n", 1)
    if not (preview and header == f"UNRELEASED {version}"):
        name, date = header.split()
        require(name == version and str(datetime.date.fromisoformat(date)) == date,
                "Expected VERSION YYYY-MM-DD at the top of changelog.txt")
    previous = re.search(r"(?m)^(\d+\.\d+\.\d+) ", body)
    if previous:
        last = tuple(map(int, previous[1].split(".")))
        current = tuple(map(int, version.split(".")))
        require(current[:2] >= last[:2] and current[2] == last[2] + 1,
                f"After {previous[1]}, use MAJOR.MINOR.{last[2] + 1} without lowering MAJOR.MINOR")
    section = body[:previous.start() if previous else None].rstrip()
    require(section.startswith(" - "), "Missing changelog entries")
    title, *paragraphs = article.strip().split("\n\n")
    require(version in title and paragraphs, "Write a version-specific title and release story")
    url = f"https://github.com/{REPO}/releases/tag/fw-v{version}"
    blog = "\n".join(blog_block(p) for p in paragraphs)
    guide = f"https://github.com/{REPO}/tree/fw-v{version}/cli"
    blog += (f'<p><a href="{DOWNLOADS}#fw">Download FrostWire CLI</a> · '
             f'<a href="{guide}">Source and CLI guide</a> · '
             f'<a href="{url}">Full changelog and checksums</a></p>')
    markdown = "\n\n".join(paragraphs) + f"\n\n[Downloads]({DOWNLOADS}#fw) · [CLI guide]({guide})\n\n## Changelog\n\n" + section + "\n"
    markdown = f"![FrostWire CLI {version}]({cover(version)})\n\n" + markdown
    return title, markdown, blog


def checksums(folder, names=ASSETS):
    lines = []
    for name in names:
        path = folder / name
        require(path.is_file() and not path.is_symlink() and path.stat().st_size > 0, f"Missing {name}")
        with path.open("rb") as stream:
            lines.append(f"{hashlib.file_digest(stream, 'sha256').hexdigest()}  {name}\n")
    return "".join(lines)


def package_unix(folder):
    """Wrap signed binaries without changing the bytes used by fw update."""
    for name in ARCHIVES:
        info = zipfile.ZipInfo("fw")
        info.create_system = 3
        info.external_attr = 0o100755 << 16
        info.compress_type = zipfile.ZIP_DEFLATED
        with zipfile.ZipFile(folder / name, "x") as archive:
            archive.writestr(info, (folder / name.removesuffix(".zip")).read_bytes())
    verify_unix(folder)
    (folder / ZIP_CHECKSUMS).write_text(checksums(folder, ARCHIVES))


def verify_unix(folder):
    for name in ARCHIVES:
        binary = folder / name.removesuffix(".zip")
        with zipfile.ZipFile(folder / name) as archive:
            require(archive.namelist() == ["fw"], f"Unexpected contents of {name}")
            info = archive.getinfo("fw")
            require(info.create_system == 3 and info.external_attr >> 16 == 0o100755,
                    f"Invalid fw executable permissions in {name}")
            require(info.file_size == binary.stat().st_size and archive.read(info) == binary.read_bytes(),
                    f"Wrong executable in {name}")


def verify_run(data, tag, sha):
    require(data["path"] == ".github/workflows/cli-release.yml" and data["event"] == "push"
            and data["head_sha"] == sha and data["head_branch"] == tag
            and data["conclusion"] == "success", "Expected the successful release run for this tag and HEAD")


def draft(work, tag, title, run_id, sha):
    require(not (work / CHECKSUMS).exists(), "A signed manifest exists. Inspect the draft before retrying.")
    verify_run(api(f"actions/runs/{int(run_id)}"), tag, sha)
    with tempfile.TemporaryDirectory(dir=work) as temp:
        dist = Path(temp) / "dist"
        dist.mkdir()
        run("gh", "run", "download", run_id, "--repo", REPO, "--dir", temp)
        for asset in ASSETS:
            src = Path(temp) / asset / asset
            require(src.is_file() and not src.is_symlink(), f"Missing CI artifact {asset}")
            shutil.copyfile(src, dist / asset)
            (dist / asset).chmod(0o755)
        print(run("bash", "scripts/sign-release.sh", dist))
        (dist / CHECKSUMS).write_text(checksums(dist))
        package_unix(dist)
        for manifest in (CHECKSUMS, ZIP_CHECKSUMS):
            shutil.copyfile(dist / manifest, work / manifest)
        print(gh("create", tag, "--draft", "--verify-tag", "--latest=false", "--title", title,
                 "--notes-file", work / "release.md", *(dist / name for name in RELEASE_FILES)))


def verify_files(work, tag, public):
    details = json.loads(gh("view", tag, "--json", "isDraft,isPrerelease,assets"))
    require(details["isDraft"] != public and not details["isPrerelease"], "Unexpected publication state")
    require(sorted(a["name"] for a in details["assets"]) == sorted(RELEASE_FILES),
            "Unexpected release files")
    with tempfile.TemporaryDirectory(dir=work) as temp:
        gh("download", tag, "--dir", temp)
        files = Path(temp)
        require(checksums(files) == (files / CHECKSUMS).read_text() == (work / CHECKSUMS).read_text(),
                "Downloads differ from signed files")
        require(checksums(files, ARCHIVES) == (files / ZIP_CHECKSUMS).read_text() == (work / ZIP_CHECKSUMS).read_text(),
                "ZIP downloads differ from local archives")
        verify_unix(files)


def update_config(source, version):
    pattern = r"(?m)^\$FW_CLI_VERSION = '([^']*)';$"
    found = re.findall(pattern, source)
    require(len(found) == 1, "Expected one CLI version in website config")
    if found[0]:
        require(tuple(map(int, found[0].split("."))) <= tuple(map(int, version.split("."))),
                "Refusing to downgrade the website")
    return re.sub(pattern, f"$FW_CLI_VERSION = '{version}';", source)


def dispatch(repository, workflow, field):
    result = run("gh", "workflow", "run", workflow, "--repo", repository, "--ref", "master", "-f", field)
    match = re.search(r"/actions/runs/(\d+)", result)
    require(match, f"Check the {workflow} dispatch before retrying: {result}")
    print(result, flush=True)
    run("gh", "run", "watch", match[1], "--repo", repository, "--interval", "30", "--exit-status")


def registry_checksum(version):
    request = urllib.request.Request("https://index.crates.io/fr/os/frostwire",
                                     headers={"User-Agent": "frostwire-cli-release"})
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            for line in response:
                record = json.loads(line)
                if record["vers"] == version:
                    require(not record["yanked"], "The crate version was yanked")
                    return record["cksum"]
    except urllib.error.HTTPError as error:
        if error.code != 404:
            raise
    return None


def publish_crate(version, sha):
    checksum = registry_checksum(version)
    if not checksum:
        if os.getenv("FW_CRATES_CI") == "1":
            dispatch(REPO, "cli-publish.yml", "version=" + version)
        else:
            run("cargo", "publish", "--locked")
            run("cargo", "clean", "-p", "frostwire")  # see package-check in the Makefile
        for _ in range(24):
            checksum = registry_checksum(version)
            if checksum:
                break
            time.sleep(5)
    require(checksum, "Wait for the crates.io index, then retry sync")
    package = f"frostwire-{version}"
    with urllib.request.urlopen(f"https://static.crates.io/crates/frostwire/{package}.crate", timeout=60) as response:
        data = response.read()
    require(hashlib.sha256(data).hexdigest() == checksum, "Published crate checksum mismatch")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        info = json.load(archive.extractfile(package + "/.cargo_vcs_info.json"))
    require(info["git"]["sha1"] == sha and info["path_in_vcs"] == "cli" and not info["git"].get("dirty"),
            "Published crate does not match the clean release commit")


def publish_docs(version, sha):
    site = "https://docs.frostwire.com"
    def current():
        state = json.loads(run("curl", "-fsSL", site + "/state.json")).get("frostwire-cli", {})
        return (state.get("version"), state.get("commit"), state.get("gate")) == (version, sha, "ok")
    if not current():
        require(api("commits/master")["sha"] == sha, "Docs build follows master. Check the release commit.")
        dispatch("frostwire/frostwire-cloud", "docs.yml", "project=frostwire-cli")
        require(current(), "Check CLI documentation version, commit and gate before retrying")
    for path in (version, "latest"):
        run("curl", "-fsSL", "-o", os.devnull, f"{site}/frostwire-cli/{path}/frostwire/index.html")


def website(version):
    cloud = Path(os.getenv("FROSTWIRE_CLOUD_DIR", ROOT.parents[1] / "frostwire-cloud"))
    def git(*args):
        return run("git", *args, cwd=cloud)
    require(git("branch", "--show-current") == "master" and not git("status", "--porcelain"),
            "Use a clean frostwire-cloud master")
    git("fetch", "origin")
    git("merge", "--ff-only", "origin/master")
    require(git("rev-parse", "HEAD") == git("rev-parse", "origin/master"), "Unpushed cloud commits")
    config = cloud / CONFIG
    old = config.read_text()
    new = update_config(old, version)
    if old != new:
        config.write_text(new)
        try:
            run("php", "-l", CONFIG, cwd=cloud)
            run("bash", "tests/www/run_tests.sh", "unit", cwd=cloud)
        except subprocess.CalledProcessError as error:
            config.write_text(old)
            raise SystemExit(error.output) from error
        git("commit", "-m", f"[www] Offer FrostWire CLI {version}", "--", CONFIG)
        git("push", "origin", "master")
    run("ssh", os.getenv("WEBSITE_HOST", "ubuntu@virginia1"),
        "cd /mnt/ebs/frostwire-files/frostwire-cloud && git fetch origin && git merge --ff-only origin/master")
    page = run("curl", "-fsSL", DOWNLOADS)
    require(f"/releases/tag/fw-v{version}\"" in page and page.count("/download/?tool=fw-") == 5,
            "Check the deployed downloads page, then retry sync")


def wp_token():
    token = os.getenv("FW_WORDPRESS_TOKEN")
    if not token:
        try:
            token = run("security", "find-generic-password", "-s", "frostwire-cli-wordpress", "-w")
        except (FileNotFoundError, subprocess.CalledProcessError):
            raise SystemExit("Set FW_WORDPRESS_TOKEN or add frostwire-cli-wordpress in Keychain") from None
    require(token, "Empty WordPress token")
    return token


def wp(path, fields=None):
    data = urllib.parse.urlencode(fields).encode() if fields else None
    req = urllib.request.Request(SITE + path, data, {"Authorization": "Bearer " + wp_token()})
    with urllib.request.urlopen(req, timeout=60) as response:
        return json.load(response)


def featured_media(version, slug):
    # Persist the attachment ID across retries after an interrupted post request.
    work = release_dir(version)
    marker = work / "wordpress-media"
    if marker.exists():
        media = wp("media/" + str(int(marker.read_text())))
    else:
        result = wp("media/new", {"media_urls[0]": cover(version), "attrs[0][title]": slug,
                                  "attrs[0][alt]": f"FrostWire CLI {version}"})
        require(not result.get("media_errors") and len(result["media"]) == 1, "Check WordPress media upload")
        media = result["media"][0]
        marker.write_text(str(int(media["ID"])))
    require(media["title"] == slug and media["mime_type"] == "image/png", "Check release artwork in WordPress")
    return int(media["ID"])


def tools_dir():
    """The frostwire-tools checkout (Windows signing helper, blog-x-share)."""
    return Path(os.getenv("FROSTWIRE_TOOLS_DIR", Path.home() / "workspace/frostwire-tools"))


def wordpress(version, title, blog):
    slug = "frostwire-cli-" + version.replace(".", "-")
    try:
        post = wp("posts/slug:" + slug)
    except urllib.error.HTTPError as error:
        with error:
            if error.code != 404 or json.load(error).get("error") != "unknown_post":
                raise
        attachment = featured_media(version, slug)
        post = wp("posts/new", dict(title=title, content=blog, slug=slug, status="publish",
                                    featured_image=attachment, publicize="false"))
        require((post.get("post_thumbnail") or {}).get("ID") == attachment,
                "Check the new WordPress featured image")
    require(post["status"] == "publish" and post["slug"] == slug and post["title"] == title
            and post.get("featured_image"), "Check the WordPress post manually before retrying")
    require(post["featured_image"].startswith("https://"), "Invalid featured image URL")
    # The API gives this site's addresses as http, though the site serves https.
    url = re.sub(r"^http://", "https://", post["URL"])
    require(url.startswith("https://blog.frostwire.com/"), "Unexpected WordPress site")
    run("curl", "-fsSL", "-o", os.devnull, url)
    run("curl", "-fsSL", "-o", os.devnull, post["featured_image"])
    # Every blog.frostwire.com post carries frostclick's "Post to X" buttons; reruns replace them.
    run(str(tools_dir() / "bin/blog-x-share"), "post", str(int(post["ID"])), "--apply")
    print(url)
    return url


def link_blog(tag, url):
    """Link the release notes to the blog post, once."""
    body = json.loads(gh("view", tag, "--json", "body"))["body"]
    if url in body:
        return
    downloads = f"[Downloads]({DOWNLOADS}#fw)"
    require(body.count(downloads) == 1, "Link the blog post from the release notes by hand")
    with tempfile.TemporaryDirectory() as temp:
        file = Path(temp) / "release.md"
        file.write_text(body.replace(downloads, f"[Blog post]({url}) · {downloads}"))
        gh("edit", tag, "--notes-file", file)


def checkout(sha):
    require(run("git", "rev-parse", "HEAD") == sha and
            not run("git", "status", "--porcelain", "--", ".", "../.github/workflows/cli-*.yml"),
            "Release checkout changed. Resume on the clean release commit.")


def wait_for_run(workflow, sha, branch, tag_build=False):
    endpoint = f"actions/workflows/{workflow}/runs?head_sha={sha}&branch={branch}"
    for attempt in range(30):
        runs = api(endpoint)["workflow_runs"]
        matches = [r for r in runs if r["head_sha"] == sha and r["head_branch"] == branch
                   and r["event"] in (("push",) if tag_build else ("push", "workflow_dispatch", "schedule"))]
        if matches:
            job = matches[0]
            number = str(job["id"])
            print(f"https://github.com/{REPO}/actions/runs/{number}", flush=True)
            if job["status"] != "completed":
                run("gh", "run", "watch", number, "--repo", REPO, "--interval", "30", "--exit-status")
                job = api("actions/runs/" + number)
            require(job["conclusion"] == "success", f"Resolve {workflow} run {number} before retrying")
            if tag_build:
                verify_run(job, branch, sha)
            return number
        if not attempt and not tag_build:
            require(api("commits/master")["sha"] == sha, "Cannot dispatch checks on a different master")
            run("gh", "workflow", "run", workflow, "--repo", REPO, "--ref", "master")
        time.sleep(5)
    raise SystemExit(f"Missing {workflow} for {branch}. Check GitHub Actions and retry.")


def preflight(skip_blog):
    if not skip_blog:
        require(wp("")["ID"] == 2359367, "Check WordPress site access")
        wp("media/?number=1&fields=ID")
    tools = tools_dir()
    require((tools / "installer_builders/windows/clean-installer-jdk/release.py").is_file(),
            "Missing Windows signing helper in frostwire-tools")
    require(skip_blog or (tools / "bin/blog-x-share").is_file(), "Missing bin/blog-x-share in frostwire-tools")
    for tool in ("php", "jq", "jsign", "cargo", "gh", "ssh", "codesign"):
        require(shutil.which(tool), f"Missing {tool}")
    run("xcrun", "notarytool", "history", "--keychain-profile",
        os.getenv("NOTARY_KEYCHAIN_PROFILE") or "frostwire-notary")
    signer = os.getenv("APP_SIGN_IDENTITY") or "Developer ID Application: FrostWire, LLC (KET68JTS3L)"
    require(signer in run("security", "find-identity", "-v", "-p", "codesigning"), "Missing Developer ID")
    if os.getenv("FW_CRATES_CI") == "1":
        require("CARGO_REGISTRY_TOKEN" in run("gh", "secret", "list", "--repo", REPO, "--json", "name"),
                "Set CARGO_REGISTRY_TOKEN for GitHub Actions")
    else:
        home = Path(os.getenv("CARGO_HOME", Path.home() / ".cargo"))
        require(os.getenv("CARGO_REGISTRY_TOKEN") or any((home / f).exists() for f in ("credentials.toml", "credentials")),
                "Configure Cargo registry credentials")
    cloud = Path(os.getenv("FROSTWIRE_CLOUD_DIR", ROOT.parents[1] / "frostwire-cloud"))
    require(run("git", "branch", "--show-current", cwd=cloud) == "master" and
            not run("git", "status", "--porcelain", cwd=cloud), "Check frostwire-cloud master")
    run("ssh", "-o", "BatchMode=yes", os.getenv("WEBSITE_HOST", "ubuntu@virginia1"),
        "test -d /mnt/ebs/frostwire-files/frostwire-cloud/.git")


def confirm(tag, action):
    require(input(f"{action}. Type {tag} to confirm: ").strip() == tag, "Stopped by maintainer")


def ensure_tags(tag, sha):
    ref = "refs/tags/" + tag
    local = run("git", "tag", "--list", tag)
    require(not local or run("git", "rev-parse", ref) == sha, "Conflicting local tag")
    missing = []
    for remote, repo in (("origin", REPO), ("gubatron", "gubatron/frostwire")):
        url = run("git", "remote", "get-url", "--push", remote).removesuffix(".git")
        require(url in ("git@github.com:" + repo, "https://github.com/" + repo), "Check release remote " + remote)
        existing = run("git", "ls-remote", "--refs", remote, ref)
        require(not existing or existing == sha + "\t" + ref, "Conflicting tag on " + remote)
        if not existing:
            missing.append(remote)
    if missing:
        require(api("commits/master")["sha"] == sha, "Release commit must match master")
        confirm(tag, f"Create and push {tag} at {sha}")
        checkout(sha)
        if not local:
            run("git", "tag", tag, sha)
        for remote in missing:
            run("git", "push", remote, ref + ":" + ref)


def prepare(work, version, tag, title, sha, skip_blog):
    checkout(sha)
    # Include drafts. An API failure must never be interpreted as permission to create one.
    releases = json.loads(gh("list", "--limit", "100", "--json", "tagName,isDraft"))
    existing = next((r for r in releases if r["tagName"] == tag), None)
    if existing:
        require(api("commits/" + tag)["sha"] == sha, "Check out the release tag to resume")
        if not existing["isDraft"]:
            confirm(tag, "Resume crate, docs and website publication" + ("" if skip_blog else " and WordPress post"))
            return "sync"
    else:
        preflight(skip_blog)
        require(not (work / CHECKSUMS).exists(), "Inspect previous signed manifest before retrying")
        require(not registry_checksum(version), "Crate version already exists")
        require(api("commits/master")["sha"] == sha, "Start on the current master commit")
        for workflow in ("cli-ci.yml", "cli-audit.yml"):
            wait_for_run(workflow, sha, "master")
        run("make", "release-test", "publish-dry-run")
        checkout(sha)
        ensure_tags(tag, sha)
        number = wait_for_run("cli-release.yml", sha, tag, tag_build=True)
        checkout(sha)
        require(api("commits/" + tag)["sha"] == sha, "Remote tag changed")
        draft(work, tag, title, number, sha)
    verify_files(work, tag, False)
    print(gh("view", tag, "--json", "url", "--jq", ".url"))
    print(f"Review the signed draft and {work / 'blog.html'}", flush=True)
    confirm(tag, "Publish GitHub release, crate, docs and downloads" + ("" if skip_blog else " and WordPress post"))
    checkout(sha)
    return "publish"


def verify_install(version):
    with tempfile.TemporaryDirectory() as dest:
        run("cargo", "install", "frostwire", "--locked", "--version", "=" + version, "--root", dest,
            "--target-dir", str(ROOT / "target"))
        binary = Path(dest) / "bin/fw"
        require(run(binary, "--version") == "fw " + version, "Incorrect installed fw version")
        status = json.loads(run(binary, "--home", Path(dest) / "home", "--json", "status"))
        require(status["ok"], "Installed CLI status failed")
        build = json.loads(run(binary, "--json", "version"))["data"]
        require(build["release_build"], "The installed crate would not report its crashes")


def trust_system_certificates():
    """A python.org Python has no certificate authorities of its own: give it those of macOS."""
    system = Path("/etc/ssl/cert.pem")
    if system.exists() and not ssl.create_default_context().get_ca_certs():
        os.environ.setdefault("SSL_CERT_FILE", str(system))


def main():
    trust_system_certificates()
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("phase", choices=["release", "preview", "draft", "publish", "sync"])
    parser.add_argument("--version")
    parser.add_argument("--run")
    parser.add_argument("--skip-blog", action="store_true", help="Keep the generated article as a local draft")
    args = parser.parse_args()
    version = tomllib.loads((ROOT / "Cargo.toml").read_text())["package"]["version"]
    require(re.fullmatch(r"\d+\.\d+\.\d+", version), "Expected a stable version")
    tag = "fw-v" + version
    work = release_dir(version)
    work.mkdir(parents=True, exist_ok=True)
    title, markdown, blog = notes(version, (ROOT / "changelog.txt").read_text(),
                                  (ROOT / "releases" / f"{version}.txt").read_text(), args.phase == "preview")
    image = ROOT / "releases" / f"{version}.png"
    require(image.read_bytes().startswith(b"\x89PNG\r\n\x1a\n"), "Expected PNG release artwork")
    shutil.copyfile(image, work / image.name)
    (work / "release.md").write_text(markdown)
    (work / "blog.html").write_text(
        '<!doctype html><html lang="en"><meta charset="utf-8">'
        '<meta name="viewport" content="width=device-width,initial-scale=1">'
        f'<title>{html.escape(title)}</title>'
        '<style>body{max-width:44rem;margin:2rem auto;padding:0 5%;font:19px/1.6 Georgia;color:#172532}'
        'h1,h2{font-family:system-ui;line-height:1.2}h2{margin-top:1.6em}img{width:100%}'
        'pre{background:#0e202b;color:#91ffc7;padding:1em;overflow:auto}code{font-size:.86em}'
        'a{color:#006a93}</style>'
        f'<img src="{image.name}" alt="FrostWire CLI {version}"><h1>{html.escape(title)}</h1>'
        + blog + '</html>')
    print(title, work)
    if args.phase == "preview":
        return
    require(args.version == version, f"Confirm with --version {version}")
    sha = run("git", "rev-parse", "HEAD")
    if args.phase == "release":
        args.phase = prepare(work, version, tag, title, sha, args.skip_blog)
    checkout(sha)
    require(api(f"commits/{tag}")["sha"] == sha, "Use the clean, tagged release checkout")
    if args.phase == "draft":
        require(args.run and args.run.isdigit(), "Provide --run ID for the tag build")
        for workflow in ("cli-ci.yml", "cli-audit.yml"):
            runs = api(f"actions/workflows/{workflow}/runs?head_sha={sha}&branch=master")["workflow_runs"]
            require(runs and runs[0]["conclusion"] == "success", f"Run {workflow} successfully on {sha}")
        draft(work, tag, title, args.run, sha)
        return
    if not args.skip_blog:
        wp_token()
    if args.phase == "publish":
        verify_files(work, tag, False)
        publish_docs(version, sha)
        checkout(sha)
        print(gh("edit", tag, "--draft=false", "--latest=false"))
    verify_files(work, tag, True)
    checkout(sha)
    publish_crate(version, sha)
    verify_install(version)
    if args.phase == "sync":
        publish_docs(version, sha)
    website(version)
    if not args.skip_blog:
        link_blog(tag, wordpress(version, title, blog))
    print(f"Verified FrostWire CLI {version} release")


if __name__ == "__main__":
    main()
