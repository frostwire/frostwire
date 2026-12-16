# FrostWire CLI binary releases

A release has one version, one tag (`fw-vX.Y.Z`) and five single-file downloads. The
`cli release` workflow builds on native runners. It has read-only permissions. Signing,
publication and deployment run on the maintainer's Mac. Keep the Windows token, Apple
credentials, WordPress token and server access off GitHub runners.

| Download | Build |
|---|---|
| fw.exe | Windows x86_64, MSVC with static CRT and OpenSSL |
| fw_macos.arm64 | Apple Silicon with static OpenSSL |
| fw_macos.x86_64 | Intel Mac with static OpenSSL |
| fw_linux.arm64 | Linux arm64, static musl |
| fw_linux.x86_64 | Linux x86_64, static musl |

The builds check runtime dependencies, version, help and offline JSON status. On Unix,
rename the file to `fw`, run `chmod +x fw` and put it on PATH. Using I2P still requires a
router with SAM enabled. Some media formats may need external processing tools.

## Rehearse without publishing

Run `make release-test release-preview` from cli with Python 3.11 or newer. Review
`.release/fw-vX.Y.Z/release.md` and `blog.html`. For all five builds run
`gh workflow run cli-release.yml --ref master` and inspect the artifacts. Manual builds
cannot be promoted by the draft command.

## Release checklist

1. Follow [the release skill](../skills/release-pipeline.md) for gates and maintainer
   approval. Match Cargo.toml and Cargo.lock. Start changelog.txt with `X.Y.Z YYYY-MM-DD`.
   Write `releases/X.Y.Z.txt` with a title containing the version and plain-text paragraphs
   separated by blank lines. Run the preview. Commit and push to both remotes.
2. Verify green `cli` and `cli audit` runs on the release commit. If a path filter skipped
   one, dispatch that workflow on master. Only with explicit approval push the release tag
   to both remotes. Use the successful **tag push** run ID from frostwire/frostwire.
   The pipeline never creates tags. Run `make publish-dry-run` before tagging.
3. On the clean tagged checkout, use an authenticated `gh`, jq, the FrostWire Developer ID
   identity, the Apple notary keychain profile and the DigiCert token with jsign and SafeNet.
   The sibling frostwire-tools checkout supplies the same signing helpers used by Telluride.
   Override its location with `FROSTWIRE_TOOLS_DIR`. Run
   `make release-draft VERSION=X.Y.Z RUN=123456`. Review the GitHub draft. Keep the local
   `.release/fw-vX.Y.Z/SHA256SUMS.txt` until deployment is complete. If draft creation fails
   after signing, inspect GitHub for a partial draft before moving the local manifest aside.
4. For approved publication, use `SKIP_BLOG=1` to keep the blog draft local or supply `FW_WORDPRESS_TOKEN` from a secret store, with posting
   access to the official WordPress.com site (2359367). Have PHP, a clean sibling
   frostwire-cloud master (`FROSTWIRE_CLOUD_DIR`) and SSH access to `ubuntu@virginia1`
   (`WEBSITE_HOST`). Run `make release-publish VERSION=X.Y.Z`. This verifies the draft
   downloads against the signed manifest and refreshes the frostwire-cli project with the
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
