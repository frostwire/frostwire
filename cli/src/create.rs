// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw create-torrent`: makes a `.torrent` (and its magnet link) from a file or a folder.
//!
//! By default the torrent is a hybrid (v1 and v2 hashes, readable by every client) and lists
//! FrostWire's default trackers, the same as FrostWire for Desktop.
//!
//! ```
//! let dir = std::env::temp_dir().join(format!("fw-doc-create-{}", std::process::id()));
//! std::fs::create_dir_all(&dir).unwrap();
//! let file = dir.join("hello.txt");
//! std::fs::write(&file, vec![7u8; 50_000]).unwrap();
//! let opts = frostwire::create::CreateOptions::default();
//! let made = frostwire::create::create(&file, &opts).unwrap();
//! assert_eq!(made.info.name, "hello.txt");
//! assert!(made.info.magnet.starts_with("magnet:?"));
//! std::fs::remove_dir_all(dir).unwrap();
//! ```

use crate::error::{FwError, Result};
use rlibtorrent::{CreateFlags, CreateTorrent, TorrentInfo};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

/// FrostWire's default trackers (`DefaultTrackers.ANNOUNCE_URLS` in FrostWire for Desktop).
pub const DEFAULT_TRACKERS: [&str; 20] = [
    "udp://open.stealth.si:80/announce",
    "udp://tracker.torrent.eu.org:451/announce",
    "udp://open.demonii.com:1337/announce",
    "udp://tracker.opentrackr.org:1337/announce",
    "udp://open.tracker.cl:1337/announce",
    "udp://exodus.desync.com:6969/announce",
    "udp://explodie.org:6969/announce",
    "udp://tracker.qu.ax:6969/announce",
    "udp://tracker.wildkat.net:6969/announce",
    "udp://tracker.dler.org:6969/announce",
    "udp://tracker2.dler.org:80/announce",
    "udp://tracker.corpscorp.online:80/announce",
    "udp://tracker.bittor.pw:1337/announce",
    "udp://tracker.auctor.tv:6969/announce",
    "udp://tracker.theoks.net:6969/announce",
    "udp://tracker.peerfect.org:6969/announce",
    "udp://tracker-udp.gbitt.info:80/announce",
    "udp://tracker.gmi.gd:6969/announce",
    "udp://tr4ck3r.duckdns.org:6969/announce",
    "udp://tracker.ducks.party:1984/announce",
];

/// Which metadata versions the torrent carries.
///
/// ```
/// assert_eq!(serde_json::to_string(&frostwire::create::Format::Hybrid).unwrap(), "\"hybrid\"");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Format {
    /// v1 and v2 (default): every client can use it.
    #[default]
    Hybrid,
    /// v1 only (SHA-1), for old clients.
    V1,
    /// v2 only (BEP 52, SHA-256).
    V2,
}

/// The choices of `fw create-torrent`.
///
/// ```
/// let o = frostwire::create::CreateOptions::default();
/// assert!(o.default_trackers);
/// assert_eq!(o.format, frostwire::create::Format::Hybrid);
/// ```
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct CreateOptions {
    /// Where to write the `.torrent` (`<name>.torrent` in `~/Downloads/Torrents` when `None`).
    pub output: Option<PathBuf>,
    /// Extra tracker URLs, before the defaults.
    pub trackers: Vec<String>,
    /// Whether to add [`DEFAULT_TRACKERS`].
    pub default_trackers: bool,
    /// Web seed URLs (BEP 19).
    pub web_seeds: Vec<String>,
    /// A comment.
    pub comment: Option<String>,
    /// A private torrent (no DHT, PEX or LSD).
    pub private: bool,
    /// Piece size in bytes (0 lets libtorrent choose).
    pub piece_size: u32,
    /// Metadata versions.
    pub format: Format,
}

impl Default for CreateOptions {
    fn default() -> Self {
        CreateOptions {
            output: None,
            trackers: Vec::new(),
            default_trackers: true,
            web_seeds: Vec::new(),
            comment: None,
            private: false,
            piece_size: 0,
            format: Format::Hybrid,
        }
    }
}

/// What a `.torrent` holds, as `fw create-torrent` and `fw torrent-info` report it.
///
/// ```
/// let i = frostwire::create::TorrentSummary::example();
/// assert_eq!(i.files, 1);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct TorrentSummary {
    /// The torrent's name.
    pub name: String,
    /// The id (info hash, lower-case hex: v1 when present, else v2).
    pub id: String,
    /// The v1 info hash, when present.
    pub info_hash_v1: Option<String>,
    /// The v2 info hash, when present.
    pub info_hash_v2: Option<String>,
    /// The magnet link.
    pub magnet: String,
    /// Total size in bytes.
    pub total_bytes: u64,
    /// Number of files.
    pub files: u32,
    /// Number of pieces.
    pub pieces: u32,
    /// Piece size in bytes.
    pub piece_size: u32,
    /// Tracker URLs.
    pub trackers: Vec<String>,
}

impl TorrentSummary {
    /// A filled-in summary for documentation and tests.
    ///
    /// ```
    /// assert_eq!(frostwire::create::TorrentSummary::example().name, "example");
    /// ```
    #[must_use]
    pub fn example() -> Self {
        TorrentSummary {
            name: "example".into(),
            id: "c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            info_hash_v1: Some("c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into()),
            info_hash_v2: None,
            magnet: "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            total_bytes: 1,
            files: 1,
            pieces: 1,
            piece_size: 16384,
            trackers: vec![],
        }
    }

    /// Summarizes a parsed torrent.
    #[must_use]
    pub fn of(info: &TorrentInfo) -> Self {
        let hash = info.info_hash();
        TorrentSummary {
            name: info.name(),
            id: hash.to_hex(),
            info_hash_v1: hash.v1().map(|h| crate::magnet::hex(h)),
            info_hash_v2: hash.v2().map(|h| crate::magnet::hex(h)),
            magnet: info.make_magnet_uri(),
            total_bytes: u64::try_from(info.total_size()).unwrap_or(0),
            files: u32::try_from(info.num_files()).unwrap_or(0),
            pieces: u32::try_from(info.num_pieces()).unwrap_or(0),
            piece_size: u32::try_from(info.piece_length()).unwrap_or(0),
            trackers: info.trackers().into_iter().map(|t| t.url).collect(),
        }
    }
}

/// Reads and summarizes a `.torrent` file (`fw torrent-info`).
///
/// # Errors
/// [`crate::error::ErrorCode::NotFound`]/`Io` when it cannot be read,
/// [`crate::error::ErrorCode::InvalidInput`] when it is not a torrent.
///
/// ```
/// assert!(frostwire::create::read_torrent(std::path::Path::new("/no/such.torrent")).is_err());
/// ```
pub fn read_torrent(path: &Path) -> Result<TorrentSummary> {
    let bytes =
        std::fs::read(path).map_err(|e| FwError::io(&format!("reading {}", path.display()), &e))?;
    let info = TorrentInfo::from_bytes(&bytes).map_err(|e| {
        FwError::invalid(format!(
            "{} is not a valid .torrent file: {e}",
            path.display()
        ))
    })?;
    Ok(TorrentSummary::of(&info))
}

/// The result of [`create`].
///
/// ```
/// let c = frostwire::create::Created { torrent_file: "/tmp/a.torrent".into(), info: frostwire::create::TorrentSummary::example() };
/// assert!(c.torrent_file.ends_with("a.torrent"));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Created {
    /// Where the `.torrent` was written.
    pub torrent_file: PathBuf,
    /// What it holds.
    pub info: TorrentSummary,
}

/// Hashes `path` (a file or a folder) and writes its `.torrent`.
///
/// # Errors
/// [`crate::error::ErrorCode::NotFound`] when `path` does not exist,
/// [`crate::error::ErrorCode::InvalidInput`] for a bad piece size or an empty folder,
/// [`crate::error::ErrorCode::Io`] when the `.torrent` cannot be written.
pub fn create(path: &Path, opts: &CreateOptions) -> Result<Created> {
    if !path.exists() {
        return Err(FwError::new(
            crate::error::ErrorCode::NotFound,
            format!("{} does not exist", path.display()),
        ));
    }
    let path = crate::settings::absolute(path.to_path_buf());
    if opts.piece_size != 0 && (opts.piece_size < 16 * 1024 || !opts.piece_size.is_power_of_two()) {
        return Err(
            FwError::invalid(format!("{} is not a valid piece size", opts.piece_size))
                .with_hint("use a power of two of at least 16 KiB (16384, 32768, ... 16777216)"),
        );
    }
    let mut builder = CreateTorrent::new()
        .creator(&format!("FrostWire CLI {}", env!("CARGO_PKG_VERSION")))
        .private(opts.private);
    if opts.piece_size != 0 {
        builder = builder.piece_size(i32::try_from(opts.piece_size).unwrap_or(0));
    }
    builder = match opts.format {
        Format::Hybrid => builder,
        Format::V1 => builder.flags(CreateFlags::V1_ONLY),
        Format::V2 => builder.flags(CreateFlags::V2_ONLY),
    };
    let mut seen = Vec::new();
    let defaults = if opts.default_trackers && !opts.private {
        DEFAULT_TRACKERS.as_slice()
    } else {
        &[]
    };
    for t in opts
        .trackers
        .iter()
        .map(String::as_str)
        .chain(defaults.iter().copied())
    {
        if !seen.contains(&t) {
            builder = builder.tracker(t);
            seen.push(t);
        }
    }
    for w in &opts.web_seeds {
        builder = builder.web_seed(w);
    }
    if let Some(c) = &opts.comment {
        builder = builder.comment(c);
    }
    let bytes = builder.build(&path).map_err(|e| {
        FwError::invalid(format!(
            "could not create a torrent of {}: {e}",
            path.display()
        ))
    })?;
    let info = TorrentInfo::from_bytes(&bytes)?;
    let summary = TorrentSummary::of(&info);
    let output = if let Some(output) = &opts.output {
        output.clone()
    } else {
        let dir = crate::paths::torrents_dir();
        std::fs::create_dir_all(&dir)
            .map_err(|e| FwError::io(&format!("creating {}", dir.display()), &e))?;
        dir.join(format!("{}.torrent", summary.name))
    };
    let output = crate::settings::absolute(output);
    std::fs::write(&output, &bytes)
        .map_err(|e| FwError::io(&format!("writing {}", output.display()), &e))?;
    Ok(Created {
        torrent_file: output,
        info: summary,
    })
}
