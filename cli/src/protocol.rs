// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The local protocol between `fw` commands and the background engine.
//!
//! One TCP connection to `127.0.0.1` per request: the client writes one JSON line
//! ([`Envelope`]: the secret token from `daemon.json` and a [`Request`]), the engine answers
//! one JSON line ([`Reply`]). The token keeps other local users and web pages (which cannot
//! read the private `daemon.json`) from driving the engine. Lines are capped at
//! [`MAX_LINE`] bytes.
//!
//! ```
//! use frostwire::protocol::{Envelope, Request};
//! let line = serde_json::to_string(&Envelope { token: "t".into(), request: Request::Status }).unwrap();
//! assert_eq!(line, r#"{"token":"t","request":{"op":"status"}}"#);
//! ```

use crate::error::FwError;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::PathBuf;

/// The longest request or reply line, in bytes.
pub const MAX_LINE: u64 = 8 * 1024 * 1024;

/// What `daemon.json` holds: how to reach the running engine.
///
/// ```
/// let d = frostwire::protocol::DaemonInfo { pid: 1, port: 2, token: "x".into(), version: "0".into(), started_at: 0, locked: true };
/// assert_eq!(d.port, 2);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct DaemonInfo {
    /// The engine's process id.
    pub pid: u32,
    /// The loopback TCP port it listens on for commands.
    pub port: u16,
    /// The secret every request must carry.
    pub token: String,
    /// The `fw` version of the engine.
    pub version: String,
    /// When it started, Unix seconds.
    pub started_at: u64,
    /// Whether it holds the lock on `engine.lock` while it lives. Up to 0.1.3 none did.
    #[serde(default)]
    pub locked: bool,
}

/// Where the engine finds the torrent of a new transfer.
///
/// ```
/// let s = frostwire::protocol::AddSource::Magnet("magnet:?xt=urn:btih:00".into());
/// assert!(matches!(s, frostwire::protocol::AddSource::Magnet(_)));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum AddSource {
    /// A magnet link.
    Magnet(String),
    /// An absolute path to a `.torrent` file the engine can read.
    TorrentFile(PathBuf),
}

/// A request to the engine.
///
/// ```
/// let r = frostwire::protocol::Request::Pause { id: "c12f".into() };
/// assert_eq!(serde_json::to_string(&r).unwrap(), r#"{"op":"pause","id":"c12f"}"#);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(tag = "op", rename_all = "snake_case")]
pub enum Request {
    /// Local IceBridge command.
    Icebridge {
        /// The authenticated operation.
        action: crate::mesh::Action,
    },
    /// The engine's status ([`crate::engine::EngineStatus`]).
    Status,
    /// Adds a transfer ([`crate::engine::AddResult`]).
    Add {
        /// The torrent.
        source: AddSource,
        /// Where to save it (the `save_dir` setting when absent).
        save_dir: Option<PathBuf>,
        /// Peers to connect to right away (`host:port`).
        #[serde(default)]
        peers: Vec<String>,
        /// Add it paused.
        #[serde(default)]
        paused: bool,
        /// Download only the files matching these patterns (every file when empty).
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        only: Vec<String>,
        /// Download pieces in order.
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        sequential: bool,
        /// The networks it may use (the `i2p.default_network` setting when absent).
        #[serde(default, skip_serializing_if = "Option::is_none")]
        network: Option<crate::network::NetworkMode>,
        /// The transfer's own seeding limits.
        #[serde(default, skip_serializing_if = "crate::seeding::SeedOptions::is_empty")]
        seeding: crate::seeding::SeedOptions,
        /// The person publishes this (`create-torrent --seed`).
        #[serde(default, skip_serializing_if = "std::ops::Not::not")]
        published: bool,
    },
    /// Applies `ip_filter.txt` again (the number of ranges applied).
    ReloadIpFilter,
    /// Pauses every transfer (a list of [`crate::transfer::Transfer`]).
    PauseAll,
    /// Resumes every paused or failed transfer that may run (a list of [`crate::transfer::Transfer`]).
    ResumeAll,
    /// Checks a transfer's files again ([`crate::transfer::Transfer`]).
    Recheck {
        /// The id or a unique prefix.
        id: String,
    },
    /// Announces a transfer to its trackers and the DHT now ([`crate::transfer::Transfer`]).
    Announce {
        /// The id or a unique prefix.
        id: String,
    },
    /// The peers a transfer is connected to ([`crate::peers::PeersReport`]).
    Peers {
        /// The id or a unique prefix.
        id: String,
    },
    /// A transfer's trackers, after adding and removing some
    /// ([`crate::peers::TrackersReport`]).
    Trackers {
        /// The id or a unique prefix.
        id: String,
        /// Announce URLs to add (in a new last tier).
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        add: Vec<String>,
        /// Announce URLs to remove.
        #[serde(default, skip_serializing_if = "Vec::is_empty")]
        remove: Vec<String>,
    },
    /// Sets a transfer's own speed limits ([`crate::transfer::Transfer`]).
    Limit {
        /// The id or a unique prefix.
        id: String,
        /// Download limit, bytes per second (0: none); absent keeps it.
        #[serde(default)]
        download: Option<u64>,
        /// Upload limit, bytes per second (0: none); absent keeps it.
        #[serde(default)]
        upload: Option<u64>,
        /// Changes to its seeding limits.
        #[serde(default, skip_serializing_if = "crate::seeding::SeedOptions::is_empty")]
        seeding: crate::seeding::SeedOptions,
    },
    /// Changes the networks a transfer may use ([`crate::transfer::Transfer`]).
    Network {
        /// The id or a unique prefix.
        id: String,
        /// The networks.
        mode: crate::network::NetworkMode,
    },
    /// Lists the transfers (a list of [`crate::transfer::Transfer`]).
    List,
    /// One transfer by id or prefix ([`crate::transfer::Transfer`]).
    Get {
        /// The id or a unique prefix.
        id: String,
    },
    /// Waits until the transfer's downloaded data is on disk, then returns it like `Get`.
    /// libtorrent reports a transfer finished while its last blocks may still be in the write
    /// cache (on Windows the files then read as zeros), so `--wait` settles before it returns.
    Settle {
        /// The id or a unique prefix.
        id: String,
    },
    /// Pauses a transfer (auto-management off first, so the queue does not resume it).
    Pause {
        /// The id or a unique prefix.
        id: String,
    },
    /// Lifetime accounting and budget status.
    Accounting,
    /// Resumes a transfer (auto-management back on).
    Resume {
        /// The id or a unique prefix.
        id: String,
    },
    /// The files of a transfer ([`crate::files::FilesReport`]).
    Files {
        /// The id or a unique prefix.
        id: String,
    },
    /// Sets the priority of some files ([`crate::files::FilesReport`]).
    Prioritize {
        /// The id or a unique prefix.
        id: String,
        /// The new priority.
        priority: crate::files::Priority,
        /// File indexes (as `fw files` shows them) or patterns.
        files: Vec<String>,
    },
    /// Turns in-order download on or off ([`crate::files::FilesReport`]).
    Sequential {
        /// The id or a unique prefix.
        id: String,
        /// On or off.
        on: bool,
    },
    /// Moves a transfer's files to another folder ([`crate::engine::MoveResult`]).
    Move {
        /// The id or a unique prefix.
        id: String,
        /// The absolute folder to move into.
        dir: std::path::PathBuf,
        /// The most seconds to wait for the move to finish.
        timeout_secs: u64,
    },
    /// Removes a transfer ([`crate::engine::RemoveResult`]).
    Remove {
        /// The id or a unique prefix.
        id: String,
        /// Also delete the downloaded files.
        #[serde(default)]
        delete_files: bool,
        /// Also delete the `.torrent` file it was added from.
        #[serde(default)]
        delete_torrent: bool,
    },
    /// Re-reads `settings.json` and applies it to the running session.
    ReloadSettings,
    /// The built-in I2P router's status ([`crate::router::RouterStatus`]).
    Router,
    /// Saves state and stops the engine.
    Shutdown,
}

/// A request with its token: one line on the wire.
///
/// ```
/// let e: frostwire::protocol::Envelope = serde_json::from_str(r#"{"token":"a","request":{"op":"list"}}"#).unwrap();
/// assert_eq!(e.request, frostwire::protocol::Request::List);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Envelope {
    /// The secret from `daemon.json`.
    pub token: String,
    /// The request.
    pub request: Request,
}

/// The engine's answer: the data of a success, or an error.
///
/// ```
/// let ok = frostwire::protocol::Reply::ok(serde_json::json!({"a": 1}));
/// assert_eq!(serde_json::to_string(&ok).unwrap(), r#"{"ok":true,"data":{"a":1}}"#);
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
#[serde(untagged)]
pub enum Reply {
    /// Success.
    Ok {
        /// Always `true`.
        #[serde(serialize_with = "ser_true", deserialize_with = "de_true")]
        #[schemars(with = "bool")]
        ok: (),
        /// The result.
        data: serde_json::Value,
    },
    /// Failure.
    Err {
        /// Always `false`.
        #[serde(serialize_with = "ser_false", deserialize_with = "de_false")]
        #[schemars(with = "bool")]
        ok: (),
        /// What went wrong.
        error: FwError,
    },
}

#[expect(
    clippy::trivially_copy_pass_by_ref,
    reason = "serde serialize_with passes a reference"
)]
fn ser_true<S: serde::Serializer>(_: &(), s: S) -> Result<S::Ok, S::Error> {
    s.serialize_bool(true)
}

#[expect(
    clippy::trivially_copy_pass_by_ref,
    reason = "serde serialize_with passes a reference"
)]
fn ser_false<S: serde::Serializer>(_: &(), s: S) -> Result<S::Ok, S::Error> {
    s.serialize_bool(false)
}

fn de_true<'de, D: serde::Deserializer<'de>>(d: D) -> Result<(), D::Error> {
    if bool::deserialize(d)? {
        Ok(())
    } else {
        Err(serde::de::Error::custom("expected true"))
    }
}

fn de_false<'de, D: serde::Deserializer<'de>>(d: D) -> Result<(), D::Error> {
    if bool::deserialize(d)? {
        Err(serde::de::Error::custom("expected false"))
    } else {
        Ok(())
    }
}

impl Reply {
    /// A success carrying `data`.
    ///
    /// ```
    /// let r = frostwire::protocol::Reply::ok(serde_json::json!(1));
    /// assert!(matches!(r, frostwire::protocol::Reply::Ok { .. }));
    /// ```
    #[must_use]
    pub fn ok(data: serde_json::Value) -> Self {
        Reply::Ok { ok: (), data }
    }

    /// A failure.
    ///
    /// ```
    /// let r = frostwire::protocol::Reply::err(frostwire::error::FwError::invalid("x"));
    /// assert!(serde_json::to_string(&r).unwrap().starts_with(r#"{"ok":false"#));
    /// ```
    #[must_use]
    pub fn err(error: FwError) -> Self {
        Reply::Err { ok: (), error }
    }

    /// The data, or the error.
    ///
    /// # Errors
    /// The engine's error.
    ///
    /// ```
    /// assert_eq!(frostwire::protocol::Reply::ok(serde_json::json!(2)).into_result().unwrap(), serde_json::json!(2));
    /// ```
    pub fn into_result(self) -> Result<serde_json::Value, FwError> {
        match self {
            Reply::Ok { data, .. } => Ok(data),
            Reply::Err { error, .. } => Err(error),
        }
    }
}
