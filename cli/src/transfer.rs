// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! What `fw transfers` shows about one transfer, and how ids are matched.
//!
//! A transfer's id is its info hash in lower-case hex (the v1 hash for v1 and hybrid torrents,
//! the v2 hash for v2-only ones). Commands accept any unique prefix of at least 4 characters,
//! like git: `fw pause c12f`.
//!
//! ```
//! use frostwire::transfer::{resolve_id, IdMatch};
//! let ids = ["c12fe1c0", "c1ffffff", "abcdef00"];
//! assert_eq!(resolve_id("abcd", ids.iter().copied()), IdMatch::One("abcdef00".into()));
//! assert!(matches!(resolve_id("c1", ids.iter().copied()), IdMatch::TooShort));
//! assert!(matches!(resolve_id("c12f", ids.iter().copied()), IdMatch::One(_)));
//! assert!(matches!(resolve_id("c1ff", ids.iter().copied()), IdMatch::One(_)));
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// The shortest id prefix accepted.
pub const MIN_ID_PREFIX: usize = 4;

/// The state of a transfer, as `fw` names it.
///
/// ```
/// use frostwire::transfer::TransferState;
/// assert_eq!(serde_json::to_string(&TransferState::Metadata).unwrap(), "\"metadata\"");
/// assert!(TransferState::Seeding.is_complete());
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum TransferState {
    /// Checking the files on disk.
    Checking,
    /// Fetching the torrent's metadata from peers (magnet links).
    Metadata,
    /// Downloading.
    Downloading,
    /// Every wanted file is complete (some files were skipped).
    Finished,
    /// Complete and sharing.
    Seeding,
    /// Paused by the user (`fw pause`).
    Paused,
    /// Waiting for its turn in the queue.
    Queued,
    /// Stopped by an error (see `error`).
    Error,
    /// A state this version does not know.
    Unknown,
}

impl TransferState {
    /// Whether all wanted data is on disk.
    ///
    /// ```
    /// assert!(!frostwire::transfer::TransferState::Downloading.is_complete());
    /// ```
    #[must_use]
    pub fn is_complete(self) -> bool {
        matches!(self, TransferState::Finished | TransferState::Seeding)
    }

    /// The word shown to people.
    ///
    /// ```
    /// assert_eq!(frostwire::transfer::TransferState::Queued.label(), "queued");
    /// ```
    #[must_use]
    pub fn label(self) -> &'static str {
        match self {
            TransferState::Checking => "checking",
            TransferState::Metadata => "metadata",
            TransferState::Downloading => "downloading",
            TransferState::Finished => "finished",
            TransferState::Seeding => "seeding",
            TransferState::Paused => "paused",
            TransferState::Queued => "queued",
            TransferState::Error => "error",
            TransferState::Unknown => "unknown",
        }
    }
}

/// Derives the state from libtorrent's state, the paused and auto-managed flags and the error.
///
/// ```
/// use frostwire::transfer::{derive_state, TransferState};
/// use rlibtorrent::TorrentState;
/// assert_eq!(derive_state(TorrentState::Downloading, true, false, ""), TransferState::Paused);
/// assert_eq!(derive_state(TorrentState::Downloading, true, true, ""), TransferState::Queued);
/// assert_eq!(derive_state(TorrentState::Seeding, false, true, ""), TransferState::Seeding);
/// assert_eq!(derive_state(TorrentState::Seeding, false, true, "disk full"), TransferState::Error);
/// ```
#[must_use]
pub fn derive_state(
    state: rlibtorrent::TorrentState,
    paused: bool,
    auto_managed: bool,
    error: &str,
) -> TransferState {
    use rlibtorrent::TorrentState as T;
    if !error.is_empty() {
        return TransferState::Error;
    }
    if paused {
        return if auto_managed {
            TransferState::Queued
        } else {
            TransferState::Paused
        };
    }
    match state {
        T::CheckingFiles | T::CheckingResumeData => TransferState::Checking,
        T::DownloadingMetadata => TransferState::Metadata,
        T::Downloading => TransferState::Downloading,
        T::Finished => TransferState::Finished,
        T::Seeding => TransferState::Seeding,
        _ => TransferState::Unknown,
    }
}

/// One transfer, as every transfer command reports it.
///
/// ```
/// let t = frostwire::transfer::Transfer::example();
/// assert_eq!(t.progress, 0.5);
/// assert_eq!(t.eta_seconds, Some(10));
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct Transfer {
    /// The id (info hash, lower-case hex).
    pub id: String,
    /// The torrent's name (the magnet's `dn` or the hash until the metadata arrives).
    pub name: String,
    /// The state.
    pub state: TransferState,
    /// Progress from 0.0 to 1.0.
    pub progress: f64,
    /// Bytes wanted (0 until the metadata arrives).
    pub total_bytes: u64,
    /// Bytes of the wanted data on disk.
    pub done_bytes: u64,
    /// Download speed, bytes per second.
    pub download_rate: u64,
    /// Upload speed, bytes per second.
    pub upload_rate: u64,
    /// Connected peers (seeds included).
    pub peers: u32,
    /// Connected seeds.
    pub seeds: u32,
    /// Estimated seconds left, when it is downloading.
    pub eta_seconds: Option<u64>,
    /// The folder the files are saved in.
    pub save_path: String,
    /// The magnet link of the transfer.
    pub magnet: String,
    /// The error that stopped it, when there is one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub error: Option<String>,
    /// The networks it may use.
    #[serde(default)]
    pub network: crate::network::NetworkMode,
    /// Its own download limit, bytes per second (0: only the global limit).
    #[serde(default)]
    pub download_limit: u64,
    /// Its own upload limit, bytes per second (0: only the global limit).
    #[serde(default)]
    pub upload_limit: u64,
    /// Why `fw` stopped it from seeding (it is then `paused`), when it did.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub stop_reason: Option<crate::seeding::StopReason>,
    /// What it uploaded, how long it seeded and the limits that apply to it.
    #[serde(default)]
    pub sharing: crate::seeding::Sharing,
}

impl Transfer {
    /// A filled-in transfer for documentation and tests.
    ///
    /// ```
    /// assert_eq!(frostwire::transfer::Transfer::example().state.label(), "downloading");
    /// ```
    #[must_use]
    pub fn example() -> Self {
        Transfer {
            id: "c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            name: "example".into(),
            state: TransferState::Downloading,
            progress: 0.5,
            total_bytes: 2000,
            done_bytes: 1000,
            download_rate: 100,
            upload_rate: 0,
            peers: 3,
            seeds: 1,
            eta_seconds: Some(10),
            save_path: "/tmp".into(),
            magnet: "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            error: None,
            network: crate::network::NetworkMode::Mixed,
            download_limit: 0,
            upload_limit: 0,
            stop_reason: None,
            sharing: crate::seeding::Sharing::default(),
        }
    }

    /// Whether the download is complete: seeding, finished, or complete and then stopped by a
    /// seeding limit.
    ///
    /// ```
    /// use frostwire::seeding::StopReason;
    /// use frostwire::transfer::{Transfer, TransferState};
    /// let mut t = Transfer::example();
    /// assert!(!t.is_complete());
    /// (t.state, t.progress, t.stop_reason) = (TransferState::Paused, 1.0, Some(StopReason::NoSeed));
    /// assert!(t.is_complete());
    /// ```
    #[must_use]
    pub fn is_complete(&self) -> bool {
        self.state.is_complete() || (self.stop_reason.is_some() && self.progress >= 1.0)
    }

    /// The first 8 characters of the id, as the human output shows it.
    ///
    /// ```
    /// assert_eq!(frostwire::transfer::Transfer::example().short_id(), "c12fe1c0");
    /// ```
    #[must_use]
    pub fn short_id(&self) -> &str {
        self.id.get(..8).unwrap_or(&self.id)
    }
}

/// Estimated seconds left: remaining bytes over the download rate, `None` when not moving.
///
/// ```
/// use frostwire::transfer::eta;
/// assert_eq!(eta(1000, 500, 100), Some(5));
/// assert_eq!(eta(1000, 500, 0), None);
/// assert_eq!(eta(1000, 1000, 100), None);
/// ```
#[must_use]
pub fn eta(total: u64, done: u64, rate: u64) -> Option<u64> {
    if rate == 0 || done >= total {
        None
    } else {
        Some((total - done).div_ceil(rate))
    }
}

/// How an id prefix matched the known ids.
///
/// ```
/// let m = frostwire::transfer::IdMatch::None;
/// assert_eq!(m, frostwire::transfer::IdMatch::None);
/// ```
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum IdMatch {
    /// Exactly one id starts with the prefix.
    One(String),
    /// No id starts with the prefix.
    None,
    /// Several ids start with the prefix (they are listed).
    Ambiguous(Vec<String>),
    /// The prefix is shorter than [`MIN_ID_PREFIX`] (and not a whole id).
    TooShort,
}

/// Matches an id or id prefix (case-insensitive) against the known ids.
///
/// ```
/// use frostwire::transfer::{resolve_id, IdMatch};
/// assert_eq!(resolve_id("ABCD", ["abcdef"].into_iter()), IdMatch::One("abcdef".into()));
/// assert_eq!(resolve_id("ffff", ["abcdef"].into_iter()), IdMatch::None);
/// assert!(matches!(resolve_id("abcd", ["abcd01", "abcd02"].into_iter()), IdMatch::Ambiguous(_)));
/// ```
pub fn resolve_id<'a>(prefix: &str, ids: impl Iterator<Item = &'a str>) -> IdMatch {
    let p = prefix.trim().to_ascii_lowercase();
    let ids: Vec<&str> = ids.collect();
    if ids.contains(&p.as_str()) {
        return IdMatch::One(p);
    }
    if p.len() < MIN_ID_PREFIX {
        return IdMatch::TooShort;
    }
    let found: Vec<String> = ids
        .into_iter()
        .filter(|id| id.starts_with(&p))
        .map(str::to_string)
        .collect();
    match found.len() {
        0 => IdMatch::None,
        1 => IdMatch::One(found.into_iter().next().unwrap_or_default()),
        _ => IdMatch::Ambiguous(found),
    }
}
