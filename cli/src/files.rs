// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! File selection and priorities: `fw files`, `fw priority`, `fw download --only`.
//!
//! The logic here is pure (no libtorrent): matching file paths against the patterns people
//! type, turning a selection into libtorrent's per-file priorities, and the report shapes.
//! The engine applies the priorities to the session and persists them in the transfer record.
//!
//! Patterns are case-insensitive globs: `*` matches any run of characters (including `/`), `?`
//! one character. A pattern matches a file when it matches the file's whole path or its name,
//! so `*.mkv` selects every `.mkv` in any folder.
//!
//! ```
//! use frostwire::files::{Priority, select};
//! let paths = ["Show/ep1.mkv", "Show/ep1.srt", "Show/sample.mkv"];
//! assert_eq!(select(&["*.mkv".into()], &paths), vec![4, 0, 4]);
//! assert_eq!(Priority::from_level(7), Priority::High);
//! ```

use crate::error::{FwError, Result};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};

/// The most patterns one command takes.
pub const MAX_PATTERNS: usize = 64;

/// The longest pattern accepted, in characters.
pub const MAX_PATTERN_CHARS: usize = 512;

/// How much libtorrent wants a file, in the four steps people use.
///
/// ```
/// use frostwire::files::Priority;
/// assert_eq!(Priority::from_name("SKIP"), Some(Priority::Skip));
/// assert_eq!(Priority::Normal.level(), 4);
/// assert_eq!(Priority::Low.name(), "low");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Priority {
    /// Not downloaded (libtorrent priority 0).
    Skip,
    /// Downloaded after the others (1).
    Low,
    /// The default (4).
    Normal,
    /// Downloaded first (7).
    High,
}

impl Priority {
    /// libtorrent's priority value (0-7).
    #[must_use]
    pub fn level(self) -> u8 {
        match self {
            Priority::Skip => 0,
            Priority::Low => 1,
            Priority::Normal => 4,
            Priority::High => 7,
        }
    }

    /// The step a libtorrent priority value falls in: 0 skip, 1-3 low, 4-5 normal, 6-7 high.
    ///
    /// ```
    /// use frostwire::files::Priority;
    /// assert_eq!(Priority::from_level(0), Priority::Skip);
    /// assert_eq!(Priority::from_level(3), Priority::Low);
    /// assert_eq!(Priority::from_level(5), Priority::Normal);
    /// assert_eq!(Priority::from_level(200), Priority::High);
    /// ```
    #[must_use]
    pub fn from_level(level: u8) -> Self {
        match level {
            0 => Priority::Skip,
            1..=3 => Priority::Low,
            4 | 5 => Priority::Normal,
            _ => Priority::High,
        }
    }

    /// The name people type and read.
    #[must_use]
    pub fn name(self) -> &'static str {
        match self {
            Priority::Skip => "skip",
            Priority::Low => "low",
            Priority::Normal => "normal",
            Priority::High => "high",
        }
    }

    /// Finds a priority by name (case-insensitive); `off`/`none` mean skip.
    #[must_use]
    pub fn from_name(name: &str) -> Option<Self> {
        match name.trim().to_ascii_lowercase().as_str() {
            "skip" | "off" | "none" | "0" => Some(Priority::Skip),
            "low" => Some(Priority::Low),
            "normal" | "default" => Some(Priority::Normal),
            "high" | "top" => Some(Priority::High),
            _ => None,
        }
    }
}

/// Whether `pattern` matches `text`: case-insensitive, `*` any run (including `/`), `?` one
/// character.
///
/// ```
/// use frostwire::files::glob_match;
/// assert!(glob_match("*.MKV", "a/b.mkv"));
/// assert!(glob_match("ep?.srt", "ep1.srt"));
/// assert!(!glob_match("ep?.srt", "ep10.srt"));
/// assert!(glob_match("*", ""));
/// ```
#[must_use]
pub fn glob_match(pattern: &str, text: &str) -> bool {
    let p: Vec<char> = pattern.to_lowercase().chars().collect();
    let t: Vec<char> = text.to_lowercase().chars().collect();
    // Iterative matcher with one backtrack point: linear in practice, no recursion.
    let (mut pi, mut ti) = (0, 0);
    let mut star: Option<(usize, usize)> = None;
    while ti < t.len() {
        match p.get(pi) {
            Some('*') => {
                star = Some((pi, ti));
                pi += 1;
            }
            Some(&c) if c == '?' || c == t[ti] => {
                pi += 1;
                ti += 1;
            }
            _ => match star {
                Some((sp, st)) => {
                    pi = sp + 1;
                    ti = st + 1;
                    star = Some((sp, st + 1));
                }
                None => return false,
            },
        }
    }
    p[pi..].iter().all(|&c| c == '*')
}

/// A torrent file path with `/` separators, whatever the platform: libtorrent reports
/// `album\\one.bin` on Windows, and patterns, reports and docs all use `/`.
///
/// ```
/// assert_eq!(frostwire::files::portable_path("album\\cd 1\\one.bin"), "album/cd 1/one.bin");
/// assert_eq!(frostwire::files::portable_path("album/one.bin"), "album/one.bin");
/// ```
#[must_use]
pub fn portable_path(path: &str) -> String {
    path.replace('\\', "/")
}

/// Whether `pattern` matches the file at `path`: its whole path or its name.
///
/// ```
/// assert!(frostwire::files::matches_file("ep1.*", "Show/ep1.mkv"));
/// assert!(frostwire::files::matches_file("show/*", "Show/ep1.mkv"));
/// assert!(!frostwire::files::matches_file("ep2.*", "Show/ep1.mkv"));
/// ```
#[must_use]
pub fn matches_file(pattern: &str, path: &str) -> bool {
    let name = path.rsplit('/').next().unwrap_or(path);
    glob_match(pattern, path) || glob_match(pattern, name)
}

/// Checks the patterns of `--only`: at least one, at most [`MAX_PATTERNS`], none empty or
/// longer than [`MAX_PATTERN_CHARS`].
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] naming the bad pattern.
///
/// ```
/// use frostwire::files::check_patterns;
/// assert!(check_patterns(&["*.mkv".into()]).is_ok());
/// assert!(check_patterns(&[" ".into()]).is_err());
/// ```
pub fn check_patterns(patterns: &[String]) -> Result<()> {
    if patterns.len() > MAX_PATTERNS {
        return Err(FwError::invalid(format!(
            "{} patterns is too many (at most {MAX_PATTERNS})",
            patterns.len()
        )));
    }
    for p in patterns {
        if p.trim().is_empty() || p.chars().count() > MAX_PATTERN_CHARS {
            return Err(
                FwError::invalid(format!("`{p}` is not a usable file pattern"))
                    .with_hint("use a glob such as '*.mkv' or 'Season 1/*'"),
            );
        }
    }
    Ok(())
}

/// The priorities that download only the files matching one of `patterns` (normal) and skip
/// the rest. One entry per path, in order.
#[must_use]
pub fn select<S: AsRef<str>>(patterns: &[String], paths: &[S]) -> Vec<u8> {
    paths
        .iter()
        .map(|path| {
            let hit = patterns.iter().any(|p| matches_file(p, path.as_ref()));
            if hit {
                Priority::Normal.level()
            } else {
                Priority::Skip.level()
            }
        })
        .collect()
}

/// The indexes `targets` name: each target is a file index (as `fw files` shows it) or a
/// pattern. `selectable[i]` says whether file `i` may be chosen (pad files may not).
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for an index out of range or a pattern that
/// matches no file.
///
/// ```
/// use frostwire::files::resolve_targets;
/// let paths = ["a/x.mkv", "a/y.srt"];
/// assert_eq!(resolve_targets(&["1".into()], &paths, &[true, true]).unwrap(), vec![1]);
/// assert_eq!(resolve_targets(&["*.mkv".into()], &paths, &[true, true]).unwrap(), vec![0]);
/// assert!(resolve_targets(&["9".into()], &paths, &[true, true]).is_err());
/// assert!(resolve_targets(&["*.avi".into()], &paths, &[true, true]).is_err());
/// ```
pub fn resolve_targets<S: AsRef<str>>(
    targets: &[String],
    paths: &[S],
    selectable: &[bool],
) -> Result<Vec<usize>> {
    check_patterns(targets)?;
    let usable = |i: usize| selectable.get(i).copied().unwrap_or(false);
    let mut chosen = Vec::new();
    for target in targets {
        let t = target.trim();
        if !t.is_empty() && t.bytes().all(|b| b.is_ascii_digit()) {
            match t.parse::<usize>() {
                Ok(i) if i < paths.len() && usable(i) => chosen.push(i),
                _ => {
                    return Err(FwError::invalid(format!("there is no file number {t}"))
                        .with_hint("list the files and their numbers with `fw files <id>`"));
                }
            }
            continue;
        }
        let before = chosen.len();
        chosen.extend(
            paths
                .iter()
                .enumerate()
                .filter(|(i, p)| usable(*i) && matches_file(t, p.as_ref()))
                .map(|(i, _)| i),
        );
        if chosen.len() == before {
            return Err(FwError::invalid(format!("`{t}` matches no file"))
                .with_hint("list the files with `fw files <id>`"));
        }
    }
    chosen.sort_unstable();
    chosen.dedup();
    Ok(chosen)
}

/// What to download of a new transfer: `fw download --only` and `--sequential`.
///
/// ```
/// let s = frostwire::files::Selection::default();
/// assert!(s.only.is_empty() && !s.sequential);
/// ```
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct Selection {
    /// Patterns of the files to download (every file when empty).
    pub only: Vec<String>,
    /// Download pieces in order.
    pub sequential: bool,
    /// The networks it may use (the `i2p.default_network` setting when `None`).
    pub network: Option<crate::network::NetworkMode>,
}

/// One file of a transfer.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct TransferFile {
    /// libtorrent's file index (what `fw priority` takes).
    pub index: usize,
    /// The path inside the save folder, `/`-separated, including the torrent's folder.
    pub path: String,
    /// Its size in bytes.
    pub size_bytes: u64,
    /// Bytes downloaded and verified.
    pub done_bytes: u64,
    /// `done_bytes / size_bytes`, 0.0-1.0 (1.0 for an empty file).
    pub progress: f64,
    /// How much it is wanted.
    pub priority: Priority,
}

impl TransferFile {
    /// A file from libtorrent's numbers (negative sizes read as 0).
    ///
    /// ```
    /// let f = frostwire::files::TransferFile::new(0, "a".into(), 100, 25, 4);
    /// assert!((f.progress - 0.25).abs() < 1e-9);
    /// ```
    #[must_use]
    pub fn new(index: usize, path: String, size: i64, done: i64, level: u8) -> Self {
        let size_bytes = u64::try_from(size).unwrap_or(0);
        let done_bytes = u64::try_from(done).unwrap_or(0).min(size_bytes);
        #[expect(
            clippy::cast_precision_loss,
            reason = "a ratio for display; exact past 2^53 is not needed"
        )]
        let progress = if size_bytes == 0 {
            1.0
        } else {
            done_bytes as f64 / size_bytes as f64
        };
        TransferFile {
            index,
            path,
            size_bytes,
            done_bytes,
            progress,
            priority: Priority::from_level(level),
        }
    }
}

/// What `fw files`, `fw priority` and `fw sequential` report.
///
/// ```
/// let r = frostwire::files::FilesReport::example();
/// assert!(r.metadata);
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct FilesReport {
    /// The transfer id.
    pub id: String,
    /// The transfer's name.
    pub name: String,
    /// Whether the file list is known (a magnet's metadata may still be on its way).
    pub metadata: bool,
    /// Whether pieces are downloaded in order (for playing while downloading).
    pub sequential: bool,
    /// The patterns given to `--only` that wait for the metadata, when there are any.
    pub pending_only: Vec<String>,
    /// The files (pad files left out), in libtorrent's order.
    pub files: Vec<TransferFile>,
}

impl FilesReport {
    /// A filled-in report for documentation and tests.
    #[must_use]
    pub fn example() -> Self {
        FilesReport {
            id: "c12fe1c06bba254a9dc9f519b335aa7c1367a88a".into(),
            name: "example".into(),
            metadata: true,
            sequential: false,
            pending_only: Vec::new(),
            files: vec![TransferFile::new(0, "example/a.mkv".into(), 10, 5, 4)],
        }
    }
}
