// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The background engine process: `fw start` launches it, `fw stop` ends it.
//!
//! It owns the [`crate::engine::Engine`], listens on a random loopback TCP port and writes
//! `daemon.json` (port, secret token, pid; private to the user) so commands can find it. One
//! thread answers each connection; a VPN-Drop watcher checks the VPN every few seconds when the
//! protection is on. On `Shutdown` it stops the session, removes `daemon.json` and exits.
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
use crate::protocol::{DaemonInfo, Envelope, MAX_LINE, Reply, Request};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::Arc;
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::{Duration, Instant};

/// How often VPN-Drop protection looks at the VPN.
pub const VPN_CHECK_INTERVAL: Duration = Duration::from_secs(5);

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

fn handle(engine: &Engine, request: Request) -> Reply {
    fn to<T: serde::Serialize>(r: Result<T>) -> Reply {
        match r.and_then(|v| {
            serde_json::to_value(v).map_err(|e| FwError::internal(format!("encoding: {e}")))
        }) {
            Ok(v) => Reply::ok(v),
            Err(e) => Reply::err(e),
        }
    }
    match request {
        Request::Status => to(engine.status()),
        Request::Add {
            source,
            save_dir,
            peers,
            paused,
        } => to(engine.add(&source, save_dir.as_deref(), &peers, paused)),
        Request::List => to(engine.list()),
        Request::Get { id } => to(engine.get(&id)),
        Request::Pause { id } => to(engine.pause(&id)),
        Request::Resume { id } => to(engine.resume(&id)),
        Request::Remove { id, delete_files } => to(engine.remove(&id, delete_files)),
        Request::ReloadSettings => to(engine.reload_settings().and_then(|()| engine.status())),
        Request::Shutdown => Reply::ok(serde_json::json!({"stopping": true})),
    }
}

/// Reads one request, answers it; returns whether it asked to shut down.
fn serve(engine: &Engine, token: &str, stream: &TcpStream) -> bool {
    let _ = stream.set_read_timeout(Some(Duration::from_secs(30)));
    let mut reader = BufReader::new(stream.take(MAX_LINE));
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
            (handle(engine, env.request), shutdown)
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
        return Err(FwError::new(
            ErrorCode::Conflict,
            format!("an engine already runs for this home (pid {})", info.pid),
        ));
    }
    let listener = TcpListener::bind("127.0.0.1:0")
        .map_err(|e| FwError::io("opening the command port", &e))?;
    let port = listener
        .local_addr()
        .map_err(|e| FwError::io("reading the command port", &e))?
        .port();
    let engine = Arc::new(Engine::start(home.clone())?);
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
    let bytes = serde_json::to_vec_pretty(&info).map_err(|e| FwError::internal(format!("{e}")))?;
    write_atomic(&home.daemon_file(), &bytes, true)?;
    eprintln!(
        "fw daemon: engine {} running, pid {}, command port {port}",
        info.version, info.pid
    );

    let stopping = Arc::new(AtomicBool::new(false));
    let watcher = {
        let engine = Arc::clone(&engine);
        let stopping = Arc::clone(&stopping);
        std::thread::spawn(move || {
            let mut last = Instant::now()
                .checked_sub(VPN_CHECK_INTERVAL)
                .unwrap_or_else(Instant::now);
            while !stopping.load(Ordering::SeqCst) {
                if last.elapsed() >= VPN_CHECK_INTERVAL {
                    engine.vpn_tick(None);
                    last = Instant::now();
                }
                std::thread::sleep(Duration::from_millis(200));
            }
        })
    };

    for stream in listener.incoming() {
        let Ok(stream) = stream else { continue };
        if stopping.load(Ordering::SeqCst) {
            break;
        }
        let engine = Arc::clone(&engine);
        let token = token.clone();
        let stopping = Arc::clone(&stopping);
        std::thread::spawn(move || {
            if serve(&engine, &token, &stream) {
                stopping.store(true, Ordering::SeqCst);
                // Wake the accept loop so it sees the flag.
                let _ = TcpStream::connect(("127.0.0.1", port));
            }
        });
    }
    let _ = watcher.join();
    engine.shutdown();
    let _ = std::fs::remove_file(home.daemon_file());
    eprintln!("fw daemon: stopped");
    Ok(())
}
