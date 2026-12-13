// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! What `fw download` was given: a magnet link, a bare info hash, a `.torrent` URL or file, or
//! a peer address. Pure functions over untrusted text (fuzzed by `fuzz/fuzz_targets/input.rs`).
//!
//! ```
//! use frostwire::input::{DownloadSource, classify};
//! assert!(matches!(classify("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a").unwrap(),
//!                  DownloadSource::Magnet(_)));
//! assert!(matches!(classify("https://example.com/file.torrent").unwrap(), DownloadSource::Url(_)));
//! assert!(matches!(classify("c12fe1c06bba254a9dc9f519b335aa7c1367a88a").unwrap(),
//!                  DownloadSource::Magnet(_)));
//! ```

use crate::error::{FwError, Result};
use crate::magnet::{Magnet, parse_info_hash};
use std::path::PathBuf;

/// A classified download source.
///
/// ```
/// use frostwire::input::DownloadSource;
/// let s = DownloadSource::File("/tmp/a.torrent".into());
/// assert_eq!(s.kind(), "torrent_file");
/// ```
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DownloadSource {
    /// A magnet link (bare info hashes become one), already validated.
    Magnet(String),
    /// An `http://` or `https://` URL of a `.torrent` file.
    Url(String),
    /// A `.torrent` file on disk.
    File(PathBuf),
}

impl DownloadSource {
    /// `magnet`, `url` or `torrent_file`.
    ///
    /// ```
    /// use frostwire::input::DownloadSource;
    /// assert_eq!(DownloadSource::Url("https://x/y".into()).kind(), "url");
    /// ```
    #[must_use]
    pub fn kind(&self) -> &'static str {
        match self {
            DownloadSource::Magnet(_) => "magnet",
            DownloadSource::Url(_) => "url",
            DownloadSource::File(_) => "torrent_file",
        }
    }
}

/// Classifies the argument of `fw download`.
///
/// Order: a magnet link; an `http(s)://` URL; a bare info hash (40/64 hex or 32 base32, which
/// becomes a magnet link); otherwise a path to a `.torrent` file (it must exist).
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for an invalid magnet link or an empty argument,
/// [`crate::error::ErrorCode::NotFound`] when the path does not exist.
///
/// ```
/// use frostwire::input::classify;
/// assert!(classify("").is_err());
/// assert!(classify("magnet:?dn=broken").is_err());
/// assert!(classify("/definitely/not/here.torrent").is_err());
/// ```
pub fn classify(text: &str) -> Result<DownloadSource> {
    let t = text.trim();
    if t.is_empty() {
        return Err(FwError::invalid("nothing to download")
            .with_hint("give a magnet link, an info hash, a .torrent URL or a .torrent file"));
    }
    if t.get(..7)
        .is_some_and(|p| p.eq_ignore_ascii_case("magnet:"))
    {
        Magnet::parse(t)?;
        return Ok(DownloadSource::Magnet(t.to_string()));
    }
    let lower = t.get(..8).unwrap_or(t).to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        return Ok(DownloadSource::Url(t.to_string()));
    }
    if let Some(hash) = parse_info_hash(t) {
        let m = if hash.len() == 40 {
            Magnet {
                info_hash_v1: Some(hash),
                ..Magnet::default()
            }
        } else {
            Magnet {
                info_hash_v2: Some(hash),
                ..Magnet::default()
            }
        };
        return Ok(DownloadSource::Magnet(m.to_uri()));
    }
    let path = PathBuf::from(t);
    if path.is_file() {
        return Ok(DownloadSource::File(crate::settings::absolute(path)));
    }
    Err(FwError::new(
        crate::error::ErrorCode::NotFound,
        format!("`{t}` is not a magnet link, an info hash, a URL or an existing file"),
    )
    .with_hint("check the path, or quote the magnet link so the shell keeps the `&`s"))
}

/// Parses a peer address `host:port` or `[v6]:port`.
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] when there is no host or the port is not 1-65535.
///
/// ```
/// use frostwire::input::parse_peer;
/// assert_eq!(parse_peer("127.0.0.1:6881").unwrap(), ("127.0.0.1".to_string(), 6881));
/// assert_eq!(parse_peer("[::1]:80").unwrap(), ("::1".to_string(), 80));
/// assert!(parse_peer("nohost").is_err());
/// assert!(parse_peer("h:0").is_err());
/// ```
pub fn parse_peer(text: &str) -> Result<(String, u16)> {
    let t = text.trim();
    let bad = || {
        FwError::invalid(format!("`{t}` is not a peer address"))
            .with_hint("use host:port, for example 127.0.0.1:6881 or [::1]:6881")
    };
    let (host, port) = t.rsplit_once(':').ok_or_else(bad)?;
    let host = host
        .strip_prefix('[')
        .and_then(|h| h.strip_suffix(']'))
        .unwrap_or(host);
    let port: u16 = port.parse().map_err(|_| bad())?;
    if host.is_empty() || port == 0 || host.contains(char::is_whitespace) {
        return Err(bad());
    }
    Ok((host.to_string(), port))
}
