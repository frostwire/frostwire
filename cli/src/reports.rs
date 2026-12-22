// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Anonymous crash and freeze reports to Icebase, FrostWire's own report server, so that bugs
//! people meet get fixed. On by default; `fw settings set reports off` (or `DO_NOT_TRACK=1`)
//! turns them off and deletes the ones not sent yet.
//!
//! * A **crash** is a panic: its kind from a fixed list, the line of source code, and the names
//!   of the functions that led there. Never its message, which can hold a file name or a search.
//! * A **stall** is engine work that is stuck: which work and for how long.
//! * A **heartbeat**, once a minute while the engine runs, says which version runs and how many
//!   crashes and stalls it had. Its id is random, made anew by every engine and never stored.
//!
//! Reports wait in `reports/` in the home. Nothing leaves the computer before the person was
//! told ([`NOTICE`]), nor while VPN-Drop protection waits for a VPN. Builds from a source
//! checkout send nothing.
//!
//! ```
//! use frostwire::reports::{build_number, panic_kind, source_file};
//! assert_eq!(build_number("0.1.3"), 1003);
//! assert_eq!(panic_kind("called `Option::unwrap()` on a `None` value"), "unwrap_none");
//! assert_eq!(source_file("/home/ana/.cargo/registry/src/index-1/ureq-3.0.0/src/lib.rs"), "ureq-3.0.0/src/lib.rs");
//! ```

use crate::paths::{Home, write_atomic};
use crate::settings::Settings;
use serde_json::{Value, json};
use std::collections::BTreeMap;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU32, AtomicU64, Ordering};
use std::sync::{Mutex, MutexGuard, OnceLock, PoisonError};
use std::time::{Duration, Instant};

/// What people are told before anything is sent.
pub const NOTICE: &str = "fw sends anonymous crash and freeze reports to FrostWire's developers, and counts running engines. They never hold file names, searches, downloads or your IP address. To turn this off: fw settings set reports off";

/// Another address for the reports (tests, a server of your own).
pub const URL_ENV: &str = "FW_ICEBASE_URL";

/// Reports kept on disk; older ones are dropped.
pub const MAX_WAITING: usize = 5;

/// Reports of one crash or stall sent in an hour.
pub const MAX_PER_HOUR: usize = 5;

/// How long engine work may take before it counts as stuck.
pub const STALL_AFTER: Duration = Duration::from_secs(30);

const SERVER: &str = "https://icebase.frostwire.com";
const HEARTBEAT: Duration = Duration::from_secs(60);
const MAX_COUNT: u32 = 1000;
const MAX_FRAMES: usize = 64;

static REPORTER: OnceLock<Reporter> = OnceLock::new();
static BUSY: Mutex<BTreeMap<u64, Work>> = Mutex::new(BTreeMap::new());

struct Reporter {
    home: Home,
    process: &'static str,
    server: String,
    started: Instant,
    crashes: AtomicU32,
    stalls: AtomicU32,
    waiting: AtomicBool,
}

struct Work {
    name: String,
    limit: Duration,
    waited: Duration,
    reported: bool,
}

/// Whether this is a published build. Others (a source checkout, CI) report nothing.
#[must_use]
pub fn is_release_build() -> bool {
    env!("FW_PUBLISHED_BUILD") == "1"
}

/// A version as one number that grows with it, which is how Icebase tells a newer build:
/// 0.1.3 is 1003, 1.0.0 is 1000000. 0 when it is not a version.
///
/// ```
/// use frostwire::reports::build_number;
/// assert!(build_number("0.2.0") > build_number("0.1.99"));
/// assert_eq!(build_number("12.3.4"), 12_003_004);
/// assert_eq!(build_number("x"), 0);
/// ```
#[must_use]
pub fn build_number(version: &str) -> u64 {
    semver::Version::parse(version).map_or(0, |v| {
        v.major.min(999) * 1_000_000 + v.minor.min(999) * 1000 + v.patch.min(999)
    })
}

/// The kind of a panic from its message, one of a fixed list. The message itself is not
/// reported.
///
/// ```
/// use frostwire::reports::panic_kind;
/// assert_eq!(panic_kind("index out of bounds: the len is 1 but the index is 4"), "index_out_of_bounds");
/// assert_eq!(panic_kind("cannot open /home/ana/list.txt"), "other");
/// ```
#[must_use]
pub fn panic_kind(message: &str) -> &'static str {
    let has = |s: &str| message.contains(s);
    let starts = |s: &str| message.starts_with(s);
    if starts("called `Option::unwrap()` on a `None`") {
        "unwrap_none"
    } else if starts("called `Result::unwrap()` on an `Err`") {
        "unwrap_err"
    } else if starts("index out of bounds") {
        "index_out_of_bounds"
    } else if has("char boundary") {
        "char_boundary"
    } else if starts("range ") || starts("slice index") {
        "slice"
    } else if starts("attempt to") && has("overflow") {
        "overflow"
    } else if starts("attempt to") && has("zero") {
        "divide_by_zero"
    } else if starts("already") && has("borrowed") || starts("RefCell already") {
        "borrow"
    } else if starts("assertion") {
        "assertion"
    } else if starts("internal error: entered unreachable code") {
        "unreachable"
    } else if starts("failed to spawn thread") {
        "thread"
    } else {
        "other"
    }
}

/// The source file of a panic without where it lay on the computer that compiled it:
/// `src/engine.rs` for fw's own, `<crate>-<version>/src/...` for a crate's.
///
/// ```
/// use frostwire::reports::source_file;
/// assert_eq!(source_file("src\\engine.rs"), "src/engine.rs");
/// assert_eq!(source_file("/rustc/0a1b/library/core/src/option.rs"), "library/core/src/option.rs");
/// assert_eq!(source_file("/home/ana/work/src/x.rs"), "elsewhere.rs");
/// ```
#[must_use]
pub fn source_file(path: &str) -> String {
    let path = path.replace('\\', "/");
    let own = env!("CARGO_MANIFEST_DIR").replace('\\', "/");
    let path = path
        .strip_prefix(own.as_str())
        .map_or(path.as_str(), |rest| rest.trim_start_matches('/'));
    let after_index = |mark: &str| {
        path.split_once(mark)
            .and_then(|(_, rest)| rest.split_once('/'))
            .map(|(_, rest)| rest)
    };
    let found = if path.starts_with("src/") || path.starts_with("library/") {
        Some(path)
    } else {
        after_index("/registry/src/").or_else(|| after_index("/rustc/"))
    };
    found
        .filter(|f| {
            f.len() <= 160
                && f.matches('/').count() <= 12
                && !f.contains("..")
                && f.strip_suffix(".rs").is_some()
                && f.split('/').all(|part| {
                    part.starts_with(|c: char| c.is_ascii_alphanumeric() || c == '_')
                        && part
                            .chars()
                            .all(|c| c.is_ascii_alphanumeric() || "_.+-".contains(c))
                })
        })
        .unwrap_or("elsewhere.rs")
        .to_string()
}

/// The function names in a printed [`std::backtrace::Backtrace`], innermost first, from where
/// the panic was raised. Files and addresses are left out.
///
/// ```
/// let text = "   0: frostwire::reports::hook\n   1: __rustc::rust_begin_unwind\n   2: frostwire::daemon::serve::h0123456789abcdef\n             at /home/ana/x.rs:3:4\n";
/// assert_eq!(frostwire::reports::functions(text), vec!["frostwire::daemon::serve"]);
/// ```
#[must_use]
pub fn functions(backtrace: &str) -> Vec<String> {
    let names: Vec<&str> = backtrace
        .lines()
        .filter_map(|line| {
            let (number, name) = line.trim_start().split_once(": ")?;
            number.parse::<u32>().ok().map(|_| name.trim())
        })
        .filter(|name| *name != "<unknown>")
        .collect();
    let first = names
        .iter()
        .position(|n| n.contains("rust_begin_unwind"))
        .map_or(0, |i| i + 1);
    names
        .into_iter()
        .skip(first)
        .take(MAX_FRAMES)
        .map(|name| {
            let bare = match name.rsplit_once("::h") {
                Some((bare, hash))
                    if hash.len() == 16 && hash.bytes().all(|b| b.is_ascii_hexdigit()) =>
                {
                    bare
                }
                _ => name,
            };
            bare.chars()
                .take(300)
                .map(|c| {
                    if c.is_ascii_alphanumeric() || "_:<>{}#&*(),;=[]'$.+ -".contains(c) {
                        c
                    } else {
                        '_'
                    }
                })
                .collect()
        })
        .collect()
}

fn server() -> Option<String> {
    match std::env::var(URL_ENV) {
        Ok(url) if !url.trim().is_empty() => {
            let url = url.trim().trim_end_matches('/').to_string();
            (url.starts_with("https://") || url.starts_with("http://")).then_some(url)
        }
        _ => is_release_build().then(|| SERVER.to_string()),
    }
}

fn dir(home: &Home) -> PathBuf {
    home.root().join("reports")
}

fn told_file(home: &Home) -> PathBuf {
    dir(home).join("told")
}

/// Whether the person lets fw report. Settings that cannot be read count as no.
#[must_use]
pub fn allowed(home: &Home) -> bool {
    let asked_not_to =
        std::env::var("DO_NOT_TRACK").is_ok_and(|v| !matches!(v.trim(), "" | "0" | "false"));
    !asked_not_to && Settings::load(home).is_ok_and(|s| s.reports)
}

/// [`NOTICE`] when this build reports, the person allows it and was not told yet; from then
/// on reports may be sent.
#[must_use]
pub fn tell(home: &Home) -> Option<&'static str> {
    if server().is_none() || !allowed(home) || told_file(home).exists() {
        return None;
    }
    write(&told_file(home), b"").then_some(NOTICE)
}

/// Deletes every report that was not sent yet, and tells the person again should reports be
/// turned back on.
pub fn discard(home: &Home) {
    for path in files(home, "json")
        .into_iter()
        .chain(files(home, "sending"))
    {
        let _ = std::fs::remove_file(path);
    }
    let _ = std::fs::remove_file(dir(home).join("recent.json"));
    let _ = std::fs::remove_file(told_file(home));
}

/// Starts catching panics of this process, `engine` or `command`.
pub fn begin(home: &Home, process: &'static str) {
    let Some(server) = server() else { return };
    let reporter = Reporter {
        home: home.clone(),
        process,
        server,
        started: Instant::now(),
        crashes: AtomicU32::new(0),
        stalls: AtomicU32::new(0),
        waiting: AtomicBool::new(false),
    };
    if REPORTER.set(reporter).is_err() {
        return;
    }
    let previous = std::panic::take_hook();
    std::panic::set_hook(Box::new(move |info| {
        previous(info);
        if let Some(r) = REPORTER.get() {
            r.crashed(info);
        }
    }));
}

/// Ends a command: sends what it recorded. After a crash, returns what to tell the person.
#[must_use]
pub fn finish(crashed: bool) -> Option<&'static str> {
    catch_unwind(|| send_and_tell(crashed)).ok().flatten()
}

fn send_and_tell(crashed: bool) -> Option<&'static str> {
    let r = REPORTER.get()?;
    if !r.waiting.load(Ordering::SeqCst) {
        return None;
    }
    if crashed && let Some(notice) = tell(&r.home) {
        return Some(notice);
    }
    r.send_waiting(Duration::from_secs(3));
    crashed.then_some("an anonymous report of this crash goes to FrostWire's developers")
}

/// Marks engine work as going on until the returned guard is dropped; it is reported as a
/// stall once it takes longer than `limit`.
#[must_use]
pub fn busy(name: impl Into<String>, limit: Duration) -> Busy {
    static NEXT: AtomicU64 = AtomicU64::new(0);
    let name = name.into();
    let id = NEXT.fetch_add(1, Ordering::Relaxed);
    let limit = if limit == Duration::MAX {
        limit
    } else {
        shorter_in_tests(limit)
    };
    let guard = Busy(id);
    works().insert(
        id,
        Work {
            name: name.clone(),
            limit,
            waited: Duration::ZERO,
            reported: false,
        },
    );
    inject_fault(&name);
    guard
}

/// Engine work going on; see [`busy`].
#[derive(Debug)]
pub struct Busy(u64);

impl Drop for Busy {
    fn drop(&mut self) {
        works().remove(&self.0);
    }
}

fn works() -> MutexGuard<'static, BTreeMap<u64, Work>> {
    BUSY.lock().unwrap_or_else(PoisonError::into_inner)
}

/// Source builds only: `FW_TEST_STALL_MS` replaces the limits, so tests need not wait.
fn shorter_in_tests(limit: Duration) -> Duration {
    if is_release_build() {
        return limit;
    }
    std::env::var("FW_TEST_STALL_MS")
        .ok()
        .and_then(|v| v.parse().ok())
        .map_or(limit, Duration::from_millis)
}

/// Source builds only: `FW_TEST_FAULT=panic:<work>` or `hang:<work>` breaks that work.
fn inject_fault(name: &str) {
    if is_release_build() {
        return;
    }
    let Ok(fault) = std::env::var("FW_TEST_FAULT") else {
        return;
    };
    match fault.split_once(':') {
        Some(("panic", work)) if work == name => panic!("injected fault in /home/secret-name"),
        Some(("hang", work)) if work == name => std::thread::sleep(Duration::from_secs(8)),
        _ => {}
    }
}

/// Runs the engine's side in the background until the process ends: looks for stuck work,
/// sends reports and the heartbeat.
pub fn watch_engine() {
    if REPORTER.get().is_none() {
        return;
    }
    let _ = std::thread::Builder::new()
        .name("fw-reports".into())
        .spawn(|| {
            let Some(r) = REPORTER.get() else { return };
            let Ok(session) = crate::daemon::new_token() else {
                return;
            };
            for left_by_a_crash in files(&r.home, "sending") {
                let _ = std::fs::remove_file(left_by_a_crash);
            }
            let mut round = Round::default();
            loop {
                std::thread::sleep(Duration::from_millis(500));
                // A panic in here must not end the reports of all others.
                let _ = catch_unwind(AssertUnwindSafe(|| round.look(r, &session)));
            }
        });
}

/// What the engine's reporter remembers from one look to the next.
struct Round {
    last: Instant,
    next: Instant,
    sent: (u32, u32),
}

impl Default for Round {
    fn default() -> Self {
        let now = Instant::now();
        Self {
            last: now,
            next: now,
            sent: (0, 0),
        }
    }
}

impl Round {
    fn look(&mut self, r: &Reporter, session: &str) {
        let passed = self.last.elapsed();
        self.last = Instant::now();
        for (name, waited) in stuck(passed) {
            r.stalled(&name, waited);
        }
        let counts = (
            r.crashes.load(Ordering::SeqCst),
            r.stalls.load(Ordering::SeqCst),
        );
        // The first crash or stall goes out at once: the engine may not live long.
        let news = (self.sent.0 == 0 && counts.0 > 0) || (self.sent.1 == 0 && counts.1 > 0);
        if self.last < self.next && !news {
            return;
        }
        self.sent = counts;
        if !r.may_send() {
            self.next = self.last + Duration::from_secs(5);
            return;
        }
        self.next = self.last + HEARTBEAT;
        r.send_waiting(Duration::from_secs(6));
        // Asked again: sending may have taken long enough for the VPN to drop.
        if r.may_send() {
            let _ = r.post("/presence.php", &heartbeat(session, counts), 6);
        }
    }
}

/// Work that has just passed its limit. `passed` is the time since the last look, counted as
/// at most two seconds, so a computer that slept does not look like a stall.
fn stuck(passed: Duration) -> Vec<(String, Duration)> {
    let passed = passed.min(Duration::from_secs(2));
    let mut found = Vec::new();
    for work in works().values_mut() {
        work.waited += passed;
        if work.waited >= work.limit && !work.reported {
            work.reported = true;
            found.push((work.name.clone(), work.waited));
        }
    }
    found
}

fn heartbeat(session: &str, (crashes, stalls): (u32, u32)) -> Value {
    let version = env!("CARGO_PKG_VERSION");
    json!({
        "session_id": session,
        "platform": "cli",
        "app_version": version,
        "app_build": build_number(version).to_string(),
        "crash_reports": crashes.min(MAX_COUNT),
        "stall_reports": stalls.min(MAX_COUNT),
    })
}

impl Reporter {
    fn crashed(&self, info: &std::panic::PanicHookInfo<'_>) {
        let message = info.payload_as_str().unwrap_or_default();
        // `fw search | head`: the reader went away, which is no bug.
        if message.starts_with("failed printing to") {
            return;
        }
        let (file, line) = info.location().map_or(("elsewhere.rs".into(), 0), |l| {
            (source_file(l.file()), l.line())
        });
        let trace = std::backtrace::Backtrace::force_capture().to_string();
        let frames: Vec<Value> = functions(&trace)
            .into_iter()
            .map(|f| json!({ "function": f }))
            .collect();
        self.keep(
            &format!("{file}:{line}"),
            json!({
                "report_type": "crash",
                "panic_kind": panic_kind(message),
                "panic_file": file,
                "panic_line": line,
                "stack_frames": frames,
            }),
        );
        // Counted once it is on disk: the count is what makes the engine send at once.
        self.crashes.fetch_add(1, Ordering::SeqCst);
    }

    fn stalled(&self, work: &str, waited: Duration) {
        self.stalls.fetch_add(1, Ordering::SeqCst);
        crate::daemon_log!("{work} is stuck for {} s", waited.as_secs());
        let ms = u64::try_from(waited.as_millis()).unwrap_or(u64::MAX);
        self.keep(
            work,
            json!({
                "report_type": "stall",
                "operation": work,
                "stalled_ms": ms.clamp(1, 86_400_000),
            }),
        );
    }

    /// Writes a report to disk, unless the person opted out or `what` was reported enough.
    fn keep(&self, what: &str, mut report: Value) {
        if !allowed(&self.home) || !self.home_is_there() || !self.first_ones(what) {
            return;
        }
        let Ok(nonce) = crate::daemon::new_token() else {
            return;
        };
        let version = env!("CARGO_PKG_VERSION");
        let os = match std::env::consts::OS {
            known @ ("windows" | "macos" | "linux") => known,
            _ => "other",
        };
        let common = json!({
            "schema_version": 1,
            "platform": "cli",
            "app_version": version,
            "app_build": build_number(version).to_string(),
            "process": self.process,
            "os_name": os,
            "os_arch": std::env::consts::ARCH,
            "cpu_count": std::thread::available_parallelism().map_or(1, usize::from),
            "uptime_s": self.started.elapsed().as_secs(),
            "i2p_version": env!("FW_I2P_VERSION"),
            "report_nonce": nonce,
        });
        if let (Some(to), Value::Object(from)) = (report.as_object_mut(), common) {
            to.extend(from);
        }
        let name = format!("report-{:012}-{nonce}.json", crate::logs::now_secs());
        if write(&dir(&self.home).join(name), report.to_string().as_bytes()) {
            self.waiting.store(true, Ordering::SeqCst);
        }
        let mut old = files(&self.home, "json");
        old.truncate(old.len().saturating_sub(MAX_WAITING));
        for path in old {
            let _ = std::fs::remove_file(path);
        }
    }

    fn home_is_there(&self) -> bool {
        self.home.ensure().is_ok()
    }

    /// Counts a report of `what`; false after [`MAX_PER_HOUR`] in an hour. Kept on disk, so a
    /// script that runs a crashing command a thousand times sends five.
    fn first_ones(&self, what: &str) -> bool {
        let path = dir(&self.home).join("recent.json");
        let now = crate::logs::now_secs();
        let mut recent: BTreeMap<String, Vec<u64>> = std::fs::read(&path)
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default();
        recent.retain(|_, times| {
            times.retain(|t| *t <= now && now - t < 3600);
            !times.is_empty()
        });
        let times = recent.entry(what.to_string()).or_default();
        if times.len() >= MAX_PER_HOUR {
            return false;
        }
        times.push(now);
        serde_json::to_vec(&recent).is_ok_and(|b| write(&path, &b))
    }

    fn may_send(&self) -> bool {
        if !allowed(&self.home) {
            // Turned off by editing the file, or with DO_NOT_TRACK.
            discard(&self.home);
            return false;
        }
        if !told_file(&self.home).exists() {
            return false;
        }
        // Behind VPN-Drop protection nothing of fw's goes out without the VPN.
        Settings::load(&self.home).is_ok_and(|s| !s.vpn_required || crate::vpn::detect().active)
    }

    fn send_waiting(&self, timeout: Duration) {
        for path in files(&self.home, "json") {
            if !self.may_send() {
                return;
            }
            // Renamed first, so that an engine and a command never both send it.
            let mine = path.with_extension("sending");
            if std::fs::rename(&path, &mine).is_err() {
                continue;
            }
            let report = std::fs::read(&mine)
                .ok()
                .and_then(|b| serde_json::from_slice::<Value>(&b).ok());
            let taken = report.is_none_or(|r| self.post("/", &r, timeout.as_secs()));
            if taken {
                let _ = std::fs::remove_file(&mine);
            } else {
                let _ = std::fs::rename(&mine, &path);
                return;
            }
        }
    }

    /// Whether the server took it, or refused it for good.
    fn post(&self, path: &str, body: &Value, timeout: u64) -> bool {
        let agent: ureq::Agent = ureq::Agent::config_builder()
            .timeout_global(Some(Duration::from_secs(timeout)))
            .max_redirects(0)
            .http_status_as_error(false)
            .user_agent("")
            .build()
            .into();
        agent
            .post(format!("{}{path}", self.server))
            .header("Content-Type", "application/json")
            .send(body.to_string())
            .is_ok_and(|r| matches!(r.status().as_u16(), 200..=299 | 400 | 413))
    }
}

/// The reports on disk, oldest first: `json` ones wait, `sending` ones are on their way.
fn files(home: &Home, kind: &str) -> Vec<PathBuf> {
    let mut found: Vec<PathBuf> = std::fs::read_dir(dir(home))
        .into_iter()
        .flatten()
        .flatten()
        .map(|e| e.path())
        .filter(|p| {
            p.extension().is_some_and(|e| e == kind)
                && p.file_name()
                    .is_some_and(|n| n.to_string_lossy().starts_with("report-"))
        })
        .collect();
    found.sort();
    found
}

fn write(path: &Path, bytes: &[u8]) -> bool {
    path.parent()
        .is_some_and(|d| std::fs::create_dir_all(d).is_ok())
        && write_atomic(path, bytes, true).is_ok()
}
