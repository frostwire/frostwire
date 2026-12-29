// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The engine's log (`daemon.log` in the home): timestamped lines, kept under
//! [`MAX_LOG_BYTES`] by rotating to `daemon.log.1` when the engine starts, and read back by
//! `fw logs` (desktop's `LogsTail`, `LogsQuery` and `LogsClear` tools).
//!
//! ```
//! use frostwire::logs::{matching, utc_timestamp};
//! assert_eq!(utc_timestamp(0), "1970-01-01T00:00:00Z");
//! assert_eq!(utc_timestamp(1_765_843_200), "2025-12-16T00:00:00Z");
//! let text = "a start\nb VPN off\nc stop\n";
//! assert_eq!(matching(text, Some("vpn"), 10), vec!["b VPN off"]);
//! assert_eq!(matching(text, None, 2), vec!["b VPN off", "c stop"]);
//! ```

use crate::error::{FwError, Result};
use crate::paths::Home;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

/// The size at which the log is rotated when the engine starts.
pub const MAX_LOG_BYTES: u64 = 10 * 1024 * 1024;

/// The most bytes read from the end of the log to find lines.
pub const MAX_READ_BYTES: u64 = 8 * 1024 * 1024;

/// Writes one line to the engine's log (its standard error, which `fw start` sends to
/// `daemon.log`), with a UTC timestamp and the `fw daemon:` prefix.
#[macro_export]
macro_rules! daemon_log {
    ($($arg:tt)*) => {
        $crate::logs::write_line(format_args!($($arg)*))
    };
}

/// What [`daemon_log!`] does. A line that cannot be written is lost: `eprintln!` would panic,
/// and a full disk must not stop the thread that keeps VPN-Drop protection.
pub fn write_line(line: std::fmt::Arguments<'_>) {
    use std::io::Write;
    let _ = writeln!(
        std::io::stderr(),
        "{} fw daemon: {}",
        utc_timestamp(now_secs()),
        crate::output::single_line(&line.to_string())
    );
}

/// Seconds since the Unix epoch.
#[must_use]
pub fn now_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

/// `YYYY-MM-DDTHH:MM:SSZ` for Unix seconds.
#[must_use]
pub fn utc_timestamp(secs: u64) -> String {
    let days = i64::try_from(secs / 86_400).unwrap_or(i64::MAX / 2);
    let rest = secs % 86_400;
    // Howard Hinnant's civil_from_days.
    let z = days + 719_468;
    let era = z.div_euclid(146_097);
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let day = doy - (153 * mp + 2) / 5 + 1;
    let month = if mp < 10 { mp + 3 } else { mp - 9 };
    let year = yoe + era * 400 + i64::from(month <= 2);
    format!(
        "{year:04}-{month:02}-{day:02}T{:02}:{:02}:{:02}Z",
        rest / 3600,
        rest / 60 % 60,
        rest % 60
    )
}

/// Moves a log of [`MAX_LOG_BYTES`] or more to `<name>.1` (replacing the older one).
pub fn rotate(path: &Path) {
    if std::fs::metadata(path).is_ok_and(|m| m.len() >= MAX_LOG_BYTES) {
        let mut old = path.as_os_str().to_owned();
        old.push(".1");
        let _ = std::fs::rename(path, PathBuf::from(old));
    }
}

/// The last `limit` lines of `text` that contain `grep` (any case), oldest first.
#[must_use]
pub fn matching<'a>(text: &'a str, grep: Option<&str>, limit: usize) -> Vec<&'a str> {
    let needle = grep.map(str::to_lowercase);
    let mut found: Vec<&str> = text
        .lines()
        .rev()
        .filter(|l| !l.trim().is_empty())
        .filter(|l| {
            needle
                .as_deref()
                .is_none_or(|n| l.to_lowercase().contains(n))
        })
        .take(limit)
        .collect();
    found.reverse();
    found
}

/// The end of the log (at most [`MAX_READ_BYTES`]), from the first whole line; empty when
/// there is no log yet. Control characters other than tabs are blanked: lines can carry
/// names from torrents.
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when the log exists but cannot be read.
pub fn read_end(path: &Path) -> Result<String> {
    use std::io::{Read, Seek, SeekFrom};
    let mut file = match std::fs::File::open(path) {
        Ok(f) => f,
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => return Ok(String::new()),
        Err(e) => return Err(FwError::io("reading daemon.log", &e)),
    };
    let len = file
        .metadata()
        .map_err(|e| FwError::io("reading daemon.log", &e))?
        .len();
    let start = len.saturating_sub(MAX_READ_BYTES);
    file.seek(SeekFrom::Start(start))
        .map_err(|e| FwError::io("reading daemon.log", &e))?;
    let mut bytes = Vec::new();
    file.read_to_end(&mut bytes)
        .map_err(|e| FwError::io("reading daemon.log", &e))?;
    let text = String::from_utf8_lossy(&bytes);
    let text = if start > 0 {
        text.split_once('\n').map_or("", |(_, rest)| rest)
    } else {
        &text
    };
    Ok(text
        .chars()
        .map(|c| {
            if c.is_control() && c != '\n' && c != '\t' {
                ' '
            } else {
                c
            }
        })
        .collect())
}

/// What `fw logs` reports.
///
/// ```
/// let r = frostwire::logs::LogsReport::default();
/// assert!(r.lines.is_empty());
/// ```
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct LogsReport {
    /// The log file.
    pub file: PathBuf,
    /// Its size in bytes.
    pub size_bytes: u64,
    /// The lines asked for, oldest first.
    pub lines: Vec<String>,
    /// Whether `--clear` emptied it.
    pub cleared: bool,
}

/// The report for `home`'s log: the last `limit` lines containing `grep`.
///
/// # Errors
/// As [`read_end`].
pub fn report(home: &Home, grep: Option<&str>, limit: usize) -> Result<LogsReport> {
    let file = home.log_file();
    let text = read_end(&file)?;
    Ok(LogsReport {
        size_bytes: std::fs::metadata(&file).map_or(0, |m| m.len()),
        lines: matching(&text, grep, limit)
            .into_iter()
            .map(str::to_string)
            .collect(),
        file,
        cleared: false,
    })
}

/// Empties `home`'s log (and drops the rotated one).
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when it cannot be emptied.
pub fn clear(home: &Home) -> Result<()> {
    let file = home.log_file();
    match std::fs::OpenOptions::new()
        .write(true)
        .truncate(true)
        .open(&file)
    {
        Ok(_) => {}
        Err(e) if e.kind() == std::io::ErrorKind::NotFound => {}
        Err(e) => return Err(FwError::io("emptying daemon.log", &e)),
    }
    let mut old = file.into_os_string();
    old.push(".1");
    let _ = std::fs::remove_file(PathBuf::from(old));
    Ok(())
}
