// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Talking to the background engine, and starting and stopping it.
//!
//! ```no_run
//! use frostwire::{client, paths::Home, protocol::Request};
//! let home = Home::resolve(None).unwrap();
//! let transfers = client::request(&home, &Request::List).unwrap();
//! println!("{transfers}");
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::paths::Home;
use crate::protocol::{DaemonInfo, Envelope, MAX_LINE, Reply, Request};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpStream;
use std::path::Path;
use std::time::{Duration, Instant};

/// How long `fw start` waits for the engine to answer.
pub const START_TIMEOUT: Duration = Duration::from_secs(30);

/// How long `fw stop` waits for the engine to exit.
pub const STOP_TIMEOUT: Duration = Duration::from_secs(30);

/// Reads `daemon.json`.
///
/// # Errors
/// [`ErrorCode::DaemonNotRunning`] when it is missing or unreadable.
///
/// ```
/// let home = frostwire::paths::Home::at("/nonexistent/fw");
/// assert_eq!(frostwire::client::daemon_info(&home).unwrap_err().code,
///            frostwire::error::ErrorCode::DaemonNotRunning);
/// ```
pub fn daemon_info(home: &Home) -> Result<DaemonInfo> {
    let bytes = std::fs::read(home.daemon_file()).map_err(|_| FwError::daemon_not_running())?;
    serde_json::from_slice(&bytes).map_err(|_| FwError::daemon_not_running())
}

/// Sends one request to the engine described by `info` and returns its data.
///
/// # Errors
/// [`ErrorCode::DaemonNotRunning`] when nothing answers, or the engine's own error.
pub fn send(info: &DaemonInfo, request: &Request, timeout: Duration) -> Result<serde_json::Value> {
    let addr = std::net::SocketAddr::from(([127, 0, 0, 1], info.port));
    let stream = TcpStream::connect_timeout(&addr, Duration::from_secs(3))
        .map_err(|_| FwError::daemon_not_running())?;
    let _ = stream.set_read_timeout(Some(timeout));
    let mut line = serde_json::to_string(&Envelope {
        token: info.token.clone(),
        request: request.clone(),
    })
    .map_err(|e| FwError::internal(format!("encoding the request: {e}")))?;
    line.push('\n');
    let mut writer = &stream;
    writer
        .write_all(line.as_bytes())
        .map_err(|_| FwError::daemon_not_running())?;
    let mut reply = String::new();
    BufReader::new((&stream).take(MAX_LINE))
        .read_line(&mut reply)
        .map_err(|e| {
            if matches!(
                e.kind(),
                std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut
            ) {
                FwError::new(ErrorCode::Timeout, "the engine did not answer in time")
            } else {
                FwError::daemon_not_running()
            }
        })?;
    if reply.trim().is_empty() {
        return Err(FwError::daemon_not_running());
    }
    serde_json::from_str::<Reply>(&reply)
        .map_err(|e| FwError::internal(format!("bad reply from the engine: {e}")))?
        .into_result()
}

/// Sends one request to this home's engine.
///
/// # Errors
/// [`ErrorCode::DaemonNotRunning`] when it is not running, or the engine's error.
pub fn request(home: &Home, request: &Request) -> Result<serde_json::Value> {
    send(&daemon_info(home)?, request, Duration::from_secs(60))
}

/// Sends one request and decodes the data as `T`.
///
/// # Errors
/// As [`request`], and [`ErrorCode::Internal`] when the data has another shape.
pub fn request_as<T: serde::de::DeserializeOwned>(home: &Home, req: &Request) -> Result<T> {
    serde_json::from_value(request(home, req)?)
        .map_err(|e| FwError::internal(format!("unexpected reply from the engine: {e}")))
}

/// Asks the engine for its status; succeeds only when it answers.
///
/// # Errors
/// [`ErrorCode::DaemonNotRunning`].
pub fn ping(home: &Home) -> Result<DaemonInfo> {
    let info = daemon_info(home)?;
    send(&info, &Request::Status, Duration::from_secs(5))?;
    Ok(info)
}

/// Starts the engine as a background process running `exe daemon` with this home, and waits
/// until it answers.
///
/// # Errors
/// [`ErrorCode::Io`] when the process cannot start, [`ErrorCode::Timeout`] when it does not
/// answer in [`START_TIMEOUT`] (its log is in `daemon.log`).
pub fn spawn(home: &Home, exe: &Path) -> Result<DaemonInfo> {
    home.ensure()?;
    // A stale daemon.json from a crash would make us wait for a dead engine.
    if ping(home).is_err() {
        let _ = std::fs::remove_file(home.daemon_file());
    }
    crate::logs::rotate(&home.log_file());
    let log = std::fs::OpenOptions::new()
        .create(true)
        .append(true)
        .open(home.log_file())
        .map_err(|e| FwError::io("opening daemon.log", &e))?;
    let log2 = log
        .try_clone()
        .map_err(|e| FwError::io("opening daemon.log", &e))?;
    // Returns how the engine ended once it has exited, `None` while it runs.
    #[cfg(not(windows))]
    let mut exited = {
        use std::os::unix::process::CommandExt;
        use std::process::{Command, Stdio};
        let mut cmd = Command::new(exe);
        cmd.arg("--home")
            .arg(home.root())
            .arg("daemon")
            .stdin(Stdio::null())
            .stdout(Stdio::from(log))
            .stderr(Stdio::from(log2));
        // Its own process group: Ctrl-C in the terminal that ran `fw start` does not stop it.
        cmd.process_group(0);
        let mut child = cmd
            .spawn()
            .map_err(|e| FwError::io("starting the engine", &e))?;
        move || {
            child
                .try_wait()
                .ok()
                .flatten()
                .map(|status| status.to_string())
        }
    };
    // On Windows the engine must get only NUL and daemon.log, never our own stdio pipes, or a
    // caller that captures `fw start`'s output would wait for the engine to exit.
    #[cfg(windows)]
    let mut exited = {
        drop(log2);
        let mut child = crate::detach::spawn_engine(exe, home.root(), &log)
            .map_err(|e| FwError::io("starting the engine", &e))?;
        move || {
            child
                .try_wait()
                .ok()
                .flatten()
                .map(|status| status.to_string())
        }
    };
    let deadline = Instant::now() + START_TIMEOUT;
    loop {
        if let Ok(info) = ping(home) {
            return Ok(info);
        }
        if let Some(status) = exited() {
            // It may have lost a race with an engine started at the same moment.
            if let Ok(info) = ping(home) {
                return Ok(info);
            }
            return Err(FwError::new(
                ErrorCode::Engine,
                format!("the engine exited at start ({status})"),
            )
            .with_hint(format!("see {}", home.log_file().display())));
        }
        if Instant::now() > deadline {
            return Err(
                FwError::new(ErrorCode::Timeout, "the engine did not start in time")
                    .with_hint(format!("see {}", home.log_file().display())),
            );
        }
        std::thread::sleep(Duration::from_millis(100));
    }
}

/// Asks the engine to stop and waits until it no longer answers.
///
/// # Errors
/// [`ErrorCode::DaemonNotRunning`] when it was not running, [`ErrorCode::Timeout`] when it
/// does not stop in [`STOP_TIMEOUT`].
pub fn stop(home: &Home) -> Result<DaemonInfo> {
    let info = ping(home)?;
    send(&info, &Request::Shutdown, Duration::from_secs(10))?;
    let deadline = Instant::now() + STOP_TIMEOUT;
    while home.daemon_file().exists() || ping(home).is_ok() {
        if Instant::now() > deadline {
            if ping(home).is_err() {
                // It no longer answers but left daemon.json behind: it is gone.
                let _ = std::fs::remove_file(home.daemon_file());
                break;
            }
            return Err(FwError::new(
                ErrorCode::Timeout,
                "the engine did not stop in time",
            ));
        }
        std::thread::sleep(Duration::from_millis(100));
    }
    Ok(info)
}
