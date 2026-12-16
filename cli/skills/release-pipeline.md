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
4. Pick the version: 0.x minor for an incompatible CLI or JSON change, patch otherwise.

## Phase 1: gates (fresh output)

```sh
rustup update stable
make gates msrv coverage deny package-check fuzz-replay
```

CI for the release commit must be green on every job (`gh run list --commit <sha>`).

## Phase 2: version and changelog

- Bump `version` in Cargo.toml; `cargo update -p frostwire --offline` refreshes Cargo.lock.
- Replace `UNRELEASED` with the version and today's date.
- `make publish-dry-run` must pass. Commit `[cli] fw <version>`; push to both remotes.

## Phase 3: publish (maintainer go-ahead only)

```sh
cargo publish --locked          # from cli/, on the pushed commit
git tag fw-v<version> && git push origin fw-v<version> && git push gubatron fw-v<version>
```

## Binary distribution

Follow [docs/RELEASE.md](../docs/RELEASE.md) for the CI matrix, signing, GitHub draft,
downloads catalog and WordPress post. Preview the versioned release article before tagging.
The binary pipeline is independent of crates.io. Every tag and public release still needs
explicit maintainer approval.

## Phase 4: verify

- `cargo install frostwire --locked` in a clean environment; `fw --version`, `fw --json status`.
- docs.rs build of the new version is green.
- Add a new `UNRELEASED` header to changelog.txt.
