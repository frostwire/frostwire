# AGENTS.md: working on fw (cli/, crate frostwire)

Read this before changing anything under `cli/`. CLAUDE.md-aware tools: this file is the
project guide.

## What this is

`fw` is FrostWire for the command line and for AI agents: a standalone Cargo workspace in
the FrostWire monorepo (not part of Gradle). It is built on frostwire-rlibtorrent (libtorrent),
telluride-rs and icebridge-rs. Architecture: docs/ARCHITECTURE.md. JSON contract: docs/JSON.md.
Gates: docs/ENGINEERING.md. Roadmap: docs/ROADMAP.md.

## Rules

- **Front door is the Makefile.** `make clippy` must be clean before every commit;
  `make gates` is what CI runs. `make help` lists everything.
- **Zero warnings.** clippy pedantic with `-D warnings`; `missing_docs = "deny"`;
  `unsafe_code = "forbid"`. Exceptions are `#[expect(lint, reason = "...")]`, never a bare allow.
- **Tests live in `tests/`**, never `#[cfg(test)]` in `src/`. Go through the public API or the
  real `fw` binary (`tests/common` has private homes, a local HTTP server and a fake SAM bridge).
  No test touches the internet.
- **Every bug fix ships a test that fails without the fix** (prove it by reverting the fix).
- **The JSON interface is a contract.** A change to any `--json` output changes
  `schemas/*.json` (`make schemas`) and shows in review; removing or renaming a field or
  changing its meaning bumps `SCHEMA_VERSION` (src/output.rs) and is in changelog.txt.
- **Every public item has rustdoc, with an example where it makes sense** (doc tests run).
- **Every parser of untrusted bytes has a fuzz target** in `fuzz/`; a crash becomes a test.
- **Coverage floors only go up** (Makefile `COVERAGE_MIN_*`).
- **New dependency = a reason in the commit message**, and `make deny` stays green.
- Human output: colors only on a terminal, `NO_COLOR` respected, `--help` with examples on
  every command. In `--json` mode: one document on stdout, nothing on stderr.
- File headers: `Created by Angel Leon (@gubatron)`, FrostWire copyright, SPDX
  MIT. Name only Angel Leon.
- fw is MIT, the Java apps are GPL: never port code or data they inherited from LimeWire
  (`com.limegroup`, `org.limewire`).
- Commits: prefix `[cli]`, granular, explicit `git add` paths (the monorepo has untracked user
  files), pushed to `origin` and `gubatron`. Never force-push, never tag, **never
  `cargo publish`** unless the maintainer says so.
- One target dir, no git worktrees (Rust targets are huge); `make clean` when done.

## Skills

`skills/README.md` lists the engineering, fuzzing, benchmarking, performance and release
skills for this crate.
