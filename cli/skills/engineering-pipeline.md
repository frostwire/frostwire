---
name: fw-engineering-pipeline
description: The quality gates for fw (cli/, crate frostwire), in the order to run them for any change - format, clippy pedantic with -D warnings, tests including the two-engine e2e, schema snapshots, rustdoc, coverage floor, fuzz replay, deny, independent review, granular commits, CI watch.
triggers:
  - fw change
  - cli gates
  - frostwire cli pipeline
---

# fw engineering pipeline

The FrostWire bar (skill `frostwire-engineering-pipeline`) applied to `cli/`. Evidence comes from
fresh command output, never memory.

## For every change

1. `git pull --rebase --autostash` in the monorepo; work on master unless told otherwise.
2. Write the test first when fixing a bug (tests/; through the public API or the `fw` binary).
   Prove it: revert the fix, see the test fail for the right reason, restore.
3. `make fmt` then `make clippy` (must be clean), `make test`, `make doc`.
4. JSON output changed? `make schemas`, review the diff in `schemas/`, update docs/JSON.md;
   incompatible changes bump `SCHEMA_VERSION` and get a changelog line.
5. New parser of untrusted bytes? Add a fuzz target and seed corpus in `fuzz/`
   (`make fuzz TARGET=x FUZZ_SECONDS=60`, then `make fuzz-cmin TARGET=x`).
6. `make coverage`; if coverage rose, raise `COVERAGE_MIN_*` in the Makefile and the table in
   docs/ENGINEERING.md in the same commit. Never lower a floor.
7. New dependency: `make deny`, say why in the commit, note the size cost.
8. Independent review: a fresh reviewer agent (skill `frostwire-code-reviewer`) reads
   `git diff <base>..HEAD -- cli/` without your conclusions; fix what it finds, re-review.
9. changelog.txt line under UNRELEASED (feature:/fix:/tests:/docs:), sorted by importance.
10. Commit with prefix `[cli]`, explicit `git add cli/<paths>` (never a directory of the
    monorepo root, never `-A`), push to `origin` and `gubatron`.
11. Watch CI for that exact commit (`gh run list --commit <full sha>`): workflows `cli`,
    `cli audit`. Red is never "pre-existing": fix it.

## Local services for tests

`tests/common/mod.rs`: `TestHome` (private home, loopback-only engine settings, stops the
engine on drop), `HttpServer` (fixed pages, byte ranges), `fake_sam(reply)`, `free_port()`.
Search engines read `FW_SEARCH_APIBAY_URL` / `FW_SEARCH_TORRENTSCSV_URL`, so tests point
them at the local server.
