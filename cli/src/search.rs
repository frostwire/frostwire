// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw search`: torrent and video search engines, ported from FrostWire's `com.frostwire.search`.
//!
//! Each engine is a URL for a query and a parser of the answer; parsers treat the
//! body as untrusted (fuzzed by `fuzz/fuzz_targets/search_json.rs`). Engines run in parallel;
//! unique torrents are [ranked](rank) by query words, seeds and date. Videos keep engine order.
//!
//! Ported so far: **`ApiBay`** (The Pirate Bay's JSON API), **`TorrentsCSV`**, **Knaben** (a
//! JSON API over many trackers, queried with a POST), **Nyaa** (its RSS feed), the
//! **Internet Archive** (its advanced search, which gives each item's info hash) and
//! **Bitsearch** (its JSON API), **`TheRARBG`** (its JSON search endpoint, the query being part of
//! the path), **`TorrentDownload`** (its RSS feed), **YTS** (its movie API, one result per
//! torrent of each movie), **`LinuxTracker`** (its torrent list page, scanned as HTML) and
//! **`YouTube`** (its search page; results are videos for `fw video`, with `kind: "video"` and a
//! `url` instead of a magnet). The rest of desktop's engines are listed in `docs/ROADMAP.md`.
//!
//! Each engine's base URL can be replaced with an environment variable
//! (`FW_SEARCH_APIBAY_URL`, `FW_SEARCH_TORRENTSCSV_URL`, `FW_SEARCH_KNABEN_URL`,
//! `FW_SEARCH_NYAA_URL`, `FW_SEARCH_ARCHIVE_URL`, `FW_SEARCH_BITSEARCH_URL`,
//! `FW_SEARCH_THERARBG_URL`, `FW_SEARCH_TORRENTDOWNLOAD_URL`, `FW_SEARCH_YTS_URL`,
//! `FW_SEARCH_LINUXTRACKER_URL`, `FW_SEARCH_YOUTUBE_URL`) to use a mirror, or several separated
//! by commas, tried in order until one answers. A mirror only changes
//! where the search is sent: the pages and downloads a result points to are always the real
//! site's.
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
    /// `bitsearch`, `therarbg`, `torrentdownload`, `yts`, `linuxtracker`, `youtube`).
    pub engine: String,
    /// A torrent or a video.
    #[serde(default)]
    pub kind: ResultKind,
    /// The torrent's or the video's name.
    pub name: String,
    /// Size in bytes (0 when unknown).
    pub size_bytes: u64,
    /// Seed count reported by the engine. Zero can also mean the count is unknown or
    /// expired. The Internet Archive's torrents are web-seeded by archive.org.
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
    /// `TheRARBG`'s JSON search endpoint (`therarbg.to`); the query is a segment of the path.
    TheRarbg,
    /// `TorrentDownload`'s RSS feed (`www.torrentdownload.info`).
    TorrentDownload,
    /// YTS's movie API (`movies-api.accel.li`): one result per torrent of each movie.
    Yts,
    /// `LinuxTracker`'s torrent list (`linuxtracker.org`), an HTML page.
    LinuxTracker,
    /// `YouTube`'s search page (videos, for `fw video`).
    YouTube,
}

impl Engine {
    /// Every engine, in the default order.
    pub const ALL: [Engine; 11] = [
        Engine::ApiBay,
        Engine::TorrentsCsv,
        Engine::Knaben,
        Engine::Nyaa,
        Engine::InternetArchive,
        Engine::Bitsearch,
        Engine::TheRarbg,
        Engine::TorrentDownload,
        Engine::Yts,
        Engine::LinuxTracker,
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
            Engine::TheRarbg => "therarbg",
            Engine::TorrentDownload => "torrentdownload",
            Engine::Yts => "yts",
            Engine::LinuxTracker => "linuxtracker",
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

    /// The base URLs to search, in the order they are tried: those of the engine's environment
    /// variable (comma separated), else the engine's own. Never empty.
    fn base_urls(self) -> Vec<String> {
        let (var, default) = match self {
            Engine::ApiBay => ("FW_SEARCH_APIBAY_URL", "https://apibay.org"),
            Engine::TorrentsCsv => ("FW_SEARCH_TORRENTSCSV_URL", "https://torrents-csv.com"),
            Engine::Knaben => ("FW_SEARCH_KNABEN_URL", "https://api.knaben.org"),
            Engine::Nyaa => ("FW_SEARCH_NYAA_URL", "https://nyaa.si"),
            Engine::InternetArchive => ("FW_SEARCH_ARCHIVE_URL", "https://archive.org"),
            Engine::Bitsearch => (
                "FW_SEARCH_BITSEARCH_URL",
                "https://bitsearch.eu,https://solidtorrents.eu",
            ),
            Engine::TheRarbg => ("FW_SEARCH_THERARBG_URL", "https://therarbg.to"),
            Engine::TorrentDownload => (
                "FW_SEARCH_TORRENTDOWNLOAD_URL",
                "https://www.torrentdownload.info",
            ),
            Engine::Yts => ("FW_SEARCH_YTS_URL", "https://movies-api.accel.li"),
            Engine::LinuxTracker => ("FW_SEARCH_LINUXTRACKER_URL", "https://linuxtracker.org"),
            Engine::YouTube => ("FW_SEARCH_YOUTUBE_URL", "https://www.youtube.com"),
        };
        let split = |list: &str| -> Vec<String> {
            list.split(',')
                .map(|url| url.trim().trim_end_matches('/').to_string())
                .filter(|url| !url.is_empty())
                .collect()
        };
        std::env::var(var)
            .ok()
            .map(|v| split(&v))
            .filter(|urls| !urls.is_empty())
            .unwrap_or_else(|| split(default))
    }

    /// The URL that searches for `query`, percent-encoded. For `TheRARBG` the query is a segment of
    /// the path, so a space is `%20` and a `/` is `%2F`.
    ///
    /// ```
    /// use frostwire::search::Engine;
    /// let u = Engine::TorrentsCsv.search_url("linux");
    /// assert!(u.ends_with("/service/search?q=linux&size=50"));
    /// assert!(Engine::TheRarbg.search_url("a/b c").contains("keywords:a%2Fb%20c:"));
    /// ```
    #[must_use]
    pub fn search_url(self, query: &str) -> String {
        self.search_urls(query).swap_remove(0)
    }

    /// [`Engine::search_url`] on every address of the engine, in the order they are tried:
    /// Bitsearch answers on `bitsearch.eu` and, with the same API, on `solidtorrents.eu`.
    ///
    /// ```
    /// use frostwire::search::Engine;
    /// assert_eq!(Engine::Bitsearch.search_urls("linux").len(), 2);
    /// ```
    #[must_use]
    pub fn search_urls(self, query: &str) -> Vec<String> {
        self.base_urls()
            .iter()
            .map(|base| self.search_url_on(base, query))
            .collect()
    }

    fn search_url_on(self, base: &str, query: &str) -> String {
        let q = percent_encode(query.trim());
        match self {
            Engine::ApiBay => format!("{base}/q.php?q={q}&cat=0"),
            Engine::TorrentsCsv => format!("{base}/service/search?q={q}&size=50"),
            Engine::Knaben => format!("{base}/v1"),
            Engine::Nyaa => format!("{base}/?page=rss&f=0&c=0_0&q={q}"),
            Engine::InternetArchive => format!(
                "{base}/advancedsearch.php?q={q}{ARCHIVE_FIELDS}&rows={ARCHIVE_MAX}&output=json"
            ),
            Engine::Bitsearch => format!("{base}/api/v1/search?q={q}&limit={BITSEARCH_MAX}"),
            // The site splits this path on ':' after decoding it: an encoded one would end the
            // keywords and could add options, so it is searched as a space.
            Engine::TheRarbg => format!(
                "{base}/get-posts/order:-se:keywords:{}:paginate_by:50:format:json/",
                q.replace("%3A", "%20")
            ),
            Engine::TorrentDownload => format!("{base}/feed?q={q}"),
            Engine::Yts => format!("{base}/api/v2/list_movies.json?limit=50&query_term={q}"),
            Engine::LinuxTracker => format!("{base}/torrents/?q={q}"),
            Engine::YouTube => format!("{base}/results?search_query={q}"),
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
            | Engine::TheRarbg
            | Engine::TorrentDownload
            | Engine::Yts
            | Engine::LinuxTracker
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
            Engine::TorrentDownload => return parse_torrentdownload(body, crate::logs::now_secs()),
            Engine::LinuxTracker => return parse_linuxtracker(body),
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
            Engine::TheRarbg => parse_therarbg(&root),
            Engine::Yts => parse_yts(&root),
            Engine::Nyaa | Engine::TorrentDownload | Engine::LinuxTracker | Engine::YouTube => {
                Vec::new()
            }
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
    let end = name
        .char_indices()
        .nth(MAX_NAME_CHARS)
        .map_or(name.len(), |(i, _)| i);
    crate::output::single_line(&name[..end])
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
        // Looks no further than the longest entity: a search of the whole rest for every '&' would
        // take time that grows with the square of the text, which comes from a web site.
        let end = tail.bytes().take(11).position(|b| b == b';');
        let decoded = end.and_then(|end| {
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

/// The most results kept from `TheRARBG` (one page of 50).
const THERARBG_MAX: usize = 50;

/// The site `TheRARBG`'s results link to, whatever mirror answered the search.
const THERARBG_SITE: &str = "https://therarbg.to";

/// The site's page name for a result: its name in lower case, spaces as dashes, percent-encoded.
fn therarbg_slug(name: &str) -> String {
    percent_encode(&name.to_lowercase().replace(' ', "-"))
}

fn parse_therarbg(root: &Value) -> Vec<SearchResult> {
    let Some(rows) = root.get("results").and_then(Value::as_array) else {
        return Vec::new();
    };
    rows.iter()
        .take(THERARBG_MAX)
        .filter_map(|row| {
            let name = text(row, &["n"]).filter(|n| !n.trim().is_empty())?;
            let hash = text(row, &["h"])
                .and_then(|h| parse_info_hash(&h))
                .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
            let name = truncate(name.trim());
            let added = number(row, &["a"]);
            // The id goes into a URL: it is encoded, and an absent or absurd one means the home page.
            let details_url =
                match text(row, &["pk"]).filter(|id| !id.trim().is_empty() && id.len() <= 64) {
                    Some(id) => format!(
                        "{THERARBG_SITE}/post-detail/{}/{}/",
                        percent_encode(id.trim()),
                        therarbg_slug(&name)
                    ),
                    None => format!("{THERARBG_SITE}/"),
                };
            Some(SearchResult {
                engine: Engine::TheRarbg.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: number(row, &["s"]),
                seeds: number(row, &["se"]),
                details_url: Some(details_url),
                created_at: (added > 0).then_some(added),
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// The most items read from `TorrentDownload`'s feed.
const TORRENTDOWNLOAD_MAX: usize = 100;

/// The site `TorrentDownload`'s results link to; only links under it are kept.
const TORRENTDOWNLOAD_SITE: &str = "https://www.torrentdownload.info/";

/// The text right after `label` in `text`, with leading whitespace removed.
fn after_label<'a>(text: &'a str, label: &str) -> Option<&'a str> {
    let at = text.find(label)? + label.len();
    Some(text.get(at..)?.trim_start())
}

/// The longest prefix of `text` made of at most `max` bytes that satisfy `keep`.
fn prefix_where(text: &str, max: usize, keep: impl Fn(u8) -> bool) -> &str {
    let len = text.bytes().take(max).take_while(|&b| keep(b)).count();
    &text[..len]
}

/// Bytes for a size written like `697.57 MB` or `6.1 GiB` at the start of `text`: a number of
/// at most 16 digits, dots and commas, white space, then `B`, `KB`, `MiB` and so on (capital
/// letters, as the sites write them) ending at a word boundary. `None` for anything else.
fn size_prefix(text: &str) -> Option<u64> {
    let number = prefix_where(text, 16, |b| b.is_ascii_digit() || b == b'.' || b == b',');
    if !number.bytes().next().is_some_and(|b| b.is_ascii_digit()) {
        return None;
    }
    let rest = text.get(number.len()..)?.trim_start();
    let unit = prefix_where(rest, 3, |b| b.is_ascii_alphabetic());
    let multiplier: u64 = match unit.strip_suffix('B')? {
        "" => 1,
        "K" | "Ki" => 1 << 10,
        "M" | "Mi" => 1 << 20,
        "G" | "Gi" => 1 << 30,
        "T" | "Ti" => 1 << 40,
        "P" | "Pi" => 1 << 50,
        _ => return None,
    };
    if rest
        .get(unit.len()..)?
        .bytes()
        .next()
        .is_some_and(|b| b.is_ascii_alphanumeric() || b == b'_')
    {
        return None;
    }
    let value: f64 = number.replace(',', "").parse().ok()?;
    #[expect(clippy::cast_precision_loss, reason = "sizes are far below 2^53")]
    let bytes = value * multiplier as f64;
    #[expect(clippy::cast_precision_loss, reason = "a bound check only")]
    if !bytes.is_finite() || bytes >= u64::MAX as f64 {
        return None;
    }
    #[expect(
        clippy::cast_possible_truncation,
        clippy::cast_sign_loss,
        reason = "checked finite, non-negative and below u64::MAX above"
    )]
    Some(bytes as u64)
}

/// A count of at most 16 digits, commas allowed (`4,341`), at the start of `text`.
fn count_prefix(text: &str) -> u64 {
    let digits = prefix_where(text, 16, |b| b.is_ascii_digit() || b == b',');
    if digits.bytes().next().is_some_and(|b| b.is_ascii_digit()) {
        count(&digits.replace(',', ""))
    } else {
        0
    }
}

/// The 40-hex info hash after `Hash:` in a feed description, when it is a whole word.
fn description_hash(description: &str) -> Option<String> {
    let rest = after_label(description, "Hash:")?;
    let hash = rest.get(..40)?;
    let boundary = rest
        .get(40..)?
        .bytes()
        .next()
        .is_none_or(|b| !(b.is_ascii_alphanumeric() || b == b'_'));
    (boundary && hash.bytes().all(|b| b.is_ascii_hexdigit()))
        .then(|| hash.to_ascii_lowercase())
        .filter(|h| h.bytes().any(|b| b != b'0'))
}

// TorrentDownload can keep the seed count from its last visit for years.
const TORRENTDOWNLOAD_MAX_SEED_AGE: u64 = 90 * 24 * 60 * 60;

/// Parses a `TorrentDownload` feed at `now` (Unix seconds). Counts without a publication
/// date or older than 90 days are unknown.
#[must_use]
pub fn parse_torrentdownload(body: &str, now: u64) -> Vec<SearchResult> {
    body.split("<item>")
        .skip(1)
        .take(TORRENTDOWNLOAD_MAX)
        .filter_map(|item| {
            // An item that is never closed is cut off, not a result.
            let (item, _) = item.split_once("</item>")?;
            let name = xml_tag(item, "title").filter(|n| !n.trim().is_empty())?;
            let description = xml_tag(item, "description")?;
            let hash = description_hash(&description)?;
            let created_at = xml_tag(item, "pubDate").and_then(|d| parse_rfc2822(&d));
            let seeds = if created_at
                .is_some_and(|date| now.saturating_sub(date) <= TORRENTDOWNLOAD_MAX_SEED_AGE)
            {
                after_label(&description, "Seeds:").map_or(0, count_prefix)
            } else {
                0
            };
            let name = truncate(name.trim());
            let details_url = xml_tag(item, "link")
                .map(|l| l.trim().to_string())
                .filter(|l| l.starts_with(TORRENTDOWNLOAD_SITE) && is_web_url(l))
                .unwrap_or_else(|| TORRENTDOWNLOAD_SITE.to_string());
            Some(SearchResult {
                engine: Engine::TorrentDownload.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: after_label(&description, "Size:")
                    .and_then(size_prefix)
                    .unwrap_or(0),
                seeds,
                details_url: Some(details_url),
                created_at,
                info_hash: hash,
                name,
                ..SearchResult::default()
            })
        })
        .collect()
}

/// The most results kept from YTS (every torrent of up to 50 movies, so a few per movie).
const YTS_MAX: usize = 100;

/// The longest quality, type or codec word appended to a YTS name.
const YTS_MAX_DETAIL: usize = 20;

/// Where YTS's results link when a movie has no usable page.
const YTS_SITE: &str = "https://movies-api.accel.li/";

/// The address when it is https on a YTS host (`yts.<tld>` or a subdomain of it: YTS changes its
/// top-level domain from time to time), without user info or port, else `None`. Any other address
/// would let the API send whoever opens a result's page anywhere, such as a device on their LAN.
fn yts_url(url: &str) -> Option<String> {
    let rest = url.strip_prefix("https://").filter(|_| is_web_url(url))?;
    let host = rest
        .split(['/', '?', '#', '\\'])
        .next()?
        .to_ascii_lowercase();
    let mut labels = host.rsplit('.');
    let tld = labels.next()?;
    let yts = labels.next()? == "yts"
        && (2..=24).contains(&tld.len())
        && tld.bytes().all(|b| b.is_ascii_lowercase())
        && labels
            .all(|l| !l.is_empty() && l.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-'));
    yts.then(|| url.to_string())
}

/// A movie's page: on YTS, else on `IMDb`, else the API's address.
fn yts_page(movie: &Value) -> String {
    let imdb = || {
        text(movie, &["imdb_code"]).filter(|code| {
            code.strip_prefix("tt").is_some_and(|n| {
                (1..=12).contains(&n.len()) && n.bytes().all(|b| b.is_ascii_digit())
            })
        })
    };
    text(movie, &["url"])
        .and_then(|u| yts_url(&u))
        .or_else(|| imdb().map(|code| format!("https://www.imdb.com/title/{code}/")))
        .unwrap_or_else(|| YTS_SITE.to_string())
}

fn parse_yts(root: &Value) -> Vec<SearchResult> {
    // A search without matches has no "movies" at all.
    let Some(movies) = root
        .get("data")
        .and_then(|d| d.get("movies"))
        .and_then(Value::as_array)
    else {
        return Vec::new();
    };
    movies
        .iter()
        .flat_map(|movie| {
            let title = text(movie, &["title_long"]).filter(|t| !t.trim().is_empty());
            let torrents = movie.get("torrents").and_then(Value::as_array);
            title
                .zip(torrents)
                .into_iter()
                .flat_map(move |(title, torrents)| {
                    torrents
                        .iter()
                        .filter_map(move |t| yts_result(movie, title.trim(), t))
                })
        })
        .take(YTS_MAX)
        .collect()
}

/// One torrent of a movie: `<title_long> <quality> <type> <video_codec>`.
fn yts_result(movie: &Value, title: &str, torrent: &Value) -> Option<SearchResult> {
    let hash = text(torrent, &["hash"])
        .and_then(|h| parse_info_hash(&h))
        .filter(|h| h.len() == 40 && h.bytes().any(|b| b != b'0'))?;
    let full = ["quality", "type", "video_codec"]
        .iter()
        .filter_map(|k| text(torrent, &[k]))
        .map(|v| v.trim().to_string())
        .filter(|v| !v.is_empty() && v.len() <= YTS_MAX_DETAIL)
        .fold(title.to_string(), |name, v| format!("{name} {v}"));
    let name = truncate(&full);
    let uploaded = number(torrent, &["date_uploaded_unix"]);
    Some(SearchResult {
        engine: Engine::Yts.name().into(),
        magnet: magnet_for(&hash, &name),
        size_bytes: number(torrent, &["size_bytes"]),
        seeds: number(torrent, &["seeds"]),
        details_url: Some(yts_page(movie)),
        created_at: (uploaded > 0).then_some(uploaded),
        info_hash: hash,
        name,
        ..SearchResult::default()
    })
}

/// The most table rows read from `LinuxTracker`'s list.
const LINUXTRACKER_MAX: usize = 100;

/// The site `LinuxTracker`'s results link to, whatever mirror answered the search.
const LINUXTRACKER_SITE: &str = "https://linuxtracker.org";

/// The text of the first `<td class="{class}">` cell of `row`, trimmed.
fn td_text<'a>(row: &'a str, class: &str) -> Option<&'a str> {
    let open = format!("<td class=\"{class}\">");
    let start = row.find(&open)? + open.len();
    let end = row.get(start..)?.find("</td>")? + start;
    row.get(start..end).map(str::trim)
}

/// The info hash and name of the first torrent link in `row`:
/// `href="/torrents/<40 hex>/" ...>name</a>`.
fn linuxtracker_link(row: &str) -> Option<(String, String)> {
    const HREF: &str = "href=\"/torrents/";
    row.match_indices(HREF).find_map(|(at, _)| {
        let rest = row.get(at + HREF.len()..)?;
        let hash = rest
            .get(..40)
            .filter(|h| h.bytes().all(|b| b.is_ascii_hexdigit()))?;
        let after = rest.get(40..)?.strip_prefix("/\"")?;
        let gt = after.find('>').filter(|&g| g <= 200)?;
        let label = after.get(gt + 1..)?;
        let name = &label[..label.find('<')?];
        (!name.is_empty() && name.len() <= 500 && label[name.len()..].starts_with("</a>")).then(
            || {
                (
                    hash.to_ascii_lowercase(),
                    xml_unescape(name).trim().to_string(),
                )
            },
        )
    })
}

/// The day a row says the torrent was added (`Oct 25, 2026`), as Unix seconds at UTC midnight.
fn linuxtracker_date(text: &str) -> Option<u64> {
    let (month, rest) = text.split_once(' ')?;
    let (day, year) = rest.split_once(", ")?;
    let month = [
        "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec",
    ]
    .iter()
    .position(|m| *m == month)?;
    let month = i64::try_from(month).ok()? + 1;
    let day = digits(day).filter(|_| day.len() <= 2)?;
    let year = digits(year).filter(|_| year.len() == 4)?;
    unix_seconds([year, month, day, 0, 0, 0], 0)
}

/// The seeds of a row: `<td class="numeric seeds ..."><strong>N</strong>`, N of up to 18 digits.
fn linuxtracker_seeds(row: &str) -> u64 {
    let Some(rest) = after_label(row, "class=\"numeric seeds") else {
        return 0;
    };
    let Some(quote) = rest.find('"').filter(|&q| q <= 40) else {
        return 0;
    };
    let Some(cell) = rest[quote..].strip_prefix("\">") else {
        return 0;
    };
    let Some(cell) = cell.trim_start().strip_prefix("<strong>") else {
        return 0;
    };
    let n = prefix_where(cell, 19, |b| b.is_ascii_digit());
    if (1..=18).contains(&n.len()) && cell[n.len()..].starts_with("</strong>") {
        count(n)
    } else {
        0
    }
}

fn parse_linuxtracker(body: &str) -> Vec<SearchResult> {
    let start = body.find("<tbody>").unwrap_or(0);
    body[start..]
        .split("<tr")
        .skip(1)
        .take(LINUXTRACKER_MAX)
        .filter_map(|row| {
            // A row that is never closed is cut off, not a result.
            let (row, _) = row.split_once("</tr>")?;
            let (hash, name) = linuxtracker_link(row).filter(|(_, n)| !n.is_empty())?;
            let name = truncate(&name);
            Some(SearchResult {
                engine: Engine::LinuxTracker.name().into(),
                magnet: magnet_for(&hash, &name),
                size_bytes: td_text(row, "numeric muted-cell")
                    .and_then(size_prefix)
                    .unwrap_or(0),
                seeds: linuxtracker_seeds(row),
                details_url: Some(format!("{LINUXTRACKER_SITE}/torrents/{hash}/")),
                created_at: td_text(row, "muted-cell").and_then(linuxtracker_date),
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

/// Calls [`rank`] without query words, ordering torrents by seeds and then newest date.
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
pub fn merge(results: Vec<SearchResult>, limit: usize) -> Vec<SearchResult> {
    rank("", results, limit)
}

/// Keeps the most seeded copy of each hash. Names containing every alphanumeric query
/// word (case-insensitive substrings) come first, then higher seed counts, then newer
/// dates (unknown last). Ties and unique videos keep engine order.
/// Returns up to `limit` torrents followed by up to `limit` videos.
///
/// ```
/// use frostwire::search::{rank, SearchResult};
///
/// let torrent = |name: &str, seeds, hash: &str| SearchResult {
///     name: name.into(),
///     seeds,
///     info_hash: hash.into(),
///     ..SearchResult::default()
/// };
/// let found = vec![
///     torrent("Debian handbook", 7, "aa"),
///     torrent("debian-13-netinst.iso", 2, "bb"),
/// ];
/// assert_eq!(rank("debian netinst", found, 20)[0].info_hash, "bb");
/// ```
#[must_use]
pub fn rank(query: &str, results: Vec<SearchResult>, limit: usize) -> Vec<SearchResult> {
    use std::cmp::Reverse;
    use std::collections::HashSet;

    let (mut torrents, mut videos): (Vec<_>, Vec<_>) = results
        .into_iter()
        .partition(|r| r.kind == ResultKind::Torrent);
    // Engines can give the same hash different names. Pick its copy before matching.
    torrents.sort_by_key(|r| Reverse(r.seeds));
    let mut hashes = HashSet::new();
    torrents.retain(|r| hashes.insert(r.info_hash.clone()));
    let mut urls = HashSet::new();
    videos.retain(|r| urls.insert(r.url.clone()));

    let words: Vec<_> = query
        .split(|c: char| !c.is_alphanumeric())
        .filter(|word| !word.is_empty())
        .map(str::to_lowercase)
        .collect();
    torrents.sort_by_cached_key(|r| {
        let matches = words.is_empty() || {
            let name = r.name.to_lowercase();
            words.iter().all(|word| name.contains(word))
        };
        Reverse((matches, r.seeds, r.created_at))
    });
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

/// The first answer of `urls`, tried in order, with `timeout` shared equally between them; the
/// last one's error when all fail.
fn fetch_first(urls: &[String], post: Option<&str>, timeout: Duration) -> Result<String> {
    let each = timeout / u32::try_from(urls.len().max(1)).unwrap_or(1);
    let mut answer = Err(FwError::new(ErrorCode::Network, "no address to search"));
    for url in urls {
        answer = fetch(url, post, each);
        if answer.is_ok() {
            break;
        }
    }
    answer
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
                    let answer = fetch_first(&e.search_urls(query), body.as_deref(), timeout);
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
        results: rank(query, all, limit),
        engines: reports,
    })
}
