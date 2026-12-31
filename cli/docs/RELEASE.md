# FrostWire CLI binary releases

CLI versions use `MAJOR.MINOR.BUILD`. Each new release increments BUILD by one across
minor and major changes. For example, after 0.1.5 a minor bump gives 0.2.6, and a major
bump instead gives 1.0.6. A retry keeps its original version. The release tool checks
the build against the preceding release in `changelog.txt`.

A release has one version, one tag (`fw-vX.Y.Z`) and five platform builds. The
`cli release` workflow builds on native runners. It has read-only permissions. Signing,
publication and deployment run on the maintainer's Mac. Keep the Windows token, Apple
credentials, WordPress token and server access off GitHub runners.

| Download | Build |
|---|---|
| fw.exe | Windows x86_64, MSVC with static CRT and OpenSSL |
| fw_macos.arm64.zip | Apple Silicon with static OpenSSL |
| fw_macos.x86_64.zip | Intel Mac with static OpenSSL |
| fw_linux.arm64.zip | Linux arm64, static musl |
| fw_linux.x86_64.zip | Linux x86_64, static musl |

## Install a binary

Choose your platform on the [downloads page](https://www.frostwire.com/downloads#fw).
Windows users can run `fw.exe --help` from Command Prompt. On macOS and Linux,
extract the ZIP into a new folder. It contains one executable named `fw`.
Run `./fw --help` there. If your extractor discarded the execute bit, run
`chmod +x fw` first. To run it from any directory, put `fw` on your PATH.

## Packaging and verification

The licenses of the libraries inside fw ask for their text to come with every copy, so each
program carries it: `fw licenses`. `make notices` writes it to `THIRD_PARTY.txt` from the crates
that ship, plus `notices/native.txt`, which is kept by hand: update that one when a release starts
to contain other native code. The cli audit workflow fails when the file is out of date, so
a dependency update that brings a new crate or changes a license text needs `make notices`.

Each build checks runtime dependencies, version, help and offline JSON status.
After signing and notarization, the release script packages the four Unix binaries
with mode 0755. It checks that each ZIP contains only `fw` and that its bytes match
the corresponding platform build. The four raw Unix binaries keep their unique
names on GitHub for `fw update` and existing direct links. Windows uses the same
`fw.exe` for both paths.

Use `ZIP_SHA256SUMS.txt` to verify the ZIP files and `SHA256SUMS.txt` for the
five raw executables. For example, on Apple silicon, download the ZIP and its
manifest into the same directory and run the following before extraction.

```sh
grep '  fw_macos.arm64.zip$' ZIP_SHA256SUMS.txt | shasum -a 256 -c -
```

## One command on the signing Mac

Prepare and commit `releases/X.Y.Z.txt` and a matching `releases/X.Y.Z.png`. The image
is public in the repository. The tagged PNG appears in GitHub release notes and WordPress
imports it into the media library as the featured image. Keep it out of the crate and
the signed binary manifest. Run the engineering gates and review the local previews first.

After explicit approval for the version, from a clean CLI checkout on master, run

```sh
cd cli
make release VERSION=0.1.1
```

Include `SKIP_BLOG=1` unless publication of the article was approved too. Bare
`make release` still runs local development checks. Only a command-line VERSION
selects the publishing flow.

Set up the tools and access listed below. Store the WordPress.com OAuth token as a
generic password in macOS Keychain under the service `frostwire-cli-wordpress` or
supply `FW_WORDPRESS_TOKEN` via a secret manager. It needs media and publishing
access on the official blog. The Apple notary profile defaults to `frostwire-notary`.
Use `NOTARY_KEYCHAIN_PROFILE` to select another profile. Connect the DigiCert token
before starting. A credential presence check cannot prove signing or upload permission.

The command checks prerequisites, waits for CLI CI and audit on the exact commit,
dispatches missing checks, and rehearses packaging. Type the displayed tag to push it
to both repositories. Keep master and this checkout on that commit while Actions builds.
Review the signed draft and blog preview before typing the tag again to publish.
After publication it checks the registry archive and installs the exact version in a
temporary prefix for version and JSON status checks.

Rerun the same command on the same commit after an interruption. It reuses matching
tags, the tag push run, an existing draft or public release, and the saved WordPress
attachment ID. Keep `~/Downloads/FrostWire-CLI-Releases/fw-vX.Y.Z/`. A conflicting tag, missing checksum manifest
on a draft, or mismatched downloads requires manual inspection. If an upload stopped
before its ID was saved, check the WordPress media library before retrying.

### Verifying the original 0.1.1 release

The ZIPs were added after tagging 0.1.1. Its tagged verifier expects only the original
six assets. For this release only, verify the expanded asset set from the updated
`cli/` checkout with both local manifests present. This is a read-only check.

```sh
python3 -B -c 'from scripts import release as r; r.verify_files(r.release_dir("0.1.1"), "fw-v0.1.1", True)'
```

## Rehearse without publishing

Run `make release-test release-preview` from cli with Python 3.11 or newer. Review
`~/Downloads/FrostWire-CLI-Releases/fw-vX.Y.Z/release.md` and `blog.html` with its local cover image. All five
builds run on master every Wednesday and when the dependencies or the build change. Before
tagging, look for a green `cli release` run of the release commit, or start one with
`gh workflow run cli-release.yml --ref master`, and inspect the artifacts. The draft command
only accepts a run for the tag.

## Individual steps and recovery

1. Follow [the release skill](../skills/release-pipeline.md) for gates and maintainer
   approval. Match Cargo.toml and Cargo.lock. Start changelog.txt with `X.Y.Z YYYY-MM-DD`.
   Write `releases/X.Y.Z.txt` with a title containing the version and paragraphs separated by blank lines.
   The story supports `##` headings, `- ` lists, inline code in backticks and fenced shell examples
   starting with three backticks followed by `sh`. Separate each block with a blank line. Run the preview. Commit and push to both remotes.
2. Verify green `cli` and `cli audit` runs on the release commit. If a path filter skipped
   one, dispatch that workflow on master. Only with explicit approval push the release tag
   to both remotes. Use the successful **tag push** run ID from frostwire/frostwire.
   The pipeline never creates tags. Run `make publish-dry-run` before tagging.
3. On the clean tagged checkout, use an authenticated `gh`, jq, the FrostWire Developer ID
   identity, the Apple notary keychain profile and the DigiCert token with jsign and SafeNet.
   The sibling frostwire-tools checkout supplies the Windows signing helper.
   Override its location with `FROSTWIRE_TOOLS_DIR`. Run
   `make release-draft VERSION=X.Y.Z RUN=123456`. Review the GitHub draft. Keep both local checksum manifests
   in `~/Downloads/FrostWire-CLI-Releases/fw-vX.Y.Z/` until deployment is complete. If draft creation fails
   after signing, inspect GitHub for a partial draft before moving the local manifests aside.
4. For approved publication, use `SKIP_BLOG=1` to keep the blog draft local or supply `FW_WORDPRESS_TOKEN` from a secret store, with posting
   access to the official WordPress.com site (2359367). Have PHP, a clean sibling
   frostwire-cloud master (`FROSTWIRE_CLOUD_DIR`) and SSH access to `ubuntu@virginia1`
   (`WEBSITE_HOST`). Run `make release-publish VERSION=X.Y.Z`. This verifies the draft
   downloads against both local manifests and refreshes the frostwire-cli project with the
   frostwire-cloud docs workflow if needed. Keep master at the release commit during the build.
   Both the versioned and latest API pages must be live with a passing gate. Publication leaves
   the monorepo Latest badge alone. After verifying public files, the pipeline publishes the
   crate with Cargo on the Mac by default. For GitHub Actions instead, configure the repository
   secret `CARGO_REGISTRY_TOKEN` for the frostwire crate and pass `FW_CRATES_CI=1`. The workflow
   checks the public release and builds the tagged package before uploading. Both paths verify
   the registry checksum and crate Git revision before enabling the website. A sync skips an
   already published crate and verifies it again. The pipeline updates config.php, runs website
   tests, pushes and fast-forwards the server checkout. It checks the catalog before posting
   on blog.frostwire.com. The CLI section stays hidden until the first version is set.
5. For an already public release, retry `make release-sync VERSION=X.Y.Z` from the same
   checkout. If the website push failed, inspect the local cloud commit and push it first.
   The version updater rejects downgrades. A matching published WordPress slug is reused.
   Check all five links and the blog post. Start the next changelog section after release.

If a release must be withdrawn, restore the previous site version (empty for no downloads)
in a reviewed cloud commit, deploy it, and correct the blog post. Do not move tags.
