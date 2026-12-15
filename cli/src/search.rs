// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw search`: torrent and video search engines, ported from FrostWire's `com.frostwire.search`.
//!
//! Each engine is a URL for a query and a parser of the answer; parsers are pure and treat the
//! body as untrusted (fuzzed by `fuzz/fuzz_targets/search_json.rs`). Engines run in parallel;
//! results are merged, duplicates (same info hash) dropped, and sorted by seeds.
//!
//! Ported so far: **`ApiBay`** (The Pirate Bay's JSON API), **`TorrentsCSV`**, **Knaben** (a
//! JSON API over many trackers, queried with a POST), **Nyaa** (its RSS feed), the
//! **Internet Archive** (its advanced search, which gives each item's info hash) and
//! **Bitsearch** (its JSON API), and **`YouTube`** (its search page; results are videos for
//! `fw video`, with `kind: "video"` and a `url` instead of a magnet). The rest of
//! desktop's engines are listed in `docs/ROADMAP.md`.
//!
//! Each engine's base URL can be replaced with an environment variable
//! (`FW_SEARCH_APIBAY_URL`, `FW_SEARCH_TORRENTSCSV_URL`, `FW_SEARCH_KNABEN_URL`,
//! `FW_SEARCH_NYAA_URL`, `FW_SEARCH_ARCHIVE_URL`, `FW_SEARCH_BITSEARCH_URL`,
//! `FW_SEARCH_YOUTUBE_URL`) to use a mirror.
//!
//! ```
//! use frostwire::search::Engine;
//! let body = r#"[{"id":"1","name":"Ubuntu 24.04","info_hash":"C12FE1C06BBA254A9DC9F519B335AA7C1367A88A","seeders":"10","leechers":"1","size":"1000","added":"1700000000"}]"#;
//! let results = Engine::ApiBay.parse(body);
//! assert_eq!(results.len(), 1);
//! assert_eq!(results[0].seeds, 10);
//! assert_eq!(results[0].info_hash, "c12fe1c06bba254a9dc9f519b335aa7c1367a88a");
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::magnet::{Magnet, parse_info_hash, percent_encode};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::time::Duration;

/// The longest name kept (characters), like desktop.
pub const MAX_NAME_CHARS: usize = 150;

/// The largest answer read from an engine, in bytes.
pub const MAX_BODY: u64 = 8 * 1024 * 1024;

/// One search result: a torrent, or a video (from `YouTube`).
///
/// ```
/// let r = frostwire::search::SearchResult::example();
/// assert!(r.magnet.starts_with("magnet:?"));
/// assert_eq!(r.kind, frostwire::search::ResultKind::Torrent);
/// ```
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct SearchResult {
    /// The engine that found it (`apibay`, `torrentscsv`, `knaben`, `nyaa`, `archive`,
    /// `bitsearch`, `youtube`).
    pub engine: String,
    /// A torrent or a video.
    #[serde(default)]
    pub kind: ResultKind,
    /// The torrent's or the video's name.
    pub name: String,
    /// Size in bytes (0 when unknown).
    pub size_bytes: u64,
    /// Seeds the engine reports (0 when it reports none: the Internet Archive's torrents are
    /// web-seeded by archive.org).
    pub seeds: u64,
    /// The info hash, lower-case hex (torrents only; absent for videos).
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub info_hash: String,
    /// A magnet link to give to `fw download` (torrents only; absent for videos).
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub magnet: String,
    /// The video's page, to give to `fw video` (videos only).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub url: Option<String>,
    /// How many times the video was watched, when known (videos only).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub views: Option<u64>,
    /// The video's length in seconds, when known (videos only).
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub duration_seconds: Option<u64>,
    /// The engine's page about it, when there is one.
    pub details_url: Option<String>,
    /// When it was published, Unix seconds, when known.
    pub created_at: Option<u64>,
}

impl SearchResult {
    /// A filled-in result for documentation and tests.
    ///
    /// ```
    /// assert_eq!(frostwire::search::SearchResult::example().engine, "apibay");
    /// ```
    #[must_use]
    pub fn example() -> Self {
        SearchResult {
            engine: "apibay".into(),
            name: "example".into(),
            size_bytes: 1,
            seeds: 1,
            info_hash: "c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            magnet: "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=example"
                .into(),
            details_url: None,
            created_at: None,
            ..SearchResult::default()
        }
    }
}

/// What a search result is.
#[derive(Debug, Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum ResultKind {
    /// A torrent: give its `magnet` (or `info_hash`) to `fw download`.
    #[default]
    Torrent,
    /// A video page: give its `url` to `fw video`.
    Video,
}

/// The search engines `fw` knows.
///
/// ```
/// use frostwire::search::Engine;
/// assert_eq!(Engine::from_name("TorrentsCSV"), Some(Engine::TorrentsCsv));
/// assert!(Engine::ApiBay.search_url("a b").contains("q=a%20b"));
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Engine {
    /// The Pirate Bay's JSON API (`apibay.org`).
    ApiBay,
    /// `torrents-csv.com`.
    TorrentsCsv,
    /// Knaben's JSON API (`api.knaben.org`), which indexes many trackers.
    Knaben,
    /// Nyaa's RSS feed (`nyaa.si`).
    Nyaa,
    /// The Internet Archive's advanced search (`archive.org`).
    InternetArchive,
    /// Bitsearch's JSON API (`bitsearch.eu`).
    Bitsearch,
    /// `YouTube`'s search page (videos, for `fw video`).
    YouTube,
}

impl Engine {
    /// Every engine, in the default order.
    pub const ALL: [Engine; 7] = [
        Engine::ApiBay,
        Engine::TorrentsCsv,
        Engine::Knaben,
        Engine::Nyaa,
        Engine::InternetArchive,
        Engine::Bitsearch,
        Engine::YouTube,
    ];

    /// The engine's name.
    ///
    /// ```
    /// assert_eq!(frostwire::search::Engine::ApiBay.name(), "apibay");
    /// ```
    #[must_use]
    pub fn name(self) -> &'static str {
        match self {
            Engine::ApiBay => "apibay",
            Engine::TorrentsCsv => "torrentscsv",
            Engine::Knaben => "knaben",
            Engine::Nyaa => "nyaa",
            Engine::InternetArchive => "archive",
            Engine::Bitsearch => "bitsearch",
            Engine::YouTube => "youtube",
        }
    }

    /// Finds an engine by name (case-insensitive).
    ///
    /// ```
    /// assert!(frostwire::search::Engine::from_name("nope").is_none());
    /// ```
    #[must_use]
    pub fn from_name(name: &str) -> Option<Engine> {
        Engine::ALL
            .into_iter()
            .find(|e| e.name().eq_ignore_ascii_case(name.trim()))
    }

    fn base_url(self) -> String {
        let (var, default) = match self {
            Engine::ApiBay => ("FW_SEARCH_APIBAY_URL", "https://apibay.org"),
            Engine::TorrentsCsv => ("FW_SEARCH_TORRENTSCSV_URL", "https://torrents-csv.com"),
            Engine::Knaben => ("FW_SEARCH_KNABEN_URL", "https://api.knaben.org"),
            Engine::Nyaa => ("FW_SEARCH_NYAA_URL", "https://nyaa.si"),
            Engine::InternetArchive => ("FW_SEARCH_ARCHIVE_URL", "https://archive.org"),
            Engine::Bitsearch => ("FW_SEARCH_BITSEARCH_URL", "https://bitsearch.eu"),
            Engine::YouTube => ("FW_SEARCH_YOUTUBE_URL", "https://www.youtube.com"),
        };
        std::env::var(var)
            .ok()
            .filter(|v| !v.trim().is_empty())
            .unwrap_or_else(|| default.to_string())
            .trim_end_matches('/')
            .to_string()
    }

    /// The URL that searches for `query`.
    ///
    /// ```
    /// let u = frostwire::search::Engine::TorrentsCsv.search_url("linux");
    /// assert!(u.ends_with("/service/search?q=linux&size=50"));
    /// ```
    #[must_use]
    pub fn search_url(self, query: &str) -> String {
        let q = percent_encode(query.trim());
        match self {
            Engine::ApiBay => format!("{}/q.php?q={q}&cat=0", self.base_url()),
            Engine::TorrentsCsv => format!("{}/service/search?q={q}&size=50", self.base_url()),
            Engine::Knaben => format!("{}/v1", self.base_url()),
            Engine::Nyaa => format!("{}/?page=rss&f=0&c=0_0&q={q}", self.base_url()),
            Engine::InternetArchive => format!(
                "{}/advancedsearch.php?q={q}{ARCHIVE_FIELDS}&rows={ARCHIVE_MAX}&output=json",
                self.base_url()
            ),
            Engine::Bitsearch => format!(
                "{}/api/v1/search?q={q}&limit={BITSEARCH_MAX}",
                self.base_url()
            ),
            Engine::YouTube => format!("{}/results?search_query={q}", self.base_url()),
        }
    }

    /// The JSON body to POST for `query`, for engines searched with a POST (Knaben); `None`
    /// for engines searched with a GET of [`Engine::search_url`].
    ///
    /// ```
    /// use frostwire::search::Engine;
    /// let body = Engine::Knaben.request_body("a \"b\"").unwrap();
    /// let v: serde_json::Value = serde_json::from_str(&body).unwrap();
    /// assert_eq!(v["query"], "a \"b\"");
    /// assert!(Engine::Nyaa.request_body("a").is_none());
    /// ```
    #[must_use]
    pub fn request_body(self, query: &str) -> Option<String> {
        match self {
            Engine::Knaben => Some(
                serde_json::json!({
                    "query": query.trim(),
                    "search_type": "100%",
                    "search_field": "title",
                    "order_by": "peers",
                    "order_direction": "desc",
                    "from": 0,
                    "size": KNABEN_MAX,
                    "hide_unsafe": true,
                    "hide_xxx": true,
                    "seconds_since_last_seen": 86_400,
                })
                .to_string(),
            ),
            Engine::ApiBay
            | Engine::TorrentsCsv
            | Engine::Nyaa
            | Engine::InternetArchive
            | Engine::Bitsearch
            | Engine::YouTube => None,
        }
    }

    /// Parses the engine's answer; never fails (bad rows and bad bodies give no results).
    ///
    /// ```
    /// assert!(frostwire::search::Engine::ApiBay.parse("not json").is_empty());
    /// ```
    #[must_use]
    pub fn parse(self, body: &str) -> Vec<SearchResult> {
        match self {
            Engine::Nyaa => return parse_nyaa(body),
            Engine::YouTube => return parse_youtube(body),
            _ => {}
        }
        let Ok(root) = serde_json::from_str::<Value>(body.trim()) else {
            return Vec::new();
        };
        match self {
            Engine::ApiBay => parse_apibay(&root),
            Engine::TorrentsCsv => parse_torrentscsv(&root),
            Engine::Knaben => parse_knaben(&root),
            Engine::InternetArchive => parse_archive(&root),
            Engine::Bitsearch => parse_bitsearch(&root),
            Engine::Nyaa | Engine::YouTube => Vec::new(),
        }
    }
}

fn text(row: &Value, keys: &[&str]) -> Option<String> {
    keys.iter().find_map(|k| match row.get(*k)? {
        Value::String(s) => Some(s.clone()),
        Value::Number(n) => Some(n.to_string()),
        _ => None,
    })
}

/// A non-negative integer from a JSON string or number; 0 when absent or not an integer,
/// saturating at `u64::MAX`.
fn number(row: &Value, keys: &[&str]) -> u64 {
    text(row, keys).map_or(0, |t| count(&t))
}

/// A non-negative decimal integer; 0 when it is not one, saturating at `u64::MAX`.
fn count(t: &str) -> u64 {
    let t = t.trim();
    if t.is_empty() || t.len() > 40 || !t.bytes().all(|b| b.is_ascii_digit()) {
        return 0;
    }
    t.parse::<u64>().unwrap_or(u64::MAX)
}

/// Cuts a name to [`MAX_NAME_CHARS`] and replaces control characters (which could drive the
/// terminal, such as escape sequences) with spaces: names come from untrusted servers.
fn truncate(name: &str) -> String {
    name.chars()
        .take(MAX_NAME_CHARS)
        .map(|c| if c.is_control() { ' ' } else { c })
        .collect()
}

fn magnet_for(hash: &str, name: &str) -> String {
    Magnet {
        info_hash_v1: Some(hash.to_string()),
        name: Some(name.to_string()),
        trackers: crate::create::DEFAULT_TRACKERS
            .iter()
            .take(8)
            .map(|t| (*t).to_string())
            .collect(),
        ..Magnet::default()
    }
    .to_uri()
}

fn parse_apibay(root: &Value) -> Vec<SearchResult> {
    let Some(rows) = root.as_array() else {
        return Vec::new();
    };
    rows.iter()
        .filter_map(|row| {
            let name = text(row, &["name"]).filter(|n| !n.trim().is_empty())?;
            let hash = text(row, &["info_hash"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let id = number(row, &["id"]);
            let added = number(row, &["added"]);
            let name = truncate(&name);
            Some(SearchResult {
                engine: Engine::ApiBay.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: number(row, &["size"]),
                seeds: number(row, &["seeders"]),
                details_url: Some(format!("https://thepiratebay.org/description.php?id={id}")),
                created_at: (added > 0).then_some(added),
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

fn parse_torrentscsv(root: &Value) -> Vec<SearchResult> {
    let rows = root.as_array().or_else(|| {
        ["torrents", "results", "data"]
            .iter()
            .find_map(|k| root.get(*k).and_then(Value::as_array))
    });
    let Some(rows) = rows else {
        return Vec::new();
    };
    rows.iter()
        .take(50)
        .filter_map(|row| {
            let name =
                text(row, &["name", "title", "filename"]).filter(|n| !n.trim().is_empty())?;
            let hash = text(row, &["infohash", "info_hash", "hash"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40)?;
            let name = truncate(&name);
            // Built from the validated hash, never taken from the server: a server-supplied
            // magnet could point at another torrent or carry peers of its choosing.
            let magnet = magnet_for(&hash, &name);
            let created = number(row, &["created_unix", "created", "createdAt", "date"]);
            Some(SearchResult {
                engine: Engine::TorrentsCsv.name().into(),
                size_bytes: number(row, &["size_bytes", "size", "length", "bytes"]),
                seeds: number(row, &["seeders", "seeds", "seeder"]),
                details_url: None,
                created_at: (created > 0).then_some(created),
                info_hash: hash,
                magnet,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// The most results kept from Knaben, as desktop asks for.
const KNABEN_MAX: usize = 50;

/// The most results kept from Nyaa's feed (one page).
const NYAA_MAX: usize = 75;

/// The most items asked of the Internet Archive, as desktop asks for.
const ARCHIVE_MAX: usize = 50;

/// The advanced-search fields `fw` reads (`fl[]=...`, brackets encoded).
const ARCHIVE_FIELDS: &str = "&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=btih\
&fl%5B%5D=item_size&fl%5B%5D=publicdate";

/// archive.org's own trackers, which its torrents announce to.
const ARCHIVE_TRACKERS: [&str; 2] = [
    "http://bt1.archive.org:6969/announce",
    "http://bt2.archive.org:6969/announce",
];

/// The most results asked of Bitsearch, as desktop asks for.
const BITSEARCH_MAX: usize = 20;

fn parse_bitsearch(root: &Value) -> Vec<SearchResult> {
    let Some(rows) = root.get("results").and_then(Value::as_array) else {
        return Vec::new();
    };
    rows.iter()
        .take(BITSEARCH_MAX)
        .filter_map(|row| {
            let name = text(row, &["title"]).filter(|n| !n.trim().is_empty())?;
            let hash = text(row, &["infohash"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let name = truncate(&name);
            // The page id goes into a URL: only plain ids are kept.
            let details_url = text(row, &["id"])
                .filter(|id| {
                    !id.is_empty()
                        && id.len() <= 64
                        && id.bytes().all(|b| b.is_ascii_alphanumeric())
                })
                .map(|id| format!("https://bitsearch.eu/torrent/{id}"));
            Some(SearchResult {
                engine: Engine::Bitsearch.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: number(row, &["size"]),
                seeds: number(row, &["seeders"]),
                details_url,
                created_at: None,
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// An Internet Archive identifier: letters, digits, `.`, `_` and `-`, at most 100 characters.
fn is_archive_identifier(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 100
        && !id.starts_with('.')
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || matches!(b, b'.' | b'_' | b'-'))
}

fn parse_archive(root: &Value) -> Vec<SearchResult> {
    let Some(rows) = root
        .get("response")
        .and_then(|r| r.get("docs"))
        .and_then(Value::as_array)
    else {
        return Vec::new();
    };
    rows.iter()
        .take(ARCHIVE_MAX)
        .filter_map(|row| {
            let id = text(row, &["identifier"]).filter(|i| is_archive_identifier(i))?;
            let hash = text(row, &["btih"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let name = text(row, &["title"])
                .filter(|n| !n.trim().is_empty())
                .unwrap_or_else(|| id.clone());
            let name = truncate(&name);
            // Every item's torrent is a folder named after the identifier, so archive.org's
            // download root is a web seed for it (BEP 19).
            let magnet = Magnet {
                info_hash_v1: Some(hash.clone()),
                name: Some(name.clone()),
                trackers: ARCHIVE_TRACKERS.iter().map(|t| (*t).to_string()).collect(),
                web_seeds: vec!["https://archive.org/download/".into()],
                ..Magnet::default()
            }
            .to_uri();
            Some(SearchResult {
                engine: Engine::InternetArchive.name().into(),
                size_bytes: number(row, &["item_size"]),
                seeds: 0,
                details_url: Some(format!("https://archive.org/details/{id}")),
                created_at: text(row, &["publicdate"]).and_then(|d| parse_rfc3339(&d)),
                info_hash: hash,
                magnet,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

fn is_web_url(url: &str) -> bool {
    (url.starts_with("https://") || url.starts_with("http://"))
        && url.len() <= 2048
        && !url.chars().any(|c| c.is_control() || c.is_whitespace())
}

/// Days from 1970-01-01 to a proleptic Gregorian date (Howard Hinnant's `days_from_civil`).
fn days_from_civil(year: i64, month: i64, day: i64) -> i64 {
    let y = if month <= 2 { year - 1 } else { year };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let mp = (month + 9) % 12;
    let doy = (153 * mp + 2) / 5 + day - 1;
    let doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    era * 146_097 + doe - 719_468
}

fn days_in_month(year: i64, month: i64) -> i64 {
    match month {
        2 if year % 4 == 0 && (year % 100 != 0 || year % 400 == 0) => 29,
        2 => 28,
        4 | 6 | 9 | 11 => 30,
        _ => 31,
    }
}

/// Unix seconds for a date and time; `None` when a field is out of range or before 1970.
fn unix_seconds(date: [i64; 6], offset_seconds: i64) -> Option<u64> {
    let [year, month, day, hour, minute, second] = date;
    let valid = (1970..=9999).contains(&year)
        && (1..=12).contains(&month)
        && (1..=days_in_month(year, month)).contains(&day)
        && (0..24).contains(&hour)
        && (0..60).contains(&minute)
        && (0..=60).contains(&second);
    if !valid {
        return None;
    }
    let secs = days_from_civil(year, month, day) * 86_400 + hour * 3600 + minute * 60 + second
        - offset_seconds;
    u64::try_from(secs).ok()
}

fn digits(text: &str) -> Option<i64> {
    (!text.is_empty() && text.len() <= 4 && text.bytes().all(|b| b.is_ascii_digit()))
        .then(|| text.parse().ok())
        .flatten()
}

/// `±HH:MM`, `±HHMM` or `Z` as seconds east of UTC.
fn zone_offset(text: &str) -> Option<i64> {
    if text.eq_ignore_ascii_case("z") || text.eq_ignore_ascii_case("gmt") || text == "UT" {
        return Some(0);
    }
    let sign = match text.as_bytes().first()? {
        b'+' => 1,
        b'-' => -1,
        _ => return None,
    };
    let rest = text.get(1..)?.replace(':', "");
    if rest.len() != 4 {
        return None;
    }
    let hours = digits(rest.get(..2)?)?;
    let minutes = digits(rest.get(2..)?)?;
    (hours < 24 && minutes < 60).then_some(sign * (hours * 3600 + minutes * 60))
}

/// Parses an RFC 3339 time (`2026-04-25T15:35:00+00:00`, fractions ignored) to Unix seconds.
fn parse_rfc3339(text: &str) -> Option<u64> {
    let text = text.trim();
    let (date, time) = text.split_once(['T', 't', ' '])?;
    let mut d = date.splitn(3, '-').map(digits);
    let (year, month, day) = (d.next()??, d.next()??, d.next()??);
    let zone_at = time.find(['Z', 'z', '+', '-']).unwrap_or(time.len());
    let (clock, zone) = time.split_at(zone_at);
    let offset = if zone.is_empty() {
        0
    } else {
        zone_offset(zone)?
    };
    let clock = clock.split('.').next()?;
    let mut c = clock.splitn(3, ':').map(digits);
    let (hour, minute, second) = (c.next()??, c.next()??, c.next()??);
    unix_seconds([year, month, day, hour, minute, second], offset)
}

/// Parses an RFC 2822 time (`Tue, 03 Nov 2009 07:03:00 -0000`) to Unix seconds.
fn parse_rfc2822(text: &str) -> Option<u64> {
    let text = text.trim();
    let text = text.split_once(',').map_or(text, |(_, rest)| rest).trim();
    let mut parts = text.split_whitespace();
    let day = digits(parts.next()?)?;
    let month_name = parts.next()?;
    let month = [
        "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec",
    ]
    .iter()
    .position(|m| month_name.eq_ignore_ascii_case(m))?;
    let year = digits(parts.next()?)?;
    let mut c = parts.next()?.splitn(3, ':').map(digits);
    let (hour, minute) = (c.next()??, c.next()??);
    let second = c.next().unwrap_or(Some(0))?;
    let offset = parts.next().map_or(Some(0), zone_offset)?;
    let month = i64::try_from(month).ok()? + 1;
    unix_seconds([year, month, day, hour, minute, second], offset)
}

/// Decodes the five XML entities and numeric character references; other `&` stay as they are.
fn xml_unescape(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut rest = text;
    while let Some(at) = rest.find('&') {
        out.push_str(&rest[..at]);
        let tail = &rest[at..];
        let decoded = tail.find(';').filter(|&end| end <= 10).and_then(|end| {
            let entity = &tail[1..end];
            let c = match entity {
                "amp" => Some('&'),
                "lt" => Some('<'),
                "gt" => Some('>'),
                "quot" => Some('"'),
                "apos" => Some('\''),
                _ => entity
                    .strip_prefix("#x")
                    .or_else(|| entity.strip_prefix("#X"))
                    .and_then(|h| u32::from_str_radix(h, 16).ok())
                    .or_else(|| entity.strip_prefix('#').and_then(|d| d.parse().ok()))
                    .and_then(char::from_u32),
            }?;
            Some((c, end + 1))
        });
        let (c, used) = decoded.unwrap_or(('&', 1));
        out.push(c);
        rest = &tail[used..];
    }
    out.push_str(rest);
    out
}

/// The text of the first `<tag>` inside `block`, CDATA unwrapped and entities decoded.
fn xml_tag(block: &str, tag: &str) -> Option<String> {
    let open = format!("<{tag}");
    let mut from = 0;
    let start = loop {
        let at = block.get(from..)?.find(&open)? + from + open.len();
        match block.get(at..)?.chars().next()? {
            '>' => break at + 1,
            c if c.is_whitespace() => break block.get(at..)?.find('>')? + at + 1,
            _ => from = at,
        }
    };
    let end = block.get(start..)?.find(&format!("</{tag}>"))? + start;
    let inner = block.get(start..end)?.trim();
    Some(
        inner
            .strip_prefix("<![CDATA[")
            .and_then(|s| s.strip_suffix("]]>"))
            .map_or_else(|| xml_unescape(inner), str::to_string),
    )
}

fn parse_nyaa(body: &str) -> Vec<SearchResult> {
    body.split("<item>")
        .skip(1)
        .take(NYAA_MAX)
        .filter_map(|item| {
            let item = item.split("</item>").next()?;
            let name = xml_tag(item, "title").filter(|n| !n.trim().is_empty())?;
            let hash = xml_tag(item, "nyaa:infoHash")
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let name = truncate(&name);
            Some(SearchResult {
                engine: Engine::Nyaa.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: xml_tag(item, "nyaa:size")
                    .and_then(|s| crate::units::parse_size(&s).ok())
                    .unwrap_or(0),
                seeds: xml_tag(item, "nyaa:seeders").map_or(0, |s| count(&s)),
                details_url: xml_tag(item, "guid").filter(|u| is_web_url(u)),
                created_at: xml_tag(item, "pubDate").and_then(|d| parse_rfc2822(&d)),
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// The most `YouTube` results read from one page.
const YOUTUBE_MAX: usize = 50;

/// `YouTube`'s search page embeds its results as JSON (`ytInitialData = {...};`); each video is
/// a `videoRenderer` object somewhere inside. Desktop's `YTSearchPattern` reads the same.
fn parse_youtube(body: &str) -> Vec<SearchResult> {
    let Some(start) = body.find("ytInitialData") else {
        return Vec::new();
    };
    let rest = &body[start + "ytInitialData".len()..];
    // `ytInitialData = {` or `window["ytInitialData"] = {`: the object starts right after.
    let Some(brace) = rest.find('{').filter(|&b| b <= 8) else {
        return Vec::new();
    };
    let Some(Ok(root)) = serde_json::Deserializer::from_str(&rest[brace..])
        .into_iter::<Value>()
        .next()
    else {
        return Vec::new();
    };
    let mut renderers = Vec::new();
    video_renderers(&root, &mut renderers);
    let mut seen = std::collections::HashSet::new();
    renderers
        .into_iter()
        .filter_map(youtube_result)
        .filter(|r| seen.insert(r.url.clone()))
        .take(YOUTUBE_MAX)
        .collect()
}

/// Collects `videoRenderer` objects in document order (`serde_json`'s parser already bounds the
/// nesting depth).
fn video_renderers<'a>(v: &'a Value, out: &mut Vec<&'a Value>) {
    if out.len() >= YOUTUBE_MAX * 4 {
        return;
    }
    match v {
        Value::Object(map) => {
            for (key, x) in map {
                if key == "videoRenderer" {
                    out.push(x);
                } else {
                    video_renderers(x, out);
                }
            }
        }
        Value::Array(items) => {
            for x in items {
                video_renderers(x, out);
            }
        }
        _ => {}
    }
}

/// `YouTube` text: `{"simpleText": "..."}` or `{"runs": [{"text": "..."}, ...]}`.
fn yt_text(v: &Value) -> Option<String> {
    if let Some(s) = v.get("simpleText").and_then(Value::as_str) {
        return Some(s.to_string());
    }
    let runs = v.get("runs")?.as_array()?;
    let joined: String = runs
        .iter()
        .filter_map(|r| r.get("text").and_then(Value::as_str))
        .collect();
    (!joined.is_empty()).then_some(joined)
}

/// A clock length (`10:35`, `1:02:03`) in seconds.
///
/// ```
/// assert_eq!(frostwire::search::clock_seconds("10:35"), Some(635));
/// assert_eq!(frostwire::search::clock_seconds("1:02:03"), Some(3723));
/// assert_eq!(frostwire::search::clock_seconds("LIVE"), None);
/// assert_eq!(frostwire::search::clock_seconds("1:2:3:4"), None);
/// ```
#[must_use]
pub fn clock_seconds(text: &str) -> Option<u64> {
    let parts: Vec<&str> = text.trim().split(':').collect();
    if parts.len() > 3 {
        return None;
    }
    let mut total: u64 = 0;
    for p in parts {
        if p.is_empty() || p.len() > 6 || !p.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
        total = total.checked_mul(60)?.checked_add(p.parse::<u64>().ok()?)?;
    }
    Some(total)
}

fn youtube_result(v: &Value) -> Option<SearchResult> {
    let id = v.get("videoId")?.as_str()?;
    if id.len() != 11
        || !id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    {
        return None;
    }
    let name = v
        .get("title")
        .and_then(yt_text)
        .filter(|n| !n.trim().is_empty())?;
    let views = v.get("viewCountText").and_then(yt_text).and_then(|t| {
        let digits: String = t.chars().filter(char::is_ascii_digit).collect();
        if digits.is_empty() {
            t.to_ascii_lowercase().contains("no views").then_some(0)
        } else {
            Some(count(&digits))
        }
    });
    // Always the real site, whatever mirror answered the search.
    let url = format!("https://www.youtube.com/watch?v={id}");
    Some(SearchResult {
        engine: Engine::YouTube.name().into(),
        kind: ResultKind::Video,
        name: truncate(&name),
        details_url: Some(url.clone()),
        url: Some(url),
        views,
        duration_seconds: v
            .get("lengthText")
            .and_then(yt_text)
            .and_then(|t| clock_seconds(&t)),
        ..SearchResult::default()
    })
}

fn parse_knaben(root: &Value) -> Vec<SearchResult> {
    let Some(rows) = root.get("hits").and_then(Value::as_array) else {
        return Vec::new();
    };
    rows.iter()
        .take(KNABEN_MAX)
        .filter_map(|row| {
            let name = text(row, &["title"]).filter(|n| !n.trim().is_empty())?;
            let hash = text(row, &["hash"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let name = truncate(&name);
            Some(SearchResult {
                engine: Engine::Knaben.name().into(),
                // Built from the validated hash; the server's magnet is ignored.
                magnet: magnet_for(&hash, &name),
                size_bytes: number(row, &["bytes"]),
                seeds: number(row, &["seeders"]),
                details_url: text(row, &["details"]).filter(|u| is_web_url(u)),
                created_at: text(row, &["date"]).and_then(|d| parse_rfc3339(&d)),
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// Merges results: one per info hash (the one with the most seeds) or video URL, most seeds
/// first; at most `limit` torrents, then at most `limit` videos.
///
/// ```
/// use frostwire::search::{merge, SearchResult};
/// let mut a = SearchResult::example();
/// let mut b = SearchResult::example();
/// b.seeds = 9;
/// b.engine = "torrentscsv".into();
/// let merged = merge(vec![a, b], 10);
/// assert_eq!(merged.len(), 1);
/// assert_eq!(merged[0].seeds, 9);
/// ```
#[must_use]
pub fn merge(mut results: Vec<SearchResult>, limit: usize) -> Vec<SearchResult> {
    // Stable: ties keep the order engines gave (relevance), engines in `Engine::ALL` order.
    results.sort_by_key(|r| std::cmp::Reverse(r.seeds));
    let mut seen = std::collections::HashSet::new();
    results.retain(|r| {
        seen.insert(if r.info_hash.is_empty() {
            r.url.clone().unwrap_or_default()
        } else {
            r.info_hash.clone()
        })
    });
    // Videos have no seeds to rank them against torrents: each kind gets its own `limit`.
    let (mut torrents, mut videos): (Vec<_>, Vec<_>) = results
        .into_iter()
        .partition(|r| r.kind == ResultKind::Torrent);
    torrents.truncate(limit);
    videos.truncate(limit);
    torrents.extend(videos);
    torrents
}

/// What one engine did, for the report.
///
/// ```
/// let e = frostwire::search::EngineReport { engine: "apibay".into(), results: 3, error: None };
/// assert_eq!(e.results, 3);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct EngineReport {
    /// The engine.
    pub engine: String,
    /// How many results it gave.
    pub results: usize,
    /// Why it failed, when it did.
    pub error: Option<String>,
}

/// The answer of `fw search`.
///
/// ```
/// let s = frostwire::search::SearchReport { query: "q".into(), results: vec![], engines: vec![] };
/// assert_eq!(s.query, "q");
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct SearchReport {
    /// The query.
    pub query: String,
    /// The merged results.
    pub results: Vec<SearchResult>,
    /// What each engine did.
    pub engines: Vec<EngineReport>,
}

fn fetch(url: &str, post: Option<&str>, timeout: Duration) -> Result<String> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .timeout_global(Some(timeout))
        .user_agent(crate::engine::user_agent())
        .build()
        .into();
    let response = match post {
        Some(body) => agent
            .post(url)
            .header("Content-Type", "application/json")
            .send(body),
        None => agent.get(url).call(),
    };
    let mut response = response.map_err(|e| FwError::new(ErrorCode::Network, format!("{e}")))?;
    response
        .body_mut()
        .with_config()
        .limit(MAX_BODY)
        .read_to_string()
        .map_err(|e| FwError::new(ErrorCode::Network, format!("{e}")))
}

/// Downloads `url` into memory (at most `limit` bytes), for `.torrent` URLs.
///
/// # Errors
/// [`ErrorCode::Network`] when the request fails or the body is too large.
pub fn fetch_bytes(url: &str, timeout: Duration, limit: u64) -> Result<Vec<u8>> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .timeout_global(Some(timeout))
        .user_agent(crate::engine::user_agent())
        .build()
        .into();
    let mut response = agent
        .get(url)
        .call()
        .map_err(|e| FwError::new(ErrorCode::Network, format!("fetching {url}: {e}")))?;
    response
        .body_mut()
        .with_config()
        .limit(limit)
        .read_to_vec()
        .map_err(|e| FwError::new(ErrorCode::Network, format!("reading {url}: {e}")))
}

/// Runs `engines` in parallel for `query`.
///
/// # Errors
/// [`ErrorCode::InvalidInput`] for an empty query; [`ErrorCode::Network`] when every engine
/// failed (one failing engine is only reported).
pub fn search(
    query: &str,
    engines: &[Engine],
    limit: usize,
    timeout: Duration,
) -> Result<SearchReport> {
    if query.trim().is_empty() {
        return Err(FwError::invalid("the search is empty").with_hint("fw search <words>"));
    }
    let outcomes: Vec<(Engine, Result<Vec<SearchResult>>)> = std::thread::scope(|scope| {
        let handles: Vec<_> = engines
            .iter()
            .map(|&e| {
                scope.spawn(move || {
                    let body = e.request_body(query);
                    let answer = fetch(&e.search_url(query), body.as_deref(), timeout);
                    (e, answer.map(|b| e.parse(&b)))
                })
            })
            .collect();
        handles.into_iter().filter_map(|h| h.join().ok()).collect()
    });
    let mut all = Vec::new();
    let mut reports = Vec::new();
    for (engine, outcome) in outcomes {
        match outcome {
            Ok(results) => {
                reports.push(EngineReport {
                    engine: engine.name().into(),
                    results: results.len(),
                    error: None,
                });
                all.extend(results);
            }
            Err(e) => reports.push(EngineReport {
                engine: engine.name().into(),
                results: 0,
                error: Some(e.message),
            }),
        }
    }
    if !reports.is_empty() && reports.iter().all(|r| r.error.is_some()) {
        let why: Vec<String> = reports
            .iter()
            .map(|r| format!("{}: {}", r.engine, r.error.clone().unwrap_or_default()))
            .collect();
        return Err(FwError::new(
            ErrorCode::Network,
            format!("every search engine failed ({})", why.join("; ")),
        )
        .with_hint("check your connection, or try again later"));
    }
    Ok(SearchReport {
        query: query.trim().to_string(),
        results: merge(all, limit),
        engines: reports,
    })
}
