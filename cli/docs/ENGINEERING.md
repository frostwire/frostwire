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
| MSRV 1.100 (latest stable; raised with each stable until the first release) | `make msrv` | cli / msrv |
| Coverage floor | `make coverage` | cli / coverage |
| [Release tooling](RELEASE.md) | `make release-test` | cli / verify (Linux) |
| Packaging | `make package-check` | cli / package |
| The five programs that people download build and start | only in CI: `gh workflow run cli-release.yml` | cli release (weekly, on dependency or build changes, and for the release tag) |
| Search results accepted by Java, and Java's by fw | `make icebridge-interop` | cli interop (also runs for Java changes) |
| Fuzzing uses the versions fw needs | `make fuzz-lock` | cli / fuzz-replay |
| Fuzz corpus replay | `make fuzz-replay` | cli / fuzz-replay |
| Time-boxed fuzzing (300 s per target) | `make fuzz TARGET=...` | cli fuzz (weekly) |
| Dependency policy | `make deny` | cli audit (push + daily) |
| License texts inside fw up to date | `make notices-check` (`make notices` rewrites them) | cli audit (push + daily) |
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
| Module tests through the public API | units, magnet, input, vpn (every case of desktop's `DesktopVPNMonitorWindowsTest`), transfer, settings, envelopes, files (globs, `--only`, `fw priority` targets) |
| Property tests (proptest) | properties.rs: magnet and percent-coding round trips, size parsing, id resolution, and "never panics" over every text parser |
| Command line (assert_cmd) | cli.rs: help with examples on every command, usage errors as JSON with exit 2, colors, `fw schema`, engine-required commands with exit 3 |
| JSON schema snapshots | schemas.rs: `schemas/*.json` must equal the generated schemas (`make schemas` after an intended change) |
| Local services | search.rs (all the web engines against a local HTTP mirror, Knaben's POST body checked), i2p.rs (fake SAM bridges), video.rs (Telluride's generic extractor against a local server) |
| End to end | engine_e2e.rs: two real engines on loopback (details below) |
| Doc tests | the examples in every module's rustdoc |

The engine tests compare bytes downloaded from a `.torrent`, magnet and URL. They cover
pause, offline restart, resume, removal, ambiguous IDs, live settings, VPN-Drop, I2P, wrong
tokens, stale `daemon.json` and foreground operation. Fast-resume tests inspect the piece map,
exercise missing metadata, corrupt, oversized and mismatched snapshots and write failures,
and check that `download --wait` receives the flush before the 15-second timeout. They also
kill a resumed engine and recover later pieces, remove and re-add just-finished torrents,
and change a payload byte offline to prove a valid snapshot bypasses full hashing.
File-selection tests download only the chosen file of a .torrent (and of a magnet, once its
metadata arrives), change priorities and sequential mode, restart the engine to check that
they are kept, then want the skipped file again and compare every byte.

Tests never touch the internet. The engine tests turn off DHT, LSD, UPnP and NAT-PMP, and listen
on 127.0.0.1 only.

## Coverage

`make coverage` runs `cargo llvm-cov` (including the engine processes that the tests spawn) and
fails under the floors in the Makefile. Floors only go up: when coverage rises, raise them in the
same commit, and never lower one to land a change.

| Metric | Floor | Measured (2026-12-14, macOS) |
|---|---:|---:|
| Lines | 92 | 92.77 |
| Functions | 89 | 90.69 |
| Regions | 87.5 | 88.25 |

What is not covered is mostly error paths that need a broken system to reach (no randomness, an
unwritable home) and the Windows half of `vpn::detect`, which runs only on Windows. The pure
Windows logic is covered by the ported tests.

## Fuzzing

`fuzz/` is a cargo-fuzz crate in its own workspace, with these targets: `magnet`, `input`
(download sources, peers, sizes), `search_json` (every engine's parser, JSON and Nyaa's RSS), `cli_args` (the whole clap
parser), `vpn_routes`, `i2p_reply`, `protocol` (the engine's JSON lines), `settings`,
`resume_data` (libtorrent snapshot reader), and `files` (the glob matcher and `fw priority`
targets over arbitrary paths).
The resume target uses the same `frostwire-rlibtorrent` version as the CLI to exercise
snapshot parsing and metadata access directly. Its corpus includes a real, path-redacted
snapshot. The native library built by `rlibtorrent-sys` has no sanitizer or coverage
instrumentation here. Fuzzing sees Rust-side branches, not native parser coverage; a clean
run does not establish native memory safety.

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
fw itself is MIT, so nothing under the GPL may be added, and no code or data that FrostWire's
Java apps inherited from LimeWire may be ported. MPL-2.0 (option-ext, through dirs) and
CDLA-Permissive-2.0 (webpki-roots) are the two that are less common. Adding a license is a human
decision. Each new dependency is justified in its commit message.

## Windows

The `windows` job builds frostwire-rlibtorrent with vcpkg's Boost and OpenSSL (triplet
`x64-windows-static-md`), then runs clippy and the tests in release mode. frostwire-rlibtorrent 0.2.1
fixed the Windows build (it used to hand MSBuild a verbatim `\\?\` path, error C1083) and tests
Windows in its own CI. A red `windows` job is a real failure: fix it, never weaken the job.

## Release

See [skills/release-pipeline.md](../skills/release-pipeline.md). fw is never published to
crates.io without the maintainer's go-ahead.


## IceBridge compatibility

The standard Rust integration tests start real CLI daemons in temporary homes. They cover
loopback DHT discovery, a three-node forwarding chain, withdrawing listings, invalid identities,
private torrents, independent web search failures, and a byte comparison after downloading
the returned magnet. A supplied BitTorrent loopback seed keeps the payload test offline.

Run `make icebridge-interop` in the monorepo to check both directions against FrostWire's
Java transport and search implementation. This separate check needs Python 3, JDK 27, and the
sibling `icebridge-rs` checkout or `ICEBRIDGE_RS_DIR` pointing to it. The harness uses a temporary home and the Java fixture
under `tools/interop`. Both peers listen on loopback. Java checks the signed CLI response,
then the CLI must accept Java's result and produce the exact expected magnet.
