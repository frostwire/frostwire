// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The IP filter: address ranges BitTorrent never talks to, ported from FrostWire desktop's
//! IP filter (Options > IP Filter and its `IPFilter*` MCP tools).
//!
//! Block lists are read in the formats desktop imports: eMule `.dat`
//! (`first - last , level , description`), P2P / `PeerGuardian` (`description:first-last`), CIDR
//! (`10.0.0.0/8`, `2001:db8::/32`), a plain range (`first-last`) and a single address. Leading
//! zeros in IPv4 parts (`001.002.003.004`, common in `.dat` files) are accepted. Lists may be
//! gzip-compressed. Lines are untrusted input (fuzzed by `fuzz/fuzz_targets/ipfilter.rs`).
//!
//! The ranges are kept in `ip_filter.txt` in the FrostWire home, one
//! `first<TAB>last<TAB>description` a line; the engine applies them when it starts and when
//! they change.
//!
//! ```
//! use frostwire::ipfilter::parse_line;
//! let r = parse_line("Some ISP:1.2.3.0-1.2.3.255").unwrap();
//! assert_eq!((r.first.to_string(), r.last.to_string()), ("1.2.3.0".into(), "1.2.3.255".into()));
//! assert_eq!(r.description, "Some ISP");
//! let cidr = parse_line("10.0.0.0/8").unwrap();
//! assert_eq!(cidr.last.to_string(), "10.255.255.255");
//! assert!(parse_line("# a comment").is_none());
//! ```

use crate::error::{FwError, Result};
use crate::paths::{Home, write_atomic};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::net::{IpAddr, Ipv4Addr, Ipv6Addr};

/// The most ranges kept (a full public block list has about 400 000).
pub const MAX_RANGES: usize = 2_000_000;

/// The largest block list read, in bytes (after decompression).
pub const MAX_LIST_BYTES: u64 = 256 * 1024 * 1024;

/// The longest description kept, in characters.
pub const MAX_DESCRIPTION_CHARS: usize = 200;

/// One blocked range, both ends included.
#[derive(Debug, Clone, PartialEq, Eq, Hash, Serialize, Deserialize, JsonSchema)]
pub struct IpRange {
    /// The first address.
    #[schemars(with = "String")]
    pub first: IpAddr,
    /// The last address (same IP version, not below `first`).
    #[schemars(with = "String")]
    pub last: IpAddr,
    /// What it is (the list's description), possibly empty.
    pub description: String,
}

impl IpRange {
    /// A range from two ends; `None` when they are of different IP versions or reversed.
    ///
    /// ```
    /// use frostwire::ipfilter::IpRange;
    /// let a = "1.2.3.4".parse().unwrap();
    /// let b = "1.2.3.9".parse().unwrap();
    /// assert!(IpRange::new(a, b, "").is_some());
    /// assert!(IpRange::new(b, a, "").is_none());
    /// assert!(IpRange::new(a, "::1".parse().unwrap(), "").is_none());
    /// ```
    #[must_use]
    pub fn new(first: IpAddr, last: IpAddr, description: &str) -> Option<Self> {
        if first.is_ipv4() != last.is_ipv4() || first > last {
            return None;
        }
        Some(IpRange {
            first,
            last,
            description: clean(description),
        })
    }

    /// Whether `address` is in the range.
    ///
    /// ```
    /// let r = frostwire::ipfilter::parse_line("1.2.3.0/24").unwrap();
    /// assert!(r.contains("1.2.3.77".parse().unwrap()));
    /// assert!(!r.contains("1.2.4.0".parse().unwrap()));
    /// assert!(!r.contains("::1".parse().unwrap()));
    /// ```
    #[must_use]
    pub fn contains(&self, address: IpAddr) -> bool {
        address.is_ipv4() == self.first.is_ipv4() && self.first <= address && address <= self.last
    }

    /// The line kept in `ip_filter.txt`.
    #[must_use]
    pub fn to_line(&self) -> String {
        format!("{}\t{}\t{}", self.first, self.last, self.description)
    }
}

/// A description without control characters (tabs and newlines would break the file, escape
/// sequences the terminal), trimmed and cut to [`MAX_DESCRIPTION_CHARS`].
fn clean(description: &str) -> String {
    description
        .trim()
        .chars()
        .map(|c| if c.is_control() { ' ' } else { c })
        .take(MAX_DESCRIPTION_CHARS)
        .collect::<String>()
        .trim()
        .to_string()
}

/// An IPv4 address that may carry leading zeros (`010.001.002.003`), or any IPv6 address.
///
/// ```
/// use frostwire::ipfilter::parse_address;
/// assert_eq!(parse_address("010.001.002.003").unwrap().to_string(), "10.1.2.3");
/// assert_eq!(parse_address(" ::1 ").unwrap().to_string(), "::1");
/// assert!(parse_address("256.1.1.1").is_none());
/// assert!(parse_address("1.2.3").is_none());
/// ```
#[must_use]
pub fn parse_address(text: &str) -> Option<IpAddr> {
    let t = text.trim();
    if t.contains(':') {
        return t.parse::<Ipv6Addr>().ok().map(IpAddr::V6);
    }
    let mut parts = [0u8; 4];
    let mut count = 0;
    for part in t.split('.') {
        if count == 4
            || part.is_empty()
            || part.len() > 3
            || !part.bytes().all(|b| b.is_ascii_digit())
        {
            return None;
        }
        parts[count] = part.parse::<u8>().ok()?;
        count += 1;
    }
    (count == 4).then(|| IpAddr::V4(Ipv4Addr::from(parts)))
}

/// A CIDR block (`10.0.0.0/8`) as a range.
fn parse_cidr(text: &str) -> Option<(IpAddr, IpAddr)> {
    let (address, bits) = text.split_once('/')?;
    let address = parse_address(address)?;
    let bits: u32 = bits.trim().parse().ok()?;
    match address {
        IpAddr::V4(a) => {
            if bits > 32 {
                return None;
            }
            let mask = u32::MAX.checked_shl(32 - bits).unwrap_or(0);
            let first = u32::from(a) & mask;
            Some((IpAddr::V4(first.into()), IpAddr::V4((first | !mask).into())))
        }
        IpAddr::V6(a) => {
            if bits > 128 {
                return None;
            }
            let mask = u128::MAX.checked_shl(128 - bits).unwrap_or(0);
            let first = u128::from(a) & mask;
            Some((IpAddr::V6(first.into()), IpAddr::V6((first | !mask).into())))
        }
    }
}

/// A range `first-last`, a CIDR block or one address.
fn parse_span(text: &str) -> Option<(IpAddr, IpAddr)> {
    let t = text.trim();
    if t.contains('/') {
        return parse_cidr(t);
    }
    // IPv6 has no `-`, so the first one splits the ends.
    if let Some((a, b)) = t.split_once('-') {
        return Some((parse_address(a)?, parse_address(b)?));
    }
    let one = parse_address(t)?;
    Some((one, one))
}

/// Reads one line of a block list; `None` for comments, blank lines and lines it cannot read.
///
/// ```
/// use frostwire::ipfilter::parse_line;
/// let e = parse_line("001.002.003.000 - 001.002.003.255 , 000 , Some ISP").unwrap();
/// assert_eq!((e.first.to_string(), e.description.as_str()), ("1.2.3.0".into(), "Some ISP"));
/// assert_eq!(parse_line("5.6.7.8").unwrap().last.to_string(), "5.6.7.8");
/// assert_eq!(parse_line("2001:db8::/32").unwrap().last.to_string(), "2001:db8:ffff:ffff:ffff:ffff:ffff:ffff");
/// assert!(parse_line("9.9.9.9-1.1.1.1").is_none(), "reversed");
/// ```
#[must_use]
pub fn parse_line(line: &str) -> Option<IpRange> {
    let line = line.trim().trim_start_matches('\u{feff}');
    if line.is_empty() || line.starts_with('#') || line.starts_with("//") {
        return None;
    }
    // Our own file: first<TAB>last<TAB>description.
    if let Some((a, rest)) = line.split_once('\t') {
        let (b, description) = rest.split_once('\t').unwrap_or((rest, ""));
        return IpRange::new(parse_address(a)?, parse_address(b)?, description);
    }
    // eMule: first - last , level , description.
    if let Some((span, rest)) = line.split_once(',')
        && let Some((first, last)) = parse_span(span)
    {
        let description = rest.split_once(',').map_or("", |(_, d)| d);
        return IpRange::new(first, last, description);
    }
    if let Some((first, last)) = parse_span(line) {
        return IpRange::new(first, last, "");
    }
    // P2P: description:first-last (IPv4; the description may hold colons).
    let (description, span) = line.rsplit_once(':')?;
    let (first, last) = parse_span(span)?;
    first
        .is_ipv4()
        .then(|| IpRange::new(first, last, description))
        .flatten()
}

/// What reading a block list found.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Parsed {
    /// The ranges, in list order.
    pub ranges: Vec<IpRange>,
    /// Lines that were neither ranges, comments nor blank.
    pub skipped: usize,
}

/// Reads a block list (text, or gzip-compressed text), at most [`MAX_RANGES`] ranges.
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] when a gzip stream is broken or the list is
/// larger than [`MAX_LIST_BYTES`].
///
/// ```
/// let p = frostwire::ipfilter::parse_list(b"# list\n1.1.1.1\nnonsense\n2.2.2.0/24\n").unwrap();
/// assert_eq!((p.ranges.len(), p.skipped), (2, 1));
/// ```
pub fn parse_list(bytes: &[u8]) -> Result<Parsed> {
    let text = if bytes.starts_with(&[0x1f, 0x8b]) {
        use std::io::Read;
        let mut out = Vec::new();
        flate2::read::MultiGzDecoder::new(bytes)
            .take(MAX_LIST_BYTES + 1)
            .read_to_end(&mut out)
            .map_err(|e| FwError::invalid(format!("the gzip block list is broken: {e}")))?;
        out
    } else {
        bytes.to_vec()
    };
    if text.len() as u64 > MAX_LIST_BYTES {
        return Err(FwError::invalid(format!(
            "the block list is larger than {} MiB",
            MAX_LIST_BYTES / 1024 / 1024
        )));
    }
    let text = String::from_utf8_lossy(&text);
    let mut parsed = Parsed::default();
    for line in text.lines() {
        if parsed.ranges.len() >= MAX_RANGES {
            break;
        }
        if let Some(r) = parse_line(line) {
            parsed.ranges.push(r);
        } else {
            let t = line.trim();
            if !(t.is_empty() || t.starts_with('#') || t.starts_with("//")) {
                parsed.skipped += 1;
            }
        }
    }
    Ok(parsed)
}

/// The ranges kept in `home` (none when there is no file).
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when the file exists but cannot be read.
pub fn load(home: &Home) -> Result<Vec<IpRange>> {
    match std::fs::read(home.ip_filter_file()) {
        Ok(bytes) => Ok(parse_list(&bytes)?.ranges),
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(Vec::new()),
        Err(e) => Err(FwError::io("reading the IP filter", &e)),
    }
}

/// Keeps `ranges` in `home` (duplicates dropped, list order kept), replacing what was there.
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when the file cannot be written.
pub fn save(home: &Home, ranges: &[IpRange]) -> Result<usize> {
    home.ensure()?;
    let mut seen = std::collections::HashSet::new();
    let mut text = String::from("# FrostWire IP filter: first<TAB>last<TAB>description\n");
    let mut kept = 0;
    for r in ranges {
        if seen.insert((r.first, r.last)) {
            text.push_str(&r.to_line());
            text.push('\n');
            kept += 1;
        }
    }
    write_atomic(&home.ip_filter_file(), text.as_bytes(), false)?;
    Ok(kept)
}

/// The first kept range that blocks `address`.
#[must_use]
pub fn blocking(ranges: &[IpRange], address: IpAddr) -> Option<&IpRange> {
    ranges.iter().find(|r| r.contains(address))
}

/// libtorrent's filter for `ranges` (ranges it refuses are skipped and counted).
#[must_use]
pub fn to_libtorrent(ranges: &[IpRange]) -> (rlibtorrent::IpFilter, usize) {
    let mut filter = rlibtorrent::IpFilter::new();
    let mut refused = 0;
    for r in ranges {
        if filter
            .block(&r.first.to_string(), &r.last.to_string())
            .is_err()
        {
            refused += 1;
        }
    }
    (filter, refused)
}

/// What `fw ipfilter` reports.
///
/// ```
/// let r = frostwire::ipfilter::IpFilterReport::default();
/// assert_eq!(r.total, 0);
/// ```
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct IpFilterReport {
    /// Ranges kept now.
    pub total: usize,
    /// Ranges this command added.
    pub added: usize,
    /// Lines this command could not read.
    pub skipped: usize,
    /// Some of the ranges (for `list`, at most `--limit`).
    pub ranges: Vec<IpRange>,
    /// Whether the running engine applied the change (false when it is not running; it
    /// applies the filter when it starts).
    pub applied: bool,
}

/// What `fw ipfilter check` reports.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct IpCheck {
    /// The address checked.
    #[schemars(with = "String")]
    pub address: IpAddr,
    /// Whether the filter blocks it.
    pub blocked: bool,
    /// The range that blocks it.
    pub range: Option<IpRange>,
}
