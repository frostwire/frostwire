// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The I2P tracker fw announces to when an I2P only transfer has none of its own
//! (frostwire/frostwire#1743).
//!
//! The clearnet DHT is closed to such a transfer, so without an I2P tracker it finds nobody.
//! [`FALLBACK`] is a long-running open tracker that i2psnark uses too. fw adds it only to a
//! running I2P only transfer that is not known to be private, and never saves it: libtorrent
//! takes any torrent that it reads with an `.i2p` tracker for an I2P torrent, which would
//! outlive a later `fw network <id> mixed`.
//!
//! ```
//! use frostwire::i2p_tracker::{FALLBACK, is_i2p};
//! assert!(is_i2p(FALLBACK));
//! assert!(is_i2p("http://tracker2.postman.i2p/announce.php"));
//! assert!(!is_i2p("http://tracker.example/x.i2p"));
//! ```

use rlibtorrent::Entry;

/// The announce URL of `opentracker.dg2.i2p`, by its address, so that no address book is needed.
pub const FALLBACK: &str = "http://w7tpbzncbcocrqtwwm3nezhnnsw4ozadvi2hmvzdhrqzfxfum7wa.b32.i2p/a";

/// Whether the host of a tracker URL is an I2P one.
#[must_use]
pub fn is_i2p(url: &str) -> bool {
    let Some((_, rest)) = url.split_once("//") else {
        return false;
    };
    let host = rest.split(['/', '?', '#']).next().unwrap_or_default();
    let host = host.rsplit('@').next().unwrap_or_default();
    let host = host.split(':').next().unwrap_or_default();
    host.to_ascii_lowercase().ends_with(".i2p")
}

/// A magnet link without [`FALLBACK`]; everything else stays byte for byte.
///
/// ```
/// use frostwire::i2p_tracker::{FALLBACK, magnet_without};
/// let tr = frostwire::magnet::percent_encode(FALLBACK);
/// let magnet = format!("magnet:?xt=urn:btih:aa&tr={tr}&tr=udp%3a%2f%2fa%3a1");
/// assert_eq!(magnet_without(&magnet), "magnet:?xt=urn:btih:aa&tr=udp%3a%2f%2fa%3a1");
/// ```
#[must_use]
pub fn magnet_without(magnet: &str) -> String {
    magnet
        .split('&')
        .filter(|p| {
            p.strip_prefix("tr=")
                .is_none_or(|url| crate::magnet::percent_decode(url) != FALLBACK)
        })
        .collect::<Vec<_>>()
        .join("&")
}

/// Resume data or a `.torrent` without [`FALLBACK`], or `None` when it is neither.
/// Every other byte stays as it is, so the info dictionary keeps its hash.
///
/// ```
/// use frostwire::i2p_tracker::{FALLBACK, saved_without};
/// let n = FALLBACK.len();
/// let saved = format!("d1:ai1e8:trackersll3:udpel{n}:{FALLBACK}ee1:zi2ee");
/// let clean = saved_without(saved.as_bytes()).unwrap();
/// assert_eq!(clean, b"d1:ai1e8:trackersll3:udpee1:zi2ee");
/// ```
#[must_use]
pub fn saved_without(data: &[u8]) -> Option<Vec<u8>> {
    let mut rest = data.strip_prefix(b"d")?;
    let mut out = Vec::with_capacity(data.len());
    out.push(b'd');
    while !rest.starts_with(b"e") {
        let (key, key_len) = Entry::decode_prefix(rest).ok()?;
        let (value, value_len) = Entry::decode_prefix(rest.get(key_len..)?).ok()?;
        let end = key_len.checked_add(value_len)?;
        match value {
            Entry::Bytes(url) if key.as_bytes()? == b"announce" && url == FALLBACK.as_bytes() => {}
            Entry::List(tiers) if key.as_bytes()? == b"trackers" => {
                out.extend_from_slice(rest.get(..key_len)?);
                out.extend(
                    Entry::List(tiers.into_iter().filter_map(tier_without).collect()).encode(),
                );
            }
            _ => out.extend_from_slice(rest.get(..end)?),
        }
        rest = rest.get(end..)?;
    }
    out.extend_from_slice(rest);
    Some(out)
}

fn tier_without(tier: Entry) -> Option<Entry> {
    let Entry::List(mut urls) = tier else {
        return Some(tier);
    };
    urls.retain(|u| u.as_str() != Some(FALLBACK));
    (!urls.is_empty()).then_some(Entry::List(urls))
}
