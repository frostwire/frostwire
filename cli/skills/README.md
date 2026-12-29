# fw engineering skills

Skills for agents and contributors working on `cli/` (crate `frostwire`, binary `fw`). Read
the relevant ones before editing code or shipping changes.

| Skill | When to load |
|---|---|
| [engineering-pipeline.md](engineering-pipeline.md) | Every change: the gates, in order, as they apply to fw |
| [rust-engineer.md](rust-engineer.md) | Every code, test, API or changelog change (no `unsafe`, 100% rustdoc, tests in `tests/`, granular commits) |
| [rust-concurrency-patterns.md](rust-concurrency-patterns.md) | Shared state, locks, tasks and waiting |
| [rust-fuzzing.md](rust-fuzzing.md) | Adding or updating `fuzz/fuzz_targets/`, minimizing corpora (`make fuzz-cmin`), triaging crashes |
| [rust-criterion-benchmarking.md](rust-criterion-benchmarking.md) | Writing or comparing Criterion benchmarks in `benches/` (`make bench`) |
| [rust-performance-reviewer.md](rust-performance-reviewer.md) | Auditing hot paths (search parsing, transfer listing, VPN checks) |
| [release-pipeline.md](release-pipeline.md) | Cutting a release of fw |

The `rust-*` skills are the same file in all our Rust projects. What is special to fw is in
engineering-pipeline.md and docs/ENGINEERING.md, so change those and not the shared copies.
See also [docs/ENGINEERING.md](../docs/ENGINEERING.md) and [AGENTS.md](../AGENTS.md).
