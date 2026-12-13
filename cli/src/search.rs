// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw search`: torrent search engines, ported from FrostWire's `com.frostwire.search`.
//!
//! Each engine is a URL for a query and a parser of the answer; parsers are pure and treat the
//! body as untrusted (fuzzed by `fuzz/fuzz_targets/search_json.rs`). Engines run in parallel;
//! results are merged, duplicates (same info hash) dropped, and sorted by seeds.
//!
//! Ported so far: **`ApiBay`** (The Pirate Bay's JSON API) and **`TorrentsCSV`**. The rest of
//! desktop's engines are listed in `docs/ROADMAP.md`.
//!
//! Each engine's base URL can be replaced with an environment variable
//! (`FW_SEARCH_APIBAY_URL`, `FW_SEARCH_TORRENTSCSV_URL`) to use a mirror.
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

/// One search result.
///
/// ```
/// let r = frostwire::search::SearchResult::example();
/// assert!(r.magnet.starts_with("magnet:?"));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct SearchResult {
    /// The engine that found it (`apibay`, `torrentscsv`).
    pub engine: String,
    /// The torrent's name.
    pub name: String,
    /// Size in bytes (0 when unknown).
    pub size_bytes: u64,
    /// Seeds the engine reports.
    pub seeds: u64,
    /// The info hash, lower-case hex.
    pub info_hash: String,
    /// A magnet link to give to `fw download`.
    pub magnet: String,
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
        }
    }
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
}

impl Engine {
    /// Every engine, in the default order.
    pub const ALL: [Engine; 2] = [Engine::ApiBay, Engine::TorrentsCsv];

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
        }
    }

    /// Parses the engine's answer; never fails (bad rows and bad bodies give no results).
    ///
    /// ```
    /// assert!(frostwire::search::Engine::ApiBay.parse("not json").is_empty());
    /// ```
    #[must_use]
    pub fn parse(self, body: &str) -> Vec<SearchResult> {
        let Ok(root) = serde_json::from_str::<Value>(body.trim()) else {
            return Vec::new();
        };
        match self {
            Engine::ApiBay => parse_apibay(&root),
            Engine::TorrentsCsv => parse_torrentscsv(&root),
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
    let Some(t) = text(row, keys) else { return 0 };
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
            })
        })
        .collect()
}

/// Merges results: one per info hash (the one with the most seeds), most seeds first, at most
/// `limit`.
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
    results.sort_by(|a, b| b.seeds.cmp(&a.seeds).then_with(|| a.name.cmp(&b.name)));
    let mut seen = std::collections::HashSet::new();
    results.retain(|r| seen.insert(r.info_hash.clone()));
    results.truncate(limit);
    results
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

fn fetch(url: &str, timeout: Duration) -> Result<String> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .timeout_global(Some(timeout))
        .user_agent(crate::engine::user_agent())
        .build()
        .into();
    let mut response = agent
        .get(url)
        .call()
        .map_err(|e| FwError::new(ErrorCode::Network, format!("{e}")))?;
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
                scope.spawn(move || (e, fetch(&e.search_url(query), timeout).map(|b| e.parse(&b))))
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
