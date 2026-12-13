// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Magnet links: parsing (BEP 9, BEP 53 `btmh`, `x.pe` peers), building and info hashes.
//!
//! This parser is pure Rust and never fails with a panic: magnet links come from search results
//! and from agents, so they are untrusted (`fuzz/fuzz_targets/magnet.rs` fuzzes it). The engine
//! itself is handed the original text; this module validates it, shows what is inside
//! (`fw magnet parse`) and builds new links (`fw magnet make`).
//!
//! ```
//! use frostwire::magnet::Magnet;
//! let m = Magnet::parse("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Hello%20World&tr=udp%3A%2F%2Ft.example%3A80").unwrap();
//! assert_eq!(m.info_hash_v1.as_deref(), Some("c12fe1c06bba254a9dc9f519b335aa7c1367a88a"));
//! assert_eq!(m.name.as_deref(), Some("Hello World"));
//! assert_eq!(m.trackers, vec!["udp://t.example:80"]);
//! ```

use crate::error::{FwError, Result};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// The longest magnet link accepted (bytes); longer input is refused before parsing.
pub const MAX_MAGNET_LEN: usize = 64 * 1024;

/// What a magnet link holds.
///
/// ```
/// use frostwire::magnet::Magnet;
/// let m = Magnet::parse("magnet:?xt=urn:btih:YNCKHTQCWBTRNJIV4WNAE52SJUQCZO5C").unwrap();
/// assert_eq!(m.info_hash_v1.as_deref(), Some("c344a3ce02b06716a515e59a0277524d202cbba2"));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize, JsonSchema)]
pub struct Magnet {
    /// The v1 (SHA-1) info hash, 40 lower-case hex digits.
    pub info_hash_v1: Option<String>,
    /// The v2 (SHA-256) info hash, 64 lower-case hex digits (BEP 52 `urn:btmh:1220...`).
    pub info_hash_v2: Option<String>,
    /// The display name (`dn`).
    pub name: Option<String>,
    /// Tracker URLs (`tr`), in order, without duplicates.
    pub trackers: Vec<String>,
    /// Web seeds (`ws`).
    pub web_seeds: Vec<String>,
    /// Peer addresses (`x.pe`, `host:port`).
    pub peers: Vec<String>,
    /// The exact length in bytes (`xl`), when given.
    pub size: Option<u64>,
}

fn bad(text: &str, why: &str) -> FwError {
    let shown: String = text.chars().take(80).collect();
    FwError::invalid(format!("`{shown}` is not a valid magnet link: {why}"))
        .with_hint("a magnet link looks like magnet:?xt=urn:btih:<40 hex digits>")
}

impl Magnet {
    /// Parses a magnet link.
    ///
    /// # Errors
    /// [`crate::error::ErrorCode::InvalidInput`] when it does not start with `magnet:?`, is
    /// too long, or carries no valid `xt` info hash.
    ///
    /// ```
    /// use frostwire::magnet::Magnet;
    /// assert!(Magnet::parse("http://example.com").is_err());
    /// assert!(Magnet::parse("magnet:?dn=nothing").is_err());
    /// ```
    pub fn parse(text: &str) -> Result<Self> {
        let text = text.trim();
        if text.len() > MAX_MAGNET_LEN {
            return Err(bad(text, "it is too long"));
        }
        let rest = text
            .get(..8)
            .filter(|p| p.eq_ignore_ascii_case("magnet:?"))
            .and_then(|_| text.get(8..))
            .ok_or_else(|| bad(text, "it does not start with magnet:?"))?;
        let mut m = Magnet::default();
        for pair in rest.split('&').filter(|p| !p.is_empty()) {
            let (key, value) = pair.split_once('=').unwrap_or((pair, ""));
            let value = percent_decode(value);
            // Keys may be numbered (xt.1, tr.2) as BEP 9 allows.
            let base = key.split('.').next().unwrap_or(key).to_ascii_lowercase();
            match base.as_str() {
                "xt" => m.read_exact_topic(&value),
                "dn" if m.name.is_none() && !value.is_empty() => m.name = Some(value),
                "tr" if !value.is_empty() && !m.trackers.contains(&value) => m.trackers.push(value),
                "ws" if !value.is_empty() && !m.web_seeds.contains(&value) => {
                    m.web_seeds.push(value);
                }
                "x" if key.eq_ignore_ascii_case("x.pe")
                    && !value.is_empty()
                    && !m.peers.contains(&value) =>
                {
                    m.peers.push(value);
                }
                "xl" => m.size = value.parse().ok(),
                _ => {}
            }
        }
        if m.info_hash_v1.is_none() && m.info_hash_v2.is_none() {
            return Err(bad(text, "it has no info hash (xt=urn:btih:...)"));
        }
        Ok(m)
    }

    fn read_exact_topic(&mut self, value: &str) {
        let lower = value.to_ascii_lowercase();
        if let Some(hash) = lower.strip_prefix("urn:btih:") {
            if self.info_hash_v1.is_none() {
                self.info_hash_v1 = parse_info_hash(hash).filter(|h| h.len() == 40);
            }
        } else if let Some(multihash) = lower.strip_prefix("urn:btmh:") {
            // A SHA-256 multihash: 0x12 (sha2-256), 0x20 (32 bytes), then the digest.
            if self.info_hash_v2.is_none()
                && multihash.len() == 68
                && multihash.starts_with("1220")
                && multihash[4..].bytes().all(|b| b.is_ascii_hexdigit())
            {
                self.info_hash_v2 = Some(multihash[4..].to_string());
            }
        }
    }

    /// The link's canonical id: the v1 hash when there is one, else the v2 hash.
    ///
    /// ```
    /// use frostwire::magnet::Magnet;
    /// let m = Magnet::parse("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a").unwrap();
    /// assert_eq!(m.id(), "c12fe1c06bba254a9dc9f519b335aa7c1367a88a");
    /// ```
    #[must_use]
    pub fn id(&self) -> &str {
        self.info_hash_v1
            .as_deref()
            .or(self.info_hash_v2.as_deref())
            .unwrap_or_default()
    }

    /// Builds the link text back (hash, name, trackers, web seeds, peers, size).
    ///
    /// ```
    /// use frostwire::magnet::Magnet;
    /// let text = "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=a%20b&tr=udp%3A%2F%2Ft%3A1";
    /// let m = Magnet::parse(text).unwrap();
    /// assert_eq!(m.to_uri(), text);
    /// assert_eq!(Magnet::parse(&m.to_uri()).unwrap(), m);
    /// ```
    #[must_use]
    pub fn to_uri(&self) -> String {
        let mut parts = Vec::new();
        if let Some(h) = &self.info_hash_v1 {
            parts.push(format!("xt=urn:btih:{h}"));
        }
        if let Some(h) = &self.info_hash_v2 {
            parts.push(format!("xt=urn:btmh:1220{h}"));
        }
        if let Some(n) = &self.name {
            parts.push(format!("dn={}", percent_encode(n)));
        }
        if let Some(size) = self.size {
            parts.push(format!("xl={size}"));
        }
        parts.extend(
            self.trackers
                .iter()
                .map(|t| format!("tr={}", percent_encode(t))),
        );
        parts.extend(
            self.web_seeds
                .iter()
                .map(|w| format!("ws={}", percent_encode(w))),
        );
        parts.extend(
            self.peers
                .iter()
                .map(|p| format!("x.pe={}", percent_encode(p))),
        );
        format!("magnet:?{}", parts.join("&"))
    }
}

/// Reads an info hash typed or pasted by a person: 40 hex digits (v1), 32 base32 characters
/// (v1, as old magnet links carry it) or 64 hex digits (v2). Returns lower-case hex.
///
/// ```
/// use frostwire::magnet::parse_info_hash;
/// assert_eq!(parse_info_hash("C12FE1C06BBA254A9DC9F519B335AA7C1367A88A").as_deref(),
///            Some("c12fe1c06bba254a9dc9f519b335aa7c1367a88a"));
/// assert_eq!(parse_info_hash("YNCKHTQCWBTRNJIV4WNAE52SJUQCZO5C").as_deref(),
///            Some("c344a3ce02b06716a515e59a0277524d202cbba2"));
/// assert!(parse_info_hash("xyz").is_none());
/// ```
#[must_use]
pub fn parse_info_hash(text: &str) -> Option<String> {
    let t = text.trim();
    if (t.len() == 40 || t.len() == 64) && t.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Some(t.to_ascii_lowercase());
    }
    if t.len() == 32 {
        return base32_decode(t).map(|bytes| hex(&bytes));
    }
    None
}

/// Lower-case hex of bytes.
///
/// ```
/// assert_eq!(frostwire::magnet::hex(&[0, 255, 16]), "00ff10");
/// ```
#[must_use]
pub fn hex(bytes: &[u8]) -> String {
    use std::fmt::Write;
    let mut s = String::with_capacity(bytes.len() * 2);
    for b in bytes {
        let _ = write!(s, "{b:02x}");
    }
    s
}

/// Decodes RFC 4648 base32 (upper or lower case, no padding) of a whole number of bytes.
///
/// ```
/// assert_eq!(frostwire::magnet::base32_decode("MZXW6YTB").unwrap(), b"fooba");
/// assert!(frostwire::magnet::base32_decode("1").is_none());
/// ```
#[must_use]
pub fn base32_decode(text: &str) -> Option<Vec<u8>> {
    let mut out = Vec::with_capacity(text.len() * 5 / 8);
    let mut buffer: u64 = 0;
    let mut bits = 0u32;
    for c in text.bytes() {
        let v = match c {
            b'A'..=b'Z' => c - b'A',
            b'a'..=b'z' => c - b'a',
            b'2'..=b'7' => c - b'2' + 26,
            _ => return None,
        };
        buffer = (buffer << 5) | u64::from(v);
        bits += 5;
        if bits >= 8 {
            bits -= 8;
            out.push(u8::try_from((buffer >> bits) & 0xff).ok()?);
        }
    }
    if bits >= 5 {
        return None;
    }
    Some(out)
}

/// Percent-decodes a URI component (`+` is a space), keeping invalid escapes as they are and
/// replacing invalid UTF-8.
///
/// ```
/// assert_eq!(frostwire::magnet::percent_decode("a%20b+c%zz"), "a b c%zz");
/// ```
#[must_use]
pub fn percent_decode(text: &str) -> String {
    let bytes = text.as_bytes();
    let mut out = Vec::with_capacity(bytes.len());
    let mut i = 0;
    while i < bytes.len() {
        match bytes[i] {
            b'%' if i + 2 < bytes.len() => {
                let decoded = std::str::from_utf8(&bytes[i + 1..i + 3])
                    .ok()
                    .and_then(|h| u8::from_str_radix(h, 16).ok());
                if let Some(b) = decoded {
                    out.push(b);
                    i += 3;
                } else {
                    out.push(b'%');
                    i += 1;
                }
            }
            b'+' => {
                out.push(b' ');
                i += 1;
            }
            b => {
                out.push(b);
                i += 1;
            }
        }
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Percent-encodes a URI component: everything but unreserved characters (RFC 3986).
///
/// ```
/// assert_eq!(frostwire::magnet::percent_encode("a b/c~"), "a%20b%2Fc~");
/// ```
#[must_use]
pub fn percent_encode(text: &str) -> String {
    use std::fmt::Write;
    let mut s = String::with_capacity(text.len());
    for b in text.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            s.push(char::from(b));
        } else {
            let _ = write!(s, "%{b:02X}");
        }
    }
    s
}
