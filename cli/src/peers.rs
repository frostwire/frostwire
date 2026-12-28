// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The peers a transfer is connected to and its trackers (desktop's transfer detail tabs):
//! what `fw peers` and `fw trackers` show, read from libtorrent's `peer_info` answers and
//! announce entries.
//!
//! ```
//! use frostwire::peers::{sources, transport};
//! assert_eq!(sources(1 | 2 | 32), vec!["tracker", "dht", "incoming"]);
//! assert_eq!(transport(1 << 17 | 1 << 19), "utp, encrypted");
//! assert_eq!(transport(0), "tcp");
//! ```

use rlibtorrent::{AnnounceEntry, PeerInfo};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

const SEED: u32 = 1 << 10;
const WEB_SEED: i32 = 1 << 1;
const HTTP_SEED: i32 = 1 << 2;
const I2P_SOCKET: u32 = 1 << 16;
const UTP_SOCKET: u32 = 1 << 17;
const SSL_SOCKET: u32 = 1 << 18;
const RC4_ENCRYPTED: u32 = 1 << 19;
const PLAINTEXT_ENCRYPTED: u32 = 1 << 20;

/// Where libtorrent heard of a peer, by its source flags.
#[must_use]
pub fn sources(flags: u32) -> Vec<&'static str> {
    [
        (1, "tracker"),
        (2, "dht"),
        (4, "pex"),
        (8, "lsd"),
        (16, "resume"),
        (32, "incoming"),
    ]
    .iter()
    .filter(|(bit, _)| flags & bit != 0)
    .map(|(_, name)| *name)
    .collect()
}

/// How a peer is connected: `tcp`, `utp`, `i2p` or `ssl`, and whether it is encrypted.
#[must_use]
pub fn transport(flags: u32) -> String {
    let base = if flags & I2P_SOCKET != 0 {
        "i2p"
    } else if flags & SSL_SOCKET != 0 {
        "ssl"
    } else if flags & UTP_SOCKET != 0 {
        "utp"
    } else {
        "tcp"
    };
    if flags & (RC4_ENCRYPTED | PLAINTEXT_ENCRYPTED) != 0 {
        format!("{base}, encrypted")
    } else {
        base.to_string()
    }
}

/// A connected peer.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct Peer {
    /// `ip:port`, `[ipv6]:port`, or the peer's `.b32.i2p` address.
    pub address: String,
    /// Its software, when it said.
    pub client: String,
    /// How much of the transfer it has, 0 to 1.
    pub progress: f32,
    /// Whether it has everything.
    pub seed: bool,
    /// `bittorrent` or `web seed`.
    pub kind: String,
    /// `tcp`, `utp`, `i2p` or `ssl`, and `, encrypted` when it is.
    pub transport: String,
    /// Where it was found: tracker, dht, pex, lsd, resume, incoming.
    pub sources: Vec<String>,
    /// Download speed from it, bytes/s.
    pub download_rate: u64,
    /// Upload speed to it, bytes/s.
    pub upload_rate: u64,
    /// Bytes downloaded from it.
    pub downloaded_bytes: u64,
    /// Bytes uploaded to it.
    pub uploaded_bytes: u64,
}

impl Peer {
    /// The view of libtorrent's `peer_info`.
    #[must_use]
    pub fn from_info(p: &PeerInfo) -> Self {
        let address = p.i2p_address().unwrap_or_else(|| {
            if p.ip.contains(':') {
                format!("[{}]:{}", p.ip, p.port)
            } else {
                format!("{}:{}", p.ip, p.port)
            }
        });
        let flags = p.flags;
        Peer {
            address,
            client: p
                .client
                .chars()
                .filter(|c| !c.is_control())
                .take(64)
                .collect(),
            progress: p.progress.clamp(0.0, 1.0),
            seed: flags & SEED != 0 || p.progress >= 1.0,
            // libtorrent 2's connection_type_t is a bit: 1 BitTorrent, 2 web seed, 4 HTTP seed.
            kind: if p.connection_type & (WEB_SEED | HTTP_SEED) != 0 {
                "web seed".into()
            } else {
                "bittorrent".into()
            },
            transport: transport(flags),
            sources: sources(p.source).into_iter().map(String::from).collect(),
            download_rate: u64::try_from(p.payload_down_speed).unwrap_or(0),
            upload_rate: u64::try_from(p.payload_up_speed).unwrap_or(0),
            downloaded_bytes: u64::try_from(p.total_download).unwrap_or(0),
            uploaded_bytes: u64::try_from(p.total_upload).unwrap_or(0),
        }
    }
}

/// What `fw peers` reports.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct PeersReport {
    /// The transfer's id.
    pub id: String,
    /// Its name.
    pub name: String,
    /// Its connected peers, fastest first.
    pub peers: Vec<Peer>,
}

/// A tracker and how its announces go.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent facts reported as JSON"
)]
pub struct TrackerState {
    /// The announce URL.
    pub url: String,
    /// Its tier: lower tiers are tried first.
    pub tier: u8,
    /// Whether fw added it by itself, to an I2P only transfer that has no I2P tracker of its
    /// own.
    #[serde(default)]
    pub fallback: bool,
    /// Whether its last announce worked.
    pub working: bool,
    /// Whether it ever answered.
    pub verified: bool,
    /// Whether an announce is going on.
    pub updating: bool,
    /// Announces that failed in a row.
    pub fails: u8,
    /// Its last message or error, when any.
    pub message: String,
    /// Seeds it reported (-1 unknown).
    pub seeds: i32,
    /// Peers still downloading it reported (-1 unknown).
    pub peers: i32,
    /// Seconds to its next announce, when known.
    pub next_announce: Option<i64>,
}

impl TrackerState {
    /// The view of libtorrent's announce entry.
    #[must_use]
    pub fn from_entry(e: &AnnounceEntry) -> Self {
        let hashes: Vec<_> = e.endpoints.iter().flat_map(|p| [&p.v1, &p.v2]).collect();
        let message = hashes
            .iter()
            .map(|h| h.message.as_str())
            .find(|m| !m.is_empty())
            .unwrap_or_default()
            .chars()
            .filter(|c| !c.is_control())
            .take(200)
            .collect();
        let any = |f: fn(&&rlibtorrent::AnnounceInfohash) -> bool| hashes.iter().any(f);
        let complete = hashes.iter().map(|h| h.scrape_complete).max().unwrap_or(-1);
        let incomplete = hashes
            .iter()
            .map(|h| h.scrape_incomplete)
            .max()
            .unwrap_or(-1);
        TrackerState {
            url: e.url.clone(),
            tier: e.tier,
            fallback: false,
            working: any(|h| h.is_working),
            verified: e.verified,
            updating: any(|h| h.updating),
            fails: hashes.iter().map(|h| h.fails).max().unwrap_or(0),
            message,
            seeds: complete,
            peers: incomplete,
            next_announce: hashes.iter().filter_map(|h| h.next_announce).min(),
        }
    }
}

/// What `fw trackers` reports.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct TrackersReport {
    /// The transfer's id.
    pub id: String,
    /// Its name.
    pub name: String,
    /// Its trackers, by tier.
    pub trackers: Vec<TrackerState>,
    /// Its web seeds.
    pub web_seeds: Vec<String>,
}

/// Whether `url` can be a tracker: `http`, `https` or `udp` with a host.
///
/// ```
/// use frostwire::peers::valid_tracker;
/// assert!(valid_tracker("udp://tracker.example:1337/announce"));
/// assert!(valid_tracker("https://t.example/announce"));
/// assert!(!valid_tracker("ftp://t.example/"));
/// assert!(!valid_tracker("udp://"));
/// ```
#[must_use]
pub fn valid_tracker(url: &str) -> bool {
    let lower = url.to_ascii_lowercase();
    ["http://", "https://", "udp://"].iter().any(|s| {
        lower
            .strip_prefix(s)
            .is_some_and(|rest| !rest.is_empty() && !rest.starts_with('/'))
    }) && url.len() <= 2048
        && !url.chars().any(|c| c.is_whitespace() || c.is_control())
}
