---
name: fw-release-pipeline
description: Releasing fw (crate frostwire) - gates, changelog, version bump, packaging check, the maintainer's go-ahead, crates.io publish, tag, and post-release verification. Nothing is published or tagged without the maintainer.
triggers:
  - release fw
  - publish frostwire crate
  - ship the cli
---

# fw release pipeline

Releases follow the FrostWire release checklist (skill `frostwire-release-pipeline`). **Never
publish to crates.io, create a tag or a GitHub release without the maintainer's explicit
go-ahead for that release.**

## Phase 0: scope

1. `git pull --rebase --autostash`; `git status` clean for `cli/`.
2. Check what is on crates.io (generic user agent):
   `curl -s -A "fw-release" https://crates.io/api/v1/crates/frostwire`.
3. Compare `git log -- cli/` since the last fw tag with changelog.txt (UNRELEASED); every
   user-visible change has a line, sorted: security, fixes, features, performance, tests, docs.
4. Use `MAJOR.MINOR.BUILD`. Increment BUILD by one for each fw release, even when MAJOR or
   MINOR changes. After 0.1.5 the next version could be 0.1.6, 0.2.6 or 1.0.6. Keep the same
   version on retries. An incompatible CLI or JSON change during 0.x also bumps MINOR.

## Phase 1: gates (fresh output)

```sh
rustup update stable
make gates msrv coverage deny package-check fuzz-replay
```

CI for the release commit must be green on every job (`gh run list --commit <sha>`).

## Phase 2: version and changelog

- Bump `version` in Cargo.toml; `cargo update -p frostwire --offline` refreshes Cargo.lock, and with
  `--manifest-path fuzz/Cargo.toml` also fuzz/Cargo.lock. `make fuzz-lock` checks the second one.
- Replace `UNRELEASED` with the version and today's date.
- `make publish-dry-run` must pass. Commit `[cli] fw <version>`; push to both remotes.

## Phase 3: publish (maintainer go-ahead only)

```sh
make release VERSION=X.Y.Z SKIP_BLOG=1
```

Prepare the versioned story and PNG before tagging. Omit SKIP_BLOG only with approval
for the post. Follow [docs/RELEASE.md](../docs/RELEASE.md) for prerequisites, tag and
draft review, signing, publication and recovery. Verify all destinations on a sync.

## Phase 4: verify

- `cargo install frostwire --locked` in a clean environment; `fw --version`, `fw --json status`.
- docs.rs build of the new version is green.
- Add a new `UNRELEASED` header to changelog.txt.
