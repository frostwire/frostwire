// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The background engine process: `fw start` launches it, `fw stop` ends it.
//!
//! It owns the [`crate::engine::Engine`], listens on a random loopback TCP port and writes
//! `daemon.json` (port, secret token, pid; private to the user) so commands can find it. One
//! thread answers each connection; a watcher checks the VPN every few seconds when VPN-Drop
//! protection is on, and looks after the built-in I2P router. On `Shutdown`, or when the system
//! asks the process to stop, it stops the session, removes `daemon.json` and exits.
//!
//! ```
//! let token = frostwire::daemon::new_token().unwrap();
//! assert_eq!(token.len(), 32);
//! assert!(token.bytes().all(|b| b.is_ascii_hexdigit()));
//! ```

use crate::client;
use crate::engine::Engine;
use crate::error::{ErrorCode, FwError, Result};
use crate::home_lock::{self, Lock};
use crate::paths::{Home, write_atomic};
use crate::protocol::{DaemonInfo, Envelope, Reply, Request};
use crate::reports;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, AtomicUsize, Ordering};
use std::time::{Duration, Instant};

/// The longest request line the engine reads (before the token is checked). Requests carry
/// paths and magnet links, never file contents, so this is plenty.
pub const MAX_REQUEST: u64 = 64 * 1024;

/// Connections served at once; more are closed right away.
pub const MAX_CONNECTIONS: usize = 64;

/// How often VPN-Drop protection looks at the VPN.
pub const VPN_CHECK_INTERVAL: Duration = Duration::from_secs(5);

/// How often the engine looks after its own I2P router.
pub const ROUTER_CHECK_INTERVAL: Duration = Duration::from_secs(1);

/// A random 128-bit token in hex.
///
/// # Errors
/// [`ErrorCode::Internal`] when the system has no randomness.
pub fn new_token() -> Result<String> {
    let mut bytes = [0u8; 16];
    getrandom::fill(&mut bytes)
        .map_err(|e| FwError::internal(format!("no system randomness: {e}")))?;
    Ok(crate::magnet::hex(&bytes))
}

/// Compares two strings in time that does not depend on where they differ.
///
/// ```
/// assert!(frostwire::daemon::same_token("abc", "abc"));
/// assert!(!frostwire::daemon::same_token("abc", "abd"));
/// assert!(!frostwire::daemon::same_token("abc", "ab"));
/// ```
#[must_use]
pub fn same_token(a: &str, b: &str) -> bool {
    a.len() == b.len()
        && a.bytes()
            .zip(b.bytes())
            .fold(0u8, |acc, (x, y)| acc | (x ^ y))
            == 0
}

fn handle(engine: &Engine, mesh: &crate::mesh::Mesh, request: Request) -> Reply {
    fn to<T: serde::Serialize>(r: Result<T>) -> Reply {
        match r.and_then(|v| {
            serde_json::to_value(v).map_err(|e| FwError::internal(format!("encoding: {e}")))
        }) {
            Ok(v) => Reply::ok(v),
            Err(e) => Reply::err(e),
        }
    }
    match request {
        Request::Icebridge { action } => to(mesh.request(action, engine.vpn_blocked())),
        Request::Status => to(engine.status()),
        Request::Add {
            source,
            save_dir,
            peers,
            paused,
            only,
            sequential,
            network,
            seeding,
            published,
        } => to(engine.add_seeding(
            &source,
            save_dir.as_deref(),
            &peers,
            paused,
            &crate::files::Selection {
                only,
                sequential,
                network,
            },
            &seeding,
            published,
        )),
        Request::Network { id, mode } => to(engine.set_network(&id, mode)),
        Request::ReloadIpFilter => to(engine.apply_ip_filter()),
        Request::PauseAll => to(engine.pause_all()),
        Request::ResumeAll => to(engine.resume_all()),
        Request::Recheck { id } => to(engine.recheck(&id)),
        Request::Announce { id } => to(engine.announce(&id)),
        Request::Peers { id } => to(engine.peers(&id)),
        Request::Trackers { id, add, remove } => to(engine.trackers(&id, &add, &remove)),
        Request::Limit {
            id,
            download,
            upload,
            seeding,
        } => to(engine.set_limits(&id, download, upload).and_then(|t| {
            if seeding.is_empty() {
                Ok(t)
            } else {
                engine.set_seeding(&id, &seeding)
            }
        })),
        Request::Accounting => to(engine.accounting_report()),
        Request::List => to(engine.list()),
        Request::Get { id } => to(engine.get(&id)),
        Request::Settle { id } => to(engine.settle(&id)),
        Request::Pause { id } => to(engine.pause(&id)),
        Request::Resume { id } => to(engine.resume(&id)),
        Request::Files { id } => to(engine.files(&id)),
        Request::Prioritize {
            id,
            priority,
            files,
        } => to(engine.prioritize(&id, priority, &files)),
        Request::Sequential { id, on } => to(engine.set_sequential(&id, on)),
        Request::Move {
            id,
            dir,
            timeout_secs,
        } => to(engine.move_to(&id, &dir, Duration::from_secs(timeout_secs))),
        Request::Remove {
            id,
            delete_files,
            delete_torrent,
        } => to(engine.remove(&id, delete_files, delete_torrent)),
        Request::ReloadSettings => to(engine.reload_settings().and_then(|()| engine.status())),
        Request::Router => to(Ok(engine.router_status())),
        Request::Shutdown => Reply::ok(serde_json::json!({"stopping": true})),
    }
}

fn already_running(pid: u32) -> FwError {
    FwError::new(
        ErrorCode::Conflict,
        format!("an engine already runs for this home (pid {pid})"),
    )
}

/// Takes the lock on the home, which is `None` when the file system has no locks.
fn lock_home(home: &Home) -> Result<Option<std::fs::File>> {
    match home_lock::take(home)? {
        Lock::Mine(file) => {
            // Its engine is dead, even when another program now listens on its port. One without
            // a lock may live: `claim` looks at its port.
            if client::daemon_info(home).is_ok_and(|old| old.locked) {
                let _ = std::fs::remove_file(home.daemon_file());
            }
            Ok(Some(file))
        }
        Lock::Taken => Err(already_running(
            client::daemon_info(home).map_or(0, |i| i.pid),
        )),
        Lock::Unsupported(e) => {
            crate::daemon_log!("no lock on this home, going by daemon.json alone: {e}");
            Ok(None)
        }
    }
}

/// Creates `daemon.json` only if no other engine holds it: the file is written in full under
/// a private temporary name, then hard-linked into place, which fails when the name exists.
/// A `daemon.json` whose port nobody listens on is left over from a crash and is replaced.
fn claim(home: &Home, info: &DaemonInfo) -> Result<()> {
    let bytes = serde_json::to_vec_pretty(info).map_err(|e| FwError::internal(format!("{e}")))?;
    let tmp = home.root().join(format!("daemon.json.{}.claim", info.pid));
    let _ = std::fs::remove_file(&tmp);
    write_atomic(&tmp, &bytes, true)?;
    let target = home.daemon_file();
    let mut result = Ok(());
    for _ in 0..2 {
        match std::fs::hard_link(&tmp, &target) {
            Ok(()) => {
                result = Ok(());
                break;
            }
            Err(e) if e.kind() == std::io::ErrorKind::AlreadyExists => {
                let holder = std::fs::read(&target)
                    .ok()
                    .and_then(|b| serde_json::from_slice::<DaemonInfo>(&b).ok());
                let alive = holder.as_ref().is_some_and(|h| {
                    TcpStream::connect_timeout(
                        &std::net::SocketAddr::from(([127, 0, 0, 1], h.port)),
                        Duration::from_secs(2),
                    )
                    .is_ok()
                });
                if alive {
                    result = Err(already_running(holder.map_or(0, |h| h.pid)));
                    break;
                }
                let _ = std::fs::remove_file(&target);
                result = Err(FwError::new(
                    ErrorCode::Conflict,
                    "another engine is claiming this home",
                ));
            }
            Err(e) => {
                result = Err(FwError::io("writing daemon.json", &e));
                break;
            }
        }
    }
    let _ = std::fs::remove_file(&tmp);
    result
}

/// The name of a request as a report gives it, and how long it may take.
fn work(request: &Request) -> (String, Duration) {
    let op = serde_json::to_value(request)
        .ok()
        .and_then(|v| v["op"].as_str().map(str::to_string))
        .unwrap_or_default();
    let limit = match request {
        Request::Move { timeout_secs, .. } => {
            reports::STALL_AFTER.saturating_add(Duration::from_secs(*timeout_secs))
        }
        // They queue behind each other, and a search takes up to ten seconds.
        Request::Icebridge { .. } => reports::STALL_AFTER * 4,
        _ => reports::STALL_AFTER,
    };
    (format!("request.{op}"), limit)
}

/// Runs one piece of the engine's upkeep; false when it panicked. The next round tries again.
fn upkeep(name: &str, f: impl FnOnce()) -> bool {
    catch_unwind(AssertUnwindSafe(|| {
        let _busy = reports::busy(name, reports::STALL_AFTER);
        f();
    }))
    .is_ok()
}

/// One of the [`MAX_CONNECTIONS`], given back however its thread ends.
struct Slot(Arc<AtomicUsize>);

impl Drop for Slot {
    fn drop(&mut self) {
        self.0.fetch_sub(1, Ordering::SeqCst);
    }
}

/// Reads one request, answers it; returns whether it asked to shut down.
fn serve(engine: &Engine, mesh: &crate::mesh::Mesh, token: &str, stream: &TcpStream) -> bool {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(30)));
    let mut reader = BufReader::new(stream.take(MAX_REQUEST));
    let mut line = String::new();
    if reader.read_line(&mut line).unwrap_or(0) == 0 {
        return false;
    }
    let (reply, shutdown) = match serde_json::from_str::<Envelope>(&line) {
        Err(e) => (
            Reply::err(FwError::invalid(format!("bad request: {e}"))),
            false,
        ),
        Ok(env) if !same_token(&env.token, token) => (
            Reply::err(FwError::new(
                ErrorCode::Conflict,
                "wrong token: this engine belongs to another FrostWire home",
            )),
            false,
        ),
        Ok(env) => {
            let shutdown = env.request == Request::Shutdown;
            let (name, limit) = work(&env.request);
            // A bug in one request is answered as one, and leaves the engine running.
            let reply = catch_unwind(AssertUnwindSafe(|| {
                let _busy = reports::busy(name, limit);
                handle(engine, mesh, env.request)
            }))
            .unwrap_or_else(|_| {
                Reply::err(
                    FwError::internal("the engine hit a bug answering this")
                        .with_hint("the engine still runs; `fw logs` has the details"),
                )
            });
            (reply, shutdown)
        }
    };
    let mut writer = stream;
    if let Ok(mut text) = serde_json::to_string(&reply) {
        text.push('\n');
        let _ = writer.write_all(text.as_bytes());
        let _ = writer.flush();
    }
    shutdown
}

/// How often the engine looks after the IceBridge node.
const NODE_CHECK_INTERVAL: Duration = Duration::from_millis(500);

/// How often the IceBridge node is told what is being seeded.
const SEEDS_CHECK_INTERVAL: Duration = Duration::from_secs(5);

/// Keeps the IceBridge node as the settings and VPN-Drop protection want it, on a thread of its
/// own: starting it can take a while, and must not delay the torrent engine.
fn watch_node(
    engine: &Arc<Engine>,
    mesh: &Arc<crate::mesh::Mesh>,
    stopping: &Arc<AtomicBool>,
) -> std::thread::JoinHandle<()> {
    let (engine, mesh, stopping) = (Arc::clone(engine), Arc::clone(mesh), Arc::clone(stopping));
    std::thread::spawn(move || {
        let mut seeds_at = Instant::now();
        while !stopping.load(Ordering::SeqCst) {
            // A panic here must not end the upkeep; the next round tries again.
            let _ = catch_unwind(AssertUnwindSafe(|| {
                // The first start mines the identity, which can be slow.
                let _busy = reports::busy("upkeep.icebridge", reports::STALL_AFTER * 10);
                mesh.sync(engine.vpn_blocked());
                if Instant::now() >= seeds_at {
                    seeds_at = Instant::now() + SEEDS_CHECK_INTERVAL;
                    mesh.list_seeds(|default| engine.open_seeds(default));
                }
            }));
            std::thread::sleep(NODE_CHECK_INTERVAL);
        }
    })
}

/// Looks after the VPN, the I2P router, the listen port and the seeding limits.
fn watch_engine(engine: &Arc<Engine>, stopping: &Arc<AtomicBool>) -> std::thread::JoinHandle<()> {
    let (engine, stopping) = (Arc::clone(engine), Arc::clone(stopping));
    std::thread::spawn(move || {
        let mut last = Instant::now()
            .checked_sub(VPN_CHECK_INTERVAL)
            .unwrap_or_else(Instant::now);
        let mut router = Instant::now();
        while !stopping.load(Ordering::SeqCst) {
            if last.elapsed() >= VPN_CHECK_INTERVAL {
                if !upkeep("upkeep.vpn", || engine.vpn_check(None)) {
                    // Unable to tell whether there is a VPN: with protection on, hold back.
                    upkeep("upkeep.vpn-hold", || engine.vpn_check(Some(false)));
                }
                last = Instant::now();
            }
            if router.elapsed() >= ROUTER_CHECK_INTERVAL {
                upkeep("upkeep.router", || engine.router_tick());
                upkeep("upkeep.listen", || engine.listen_tick());
                upkeep("upkeep.seeding", || engine.seed_tick(Instant::now()));
                router = Instant::now();
            }
            std::thread::sleep(Duration::from_millis(200));
        }
    })
}

/// Calls `stop` when the system asks this process to end (a service manager, a restart of the
/// computer) or on Ctrl-C. Ctrl-C while it is `stopping` ends it at once, in case it hangs.
#[cfg(unix)]
fn stop_on_signals(stopping: &Arc<AtomicBool>, stop: impl Fn() + Send + 'static) {
    use signal_hook::consts::{SIGHUP, SIGINT, SIGTERM};
    let mut wanted = vec![SIGTERM, SIGINT];
    // The terminal was closed. Without one it is left alone: `nohup` has it ignored.
    if std::io::IsTerminal::is_terminal(&std::io::stderr()) {
        wanted.push(SIGHUP);
    }
    let signals =
        signal_hook::flag::register_conditional_shutdown(SIGINT, 130, Arc::clone(stopping))
            .and_then(|_| signal_hook::iterator::Signals::new(wanted));
    match signals {
        Ok(mut signals) => {
            std::thread::spawn(move || {
                for signal in signals.forever() {
                    crate::daemon_log!("stopping on signal {signal}");
                    stop();
                }
            });
        }
        Err(e) => crate::daemon_log!("signals will not stop the engine in order: {e}"),
    }
}

/// Runs the engine in this process until a `Shutdown` request or, on Unix, a signal to stop
/// (what the background process started by `fw start` does; `fw start --foreground` calls it
/// directly).
///
/// # Errors
/// [`ErrorCode::Conflict`] when an engine already runs for this home, [`ErrorCode::Engine`]
/// when libtorrent cannot start, [`ErrorCode::Io`] when `daemon.json` cannot be written.
pub fn run(home: &Home) -> Result<()> {
    home.ensure()?;
    if let Ok(info) = client::ping(home) {
        return Err(already_running(info.pid));
    }
    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|e| FwError::io("opening the command port", &e))?;
    let port = listener
        .local_addr()
        .map_err(|e| FwError::io("reading the command port", &e))?
        .port();
    let token = new_token()?;
    // Held until this function returns: the transfers are saved and daemon.json removed by then.
    let lock = lock_home(home)?;
    let info = DaemonInfo {
        pid: std::process::id(),
        port,
        token: token.clone(),
        version: env!("CARGO_PKG_VERSION").into(),
        started_at: std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_or(0, |d| d.as_secs()),
        locked: lock.is_some(),
    };
    let stopping = Arc::new(AtomicBool::new(false));
    let stop = {
        let stopping = Arc::clone(&stopping);
        move || {
            stopping.store(true, Ordering::SeqCst);
            // Wake the accept loop so it sees the flag.
            let _ = TcpStream::connect(("127.0.0.1", port));
        }
    };
    #[cfg(unix)]
    stop_on_signals(&stopping, stop.clone());
    // Claim the home before starting libtorrent, so two engines never share it.
    claim(home, &info)?;
    let engine = match Engine::start(home.clone()) {
        Ok(e) => Arc::new(e),
        Err(e) => {
            let _ = std::fs::remove_file(home.daemon_file());
            return Err(e);
        }
    };
    crate::daemon_log!(
        "engine {} running, pid {}, command port {port}",
        info.version,
        info.pid
    );
    crate::daemon_log!("{}", crate::output::SUPPORT);

    reports::watch_engine();
    crate::update::check_in_background(home, true);
    let watcher = watch_engine(&engine, &stopping);
    let mesh = Arc::new(crate::mesh::Mesh::new(home, engine.vpn_blocked()));
    let node_watcher = watch_node(&engine, &mesh, &stopping);
    let active = Arc::new(AtomicUsize::new(0));
    for stream in listener.incoming() {
        if stopping.load(Ordering::SeqCst) {
            break;
        }
        let Ok(stream) = stream else { continue };
        let slot = Slot(Arc::clone(&active));
        if active.fetch_add(1, Ordering::SeqCst) >= MAX_CONNECTIONS {
            continue;
        }
        let engine = Arc::clone(&engine);
        let mesh = Arc::clone(&mesh);
        let token = token.clone();
        let stop = stop.clone();
        // When the thread cannot start, the closure is dropped and the slot with it.
        let _ = std::thread::Builder::new()
            .name("fw-request".into())
            .spawn(move || {
                let _slot = slot;
                if serve(&engine, &mesh, &token, &stream) {
                    stop();
                }
            });
    }
    let _ = watcher.join();
    let _ = node_watcher.join();
    {
        let _busy = reports::busy("engine.shutdown", reports::STALL_AFTER);
        engine.shutdown();
    }
    let _ = std::fs::remove_file(home.daemon_file());
    crate::daemon_log!("stopped");
    Ok(())
}
