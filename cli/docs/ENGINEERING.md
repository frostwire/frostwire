# Engineering: gates, thresholds and how to change them

fw follows the FrostWire engineering bar (skill `frostwire-engineering-pipeline`): zero
warnings, tests on the platforms we ship, an independent review, coverage floors that only go up,
100% public rustdoc, fuzzing of every untrusted parser, and dependency audits. Every gate is a
`make` target, and CI (`.github/workflows/cli-*.yml` in the monorepo) runs the same targets, so
`cd cli && make <target>` reproduces any red job.

| Gate | Target | CI job |
|---|---|---|
| Format | `make fmt-check` | cli / verify |
| Compile, all targets | `make check` | cli / verify |
| Lint (clippy pedantic, `-D warnings`) | `make clippy` | cli / verify, windows |
| Security lints (unwrap, todo, dbg, mem_forget gate; panics/indexing/arithmetic reported) | `make clippy-security` | cli / verify |
| Tests | `make test` | cli / verify (Linux, macOS), windows |
| Rustdoc (`-D warnings`, `missing_docs = deny`, doc tests) | `make doc` (+ doc tests in `make test`) | cli / verify |
| MSRV 1.88 | `make msrv` | cli / msrv |
| Coverage floor | `make coverage` | cli / coverage |
| Packaging | `make package-check` | cli / package |
| Fuzz corpus replay | `make fuzz-replay` | cli / fuzz-replay |
| Time-boxed fuzzing (300 s per target) | `make fuzz TARGET=...` | cli fuzz (weekly) |
| Dependency policy | `make deny` | cli audit (push + daily) |
| Dependency freshness | Dependabot (`/cli`, `/cli/fuzz`, weekly) | |

`make gates` runs fmt-check, check, clippy, test and doc. Nothing is committed unless
`make clippy` is clean.

## Lints

`Cargo.toml` sets `[lints.rust] missing_docs = "deny"`, `unsafe_code = "forbid"`, rustdoc
`broken_intra_doc_links = "deny"`, and clippy `pedantic` (with `module_name_repetitions`
allowed). An exception is written as `#[expect(lint, reason = "...")]`, never as a bare
`#[allow]`, so it fails once it is no longer needed. `clippy.toml` lists the proper nouns that
`doc_markdown` would otherwise flag, because clap turns doc comments into `--help` text and
backticks would show there.

## Tests

All tests live in `tests/` (house rule: no `#[cfg(test)]` in `src/`):

| Kind | Files |
|---|---|
| Module tests through the public API | units, magnet, input, vpn (every case of desktop's `DesktopVPNMonitorWindowsTest`), transfer, settings, envelopes |
| Property tests (proptest) | properties.rs: magnet and percent-coding round trips, size parsing, id resolution, and "never panics" over every text parser |
| Command line (assert_cmd) | cli.rs: help with examples on every command, usage errors as JSON with exit 2, colors, `fw schema`, engine-required commands with exit 3 |
| JSON schema snapshots | schemas.rs: `schemas/*.json` must equal the generated schemas (`make schemas` after an intended change) |
| Local services | search.rs (both engines against a local HTTP mirror), i2p.rs (fake SAM bridges), video.rs (Telluride's generic extractor against a local server) |
| End to end | engine_e2e.rs: two real engines on loopback. One creates and seeds a torrent and the other downloads it from the .torrent, from a magnet (metadata exchange) and from a URL, with the bytes compared. Also pause, restart with the paused state kept, resume, remove with files, ambiguous ids, live settings, VPN-Drop, I2P, a wrong token, a stale `daemon.json`, `--foreground` |
| Doc tests | the examples in every module's rustdoc |

Tests never touch the internet. The engine tests turn off DHT, LSD, UPnP and NAT-PMP, and listen
on 127.0.0.1 only.

## Coverage

`make coverage` runs `cargo llvm-cov` (including the engine processes that the tests spawn) and
fails under the floors in the Makefile. Floors only go up: when coverage rises, raise them in the
same commit, and never lower one to land a change.

| Metric | Floor | Measured (2026-12-13, macOS arm64) |
|---|---:|---:|
| Lines | 91 | 91.8 |
| Functions | 86 | 87.8 |
| Regions | 86 | 87.6 |

The floors sit a little under the macOS numbers because the coverage job runs on Linux, where
`vpn::detect` takes other branches; they go up once CI's numbers are known.

What is not covered is mostly error paths that need a broken system to reach (no randomness, an
unwritable home) and the Windows half of `vpn::detect`, which runs only on Windows. The pure
Windows logic is covered by the ported tests.

## Fuzzing

`fuzz/` is a cargo-fuzz crate in its own workspace, with these targets: `magnet`, `input`
(download sources, peers, sizes), `search_json` (both engines), `cli_args` (the whole clap
parser), `vpn_routes`, `i2p_reply`, `protocol` (the engine's JSON lines), and `settings`.
Each one has a minimized corpus committed under `fuzz/corpus/<target>`. CI replays the corpora on
every push, and cli-fuzz.yml fuzzes each target for 300 s every week.

- A crash becomes a deterministic regression test in `tests/`, committed with the fix.
- A grown corpus (an artifact of the weekly run) is minimized with `make fuzz-cmin TARGET=...`
  before it is committed.
- libtorrent's own bencode and .torrent parsing is fuzzed upstream in frostwire-rlibtorrent.

## Benchmarks

`make bench` runs `benches/parsers.rs` (Criterion): magnet parsing, source classification,
parsing an ApiBay reply of 100 results, and the Windows route-table checks over 200 routes. These
are the operations that run per search result or per VPN check. They are not gated: the numbers
are for comparing before and after a change to a hot path.

## Dependencies

`deny.toml` fails on advisories, yanked crates, unmaintained crates, licenses outside the list,
and unknown sources. The license list is exactly what the dependency tree uses today.
GPL-3.0-or-later is fw's own license. MPL-2.0 (option-ext, through dirs) and
CDLA-Permissive-2.0 (webpki-roots) are the two that are less common. Adding a license is a human
decision. Each new dependency is justified in its commit message.

## Windows

The `windows` job builds frostwire-rlibtorrent with vcpkg's Boost and OpenSSL. This is the first
attempt to build that crate on Windows, and its status is reported in the session that added it.
If it fails because of the upstream crate's build script, the fix belongs in
frostwire-rlibtorrent, not in a weakened gate here.

## Release

See [skills/release-pipeline.md](../skills/release-pipeline.md). fw is never published to
crates.io without the maintainer's go-ahead.
