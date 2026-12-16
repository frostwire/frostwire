// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The background engine process: `fw start` launches it, `fw stop` ends it.
//!
//! It owns the [`crate::engine::Engine`], listens on a random loopback TCP port and writes
//! `daemon.json` (port, secret token, pid; private to the user) so commands can find it. One
//! thread answers each connection; a watcher checks the VPN every few seconds when VPN-Drop
//! protection is on, and looks after the built-in I2P router. On `Shutdown` it stops the session, removes `daemon.json` and exits.
//!
//! ```
//! let token = frostwire::daemon::new_token().unwrap();
//! assert_eq!(token.len(), 32);
//! assert!(token.bytes().all(|b| b.is_ascii_hexdigit()));
//! ```

use crate::client;
use crate::engine::Engine;
use crate::error::{ErrorCode, FwError, Result};
use crate::paths::{Home, write_atomic};
use crate::protocol::{DaemonInfo, Envelope, Reply, Request};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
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
        Request::Icebridge { action } => to(mesh.request(action)),
        Request::Status => to(engine.status()),
        Request::Add {
            source,
            save_dir,
            peers,
            paused,
            only,
            sequential,
            network,
        } => to(engine.add(
            &source,
            save_dir.as_deref(),
            &peers,
            paused,
            &crate::files::Selection {
                only,
                sequential,
                network,
            },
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
        } => to(engine.set_limits(&id, download, upload)),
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
            (handle(engine, mesh, env.request), shutdown)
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

/// Runs the engine in this process until a `Shutdown` request (what the background process
/// started by `fw start` does; `fw start --foreground` calls it directly).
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
    let info = DaemonInfo {
        pid: std::process::id(),
        port,
        token: token.clone(),
        version: env!("CARGO_PKG_VERSION").into(),
        started_at: std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .map_or(0, |d| d.as_secs()),
    };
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

    let stopping = Arc::new(AtomicBool::new(false));
    let watcher = {
        let engine = Arc::clone(&engine);
        let stopping = Arc::clone(&stopping);
        std::thread::spawn(move || {
            let mut last = Instant::now()
                .checked_sub(VPN_CHECK_INTERVAL)
                .unwrap_or_else(Instant::now);
            let mut router = Instant::now();
            while !stopping.load(Ordering::SeqCst) {
                if last.elapsed() >= VPN_CHECK_INTERVAL {
                    engine.vpn_tick(None);
                    last = Instant::now();
                }
                if router.elapsed() >= ROUTER_CHECK_INTERVAL {
                    engine.router_tick();
                    engine.listen_tick();
                    router = Instant::now();
                }
                std::thread::sleep(Duration::from_millis(200));
            }
        })
    };

    let mesh = Arc::new(crate::mesh::Mesh::new(home));
    let active = Arc::new(AtomicUsize::new(0));
    for stream in listener.incoming() {
        let Ok(stream) = stream else { continue };
        if stopping.load(Ordering::SeqCst) {
            break;
        }
        if active.fetch_add(1, Ordering::SeqCst) >= MAX_CONNECTIONS {
            active.fetch_sub(1, Ordering::SeqCst);
            continue;
        }
        let engine = Arc::clone(&engine);
        let mesh = Arc::clone(&mesh);
        let token = token.clone();
        let stopping = Arc::clone(&stopping);
        let done = Arc::clone(&active);
        let spawned = std::thread::Builder::new()
            .name("fw-request".into())
            .spawn(move || {
                if serve(&engine, &mesh, &token, &stream) {
                    stopping.store(true, Ordering::SeqCst);
                    // Wake the accept loop so it sees the flag.
                    let _ = TcpStream::connect(("127.0.0.1", port));
                }
                done.fetch_sub(1, Ordering::SeqCst);
            });
        if spawned.is_err() {
            active.fetch_sub(1, Ordering::SeqCst);
        }
    }
    let _ = watcher.join();
    engine.shutdown();
    let _ = std::fs::remove_file(home.daemon_file());
    crate::daemon_log!("stopped");
    Ok(())
}
