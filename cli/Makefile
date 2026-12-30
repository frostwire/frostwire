# Makefile for fw (crate frostwire). One target per CI step: `make <target>` reproduces any red
# job locally. docs/ENGINEERING.md explains every gate and threshold.
.PHONY: build release clean fmt fmt-check check test doc help tasks clippy clippy-security gates ci msrv deny audit coverage coverage-branch coverage-open schemas bench fuzz-lock fuzz-build fuzz-targets fuzz-replay fuzz fuzz-cmin package-check publish-dry-run install

default: help
CARGO_CMD=/usr/bin/env cargo
MSRV?=1.100
FUZZ_SECONDS?=60
# The crate forbids `unsafe`, so AddressSanitizer would only slow the fuzzers down; skip it.
FUZZ_FLAGS=-s none
# Coverage floors (percent). They only go up: raise them when coverage rises, never lower one to
# land a change. docs/ENGINEERING.md has the measured numbers.
COVERAGE_MIN_LINES?=92
COVERAGE_MIN_FUNCTIONS?=89
COVERAGE_MIN_REGIONS?=87.5
# Files the gate leaves out: none.
COVERAGE_IGNORE=^$$
COVERAGE_DIR=target/coverage
# Security-relevant clippy lints on shipped code (lib and bin, not tests). SECURITY_DENY gates;
# SECURITY_REPORT is only reported.
SECURITY_DENY=-D clippy::unwrap_used -D clippy::todo -D clippy::unimplemented -D clippy::dbg_macro -D clippy::mem_forget
SECURITY_REPORT=-W clippy::expect_used -W clippy::panic -W clippy::indexing_slicing -W clippy::arithmetic_side_effects
BENCH_ARGS?=

# ----------------------------------------------------------------------------------------------------------------------
# Build and verify
# ----------------------------------------------------------------------------------------------------------------------

build: ## Build fw in release mode (target/release/fw)
	${CARGO_CMD} build --release --locked

install: ## Install fw into ~/.cargo/bin from this checkout
	${CARGO_CMD} install --path . --locked

ifneq ($(origin VERSION),command line)
release: fmt check clippy build test doc ## fmt, check, clippy, build, test, doc
else
release: ## Prepare and publish an approved CLI release on the signing Mac
	python3 scripts/release.py release --version "$$VERSION" $(if $(filter 1,$(SKIP_BLOG)),--skip-blog)
endif

gates ci: fmt-check check clippy test doc ## Exactly what CI's verify job runs (no source rewrites)

fmt: ## Format the code
	${CARGO_CMD} fmt

fmt-check: ## Fail if anything is unformatted
	${CARGO_CMD} fmt --check

check: ## cargo check of every target (lib, bin, tests, benches)
	${CARGO_CMD} check --release --all-targets --all-features --locked

clippy: ## Clippy (pedantic, from Cargo.toml) on every target; a warning fails
	${CARGO_CMD} clippy --release --all-targets --all-features --locked -- -D warnings

# RUSTFLAGS is cleared so CI's `-D warnings` does not turn the report lints into errors.
clippy-security: ## Gate on unwrap/todo/dbg lints in shipped code; report panics, indexing, arithmetic
	RUSTFLAGS= ${CARGO_CMD} clippy --release --lib --bins --all-features --locked -- $(SECURITY_DENY)
	mkdir -p target
	RUSTFLAGS= ${CARGO_CMD} clippy --release --lib --bins --all-features --locked --message-format=json -- $(SECURITY_REPORT) > target/clippy-report.json
	python3 scripts/clippy_report.py target/clippy-report.json --markdown target/clippy-report.md

test: ## All tests: integration (assert_cmd), property, schema snapshot, e2e, doc tests
	${CARGO_CMD} test --release --all-features --locked

.PHONY: icebridge-interop
icebridge-interop: build ## Exchange signed search results with the production Java classes on loopback
	python3 tests/icebridge_interop.py

doc: ## Rustdoc; warnings and broken intra-doc links fail
	RUSTDOCFLAGS="-D warnings" ${CARGO_CMD} doc --release --all-features --no-deps --locked

msrv: ## Type-check on the minimum supported Rust version (rust-version in Cargo.toml)
	${CARGO_CMD} +$(MSRV) check --release --all-targets --all-features --locked

schemas: ## Rewrite schemas/*.json from the types after an intended change to the JSON interface
	FW_UPDATE_SCHEMAS=1 ${CARGO_CMD} test --release --locked --test schemas

# ----------------------------------------------------------------------------------------------------------------------
# Dependencies, packaging and coverage
# ----------------------------------------------------------------------------------------------------------------------

deny: ## Check dependencies against deny.toml (advisories, licenses, bans, sources)
	cargo deny --locked check

.PHONY: notices notices-check
notices: ## Rewrite THIRD_PARTY.txt (fw licenses) after a dependency change
	python3 scripts/notices.py

notices-check: ## Fail when THIRD_PARTY.txt does not match the libraries inside fw
	python3 scripts/notices.py --check

audit: ## RustSec advisories over the whole lockfile (cargo install cargo-audit)
	cargo audit

# Cargo mixes up the crate and its packaged copy in the build cache, both ways: without the cleaning
# a later source build would count as a published one, which reports crashes (build.rs).
package-check: ## Build the crate from its packaged tarball (never publishes)
	${CARGO_CMD} clean -p frostwire
	${CARGO_CMD} package --locked --allow-dirty
	${CARGO_CMD} clean -p frostwire

publish-dry-run: ## Dry-run publish to crates.io (publishing itself is the maintainer's call)
	${CARGO_CMD} clean -p frostwire
	${CARGO_CMD} publish --dry-run --locked --allow-dirty
	${CARGO_CMD} clean -p frostwire

coverage: ## Coverage (HTML + lcov + summary), failing under the floors above
	mkdir -p $(COVERAGE_DIR)
	cargo llvm-cov clean --workspace
	cargo llvm-cov --no-report --all-features --locked
	cargo llvm-cov report --ignore-filename-regex '$(COVERAGE_IGNORE)' --html --output-dir $(COVERAGE_DIR)
	cargo llvm-cov report --ignore-filename-regex '$(COVERAGE_IGNORE)' --lcov --output-path $(COVERAGE_DIR)/lcov.info
	cargo llvm-cov report --ignore-filename-regex '$(COVERAGE_IGNORE)' --json --summary-only --output-path $(COVERAGE_DIR)/summary.json
	python3 scripts/coverage_gate.py $(COVERAGE_DIR)/summary.json --min regions=$(COVERAGE_MIN_REGIONS) --min functions=$(COVERAGE_MIN_FUNCTIONS) --min lines=$(COVERAGE_MIN_LINES) --markdown $(COVERAGE_DIR)/summary.md

coverage-branch: ## Branch coverage summary on nightly (not gated)
	CARGO_TARGET_DIR=target/branch ${CARGO_CMD} +nightly llvm-cov --branch --all-features --locked --ignore-filename-regex '$(COVERAGE_IGNORE)' --summary-only

coverage-open: coverage ## Open the HTML coverage report (macOS)
	open $(COVERAGE_DIR)/html/index.html

# ----------------------------------------------------------------------------------------------------------------------
# Benchmarks and fuzzing
# ----------------------------------------------------------------------------------------------------------------------

bench: ## Criterion benches of the parsers (BENCH_ARGS=--quick for a fast pass)
	${CARGO_CMD} bench --benches --all-features --locked -- $(BENCH_ARGS)

# Fuzzing needs nightly and cargo-fuzz 0.13.2 (cargo install cargo-fuzz); not part of `make ci`.
fuzz-lock: ## Check that the fuzz crate's lock file has the versions fw needs (builds nothing)
	@${CARGO_CMD} metadata --locked --format-version 1 --manifest-path fuzz/Cargo.toml > /dev/null || \
	  { echo "If cargo says that it cannot update the lock file, fuzz/Cargo.lock is behind fw: in fuzz/, run cargo update -p <crate> --precise <version in ../Cargo.lock> for each FrostWire crate"; exit 1; }

fuzz-build: fuzz-lock ## Build every fuzz target
	cd fuzz && ${CARGO_CMD} +nightly fuzz build $(FUZZ_FLAGS)

fuzz-targets: ## List the fuzz targets as a JSON array (the CI matrix reads this)
	@cd fuzz && ${CARGO_CMD} +nightly fuzz list | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read().split()))'

fuzz-replay: fuzz-lock ## Replay each committed fuzz corpus once (fast regression pass)
	cd fuzz && for t in $$(${CARGO_CMD} +nightly fuzz list); do ${CARGO_CMD} +nightly fuzz run $(FUZZ_FLAGS) $$t corpus/$$t -- -runs=0 || exit 1; done

fuzz-cmin: fuzz-lock ## Minimize one target's corpus before committing it: make fuzz-cmin TARGET=magnet
	@test -n "$(TARGET)" || { echo "usage: make fuzz-cmin TARGET=<name>"; exit 1; }
	cd fuzz && ${CARGO_CMD} +nightly fuzz cmin $(FUZZ_FLAGS) $(TARGET) corpus/$(TARGET)

fuzz: fuzz-lock ## Fuzz one target: make fuzz TARGET=magnet FUZZ_SECONDS=60
	@test -n "$(TARGET)" || { echo "usage: make fuzz TARGET=<name> [FUZZ_SECONDS=60]"; exit 1; }
	cd fuzz && ${CARGO_CMD} +nightly fuzz run $(FUZZ_FLAGS) $(TARGET) corpus/$(TARGET) -- -max_total_time=$(FUZZ_SECONDS)

clean: ## Remove build artifacts (the crate's and the fuzz crate's)
	${CARGO_CMD} clean
	cd fuzz && ${CARGO_CMD} clean

help tasks: ## Show this help message
	@echo "Available commands:"
	@grep -E '^[a-zA-Z_ -]+:.*##' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "}; {printf "\033[36m%-16s\033[0m %s\n", $$1, $$2}'

.PHONY: portable-macos
portable-macos: ## Build fw without Homebrew runtime dependencies
	mkdir -p target/static
	prefix="$${OPENSSL_ROOT_DIR:-$$(brew --prefix openssl@3)}" && \
	    cp -f "$$prefix/lib/libssl.a" "$$prefix/lib/libcrypto.a" target/static/
	${CARGO_CMD} rustc --release --locked --bin fw -- -L native=$(CURDIR)/target/static
	codesign --force -s - target/release/fw
	otool -L target/release/fw > target/fw-libraries.txt
	@if tail -n +2 target/fw-libraries.txt | grep -Ev '^[[:space:]]+(/usr/lib/|/System/Library/)'; then exit 1; fi

.PHONY: release-test release-preview release-draft release-publish release-sync
release-test: ## Test release tooling offline
	python3 -B -m unittest discover -s tests -p 'test_*.py'
release-preview: ## Preview the blog and GitHub notes without publishing
	python3 scripts/release.py preview
release-draft: ## Sign the tagged CI artifacts and draft a release (VERSION=... RUN=...)
	python3 scripts/release.py draft --version "$(VERSION)" --run "$(RUN)"
release-publish: ## Verify and publish the draft, update downloads and blog (VERSION=...)
	python3 scripts/release.py publish --version "$(VERSION)" $(if $(filter 1,$(SKIP_BLOG)),--skip-blog)
release-sync: ## Retry the website and blog for a public release (VERSION=...)
	python3 scripts/release.py sync --version "$(VERSION)" $(if $(filter 1,$(SKIP_BLOG)),--skip-blog)

.PHONY: skill
skill: ## Refresh the CLI agent skill from clap, then review the examples
	FW_UPDATE_CLI_SKILL=1 ${CARGO_CMD} test --release --locked --test skill
