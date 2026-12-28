// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Human sizes, rates and durations: formatting for people, parsing of what people type.
//!
//! JSON output always carries raw numbers (bytes, bytes per second, seconds); these helpers are
//! only for the human output and for reading values such as `fw settings set download_limit 2M`.
//!
//! ```
//! use frostwire::units::{format_bytes, parse_size};
//! assert_eq!(format_bytes(1536), "1.5 KiB");
//! assert_eq!(parse_size("2M").unwrap(), 2 * 1024 * 1024);
//! ```

use crate::error::{FwError, Result};

/// Formats a byte count with binary units: `0 B`, `512 B`, `1.5 KiB`, `3.2 GiB`.
///
/// ```
/// use frostwire::units::format_bytes;
/// assert_eq!(format_bytes(0), "0 B");
/// assert_eq!(format_bytes(1023), "1023 B");
/// assert_eq!(format_bytes(1024 * 1024 * 5), "5.0 MiB");
/// ```
#[must_use]
pub fn format_bytes(bytes: u64) -> String {
    const UNITS: [&str; 6] = ["KiB", "MiB", "GiB", "TiB", "PiB", "EiB"];
    if bytes < 1024 {
        return format!("{bytes} B");
    }
    #[expect(clippy::cast_precision_loss, reason = "display only")]
    let mut value = bytes as f64 / 1024.0;
    let mut unit = 0;
    while value >= 1024.0 && unit < UNITS.len() - 1 {
        value /= 1024.0;
        unit += 1;
    }
    format!("{value:.1} {}", UNITS[unit])
}

/// Formats a rate in bytes per second, `-` when it is zero.
///
/// ```
/// use frostwire::units::format_rate;
/// assert_eq!(format_rate(0), "-");
/// assert_eq!(format_rate(2048), "2.0 KiB/s");
/// ```
#[must_use]
pub fn format_rate(bytes_per_second: u64) -> String {
    if bytes_per_second == 0 {
        "-".to_string()
    } else {
        format!("{}/s", format_bytes(bytes_per_second))
    }
}

/// Formats a duration in seconds as `45s`, `3m05s`, `2h01m`, `3d04h`; `-` for `None`.
///
/// ```
/// use frostwire::units::format_duration;
/// assert_eq!(format_duration(Some(45)), "45s");
/// assert_eq!(format_duration(Some(185)), "3m05s");
/// assert_eq!(format_duration(Some(7260)), "2h01m");
/// assert_eq!(format_duration(Some(273_600)), "3d04h");
/// assert_eq!(format_duration(None), "-");
/// ```
#[must_use]
pub fn format_duration(seconds: Option<u64>) -> String {
    match seconds {
        None => "-".to_string(),
        Some(s) if s < 60 => format!("{s}s"),
        Some(s) if s < 3600 => format!("{}m{:02}s", s / 60, s % 60),
        Some(s) if s < 86_400 => format!("{}h{:02}m", s / 3600, (s % 3600) / 60),
        Some(s) => format!("{}d{:02}h", s / 86_400, (s % 86_400) / 3600),
    }
}

/// Parses a size typed by a person: a plain number of bytes, or a number with a binary suffix
/// `K`, `M`, `G`, `T` (optionally followed by `B`, `iB`, and for rates `/s`), case-insensitive.
/// `0`, `unlimited` and `none` are `0`. Fractions are allowed with a suffix (`1.5M`).
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for anything else, negative values and overflow.
///
/// ```
/// use frostwire::units::parse_size;
/// assert_eq!(parse_size("1500").unwrap(), 1500);
/// assert_eq!(parse_size("500k").unwrap(), 512_000);
/// assert_eq!(parse_size("1.5 MiB/s").unwrap(), 1_572_864);
/// assert_eq!(parse_size("unlimited").unwrap(), 0);
/// assert!(parse_size("-1").is_err());
/// assert!(parse_size("12X").is_err());
/// ```
pub fn parse_size(text: &str) -> Result<u64> {
    let t = text.trim().to_ascii_lowercase();
    if t == "unlimited" || t == "none" {
        return Ok(0);
    }
    let t = t.strip_suffix("/s").unwrap_or(&t).trim_end();
    let split = t
        .find(|c: char| !(c.is_ascii_digit() || c == '.'))
        .unwrap_or(t.len());
    let (number, suffix) = t.split_at(split);
    let suffix = suffix.trim();
    let multiplier: u64 = match suffix {
        "" | "b" => 1,
        "k" | "kb" | "kib" => 1 << 10,
        "m" | "mb" | "mib" => 1 << 20,
        "g" | "gb" | "gib" => 1 << 30,
        "t" | "tb" | "tib" => 1 << 40,
        _ => return Err(bad_size(text)),
    };
    if number.is_empty() || number.chars().filter(|&c| c == '.').count() > 1 {
        return Err(bad_size(text));
    }
    if multiplier == 1 {
        return number.parse::<u64>().map_err(|_| bad_size(text));
    }
    let value: f64 = number.parse().map_err(|_| bad_size(text))?;
    #[expect(clippy::cast_precision_loss, reason = "sizes are far below 2^53")]
    let bytes = value * multiplier as f64;
    #[expect(clippy::cast_precision_loss, reason = "a bound check only")]
    if !bytes.is_finite() || bytes >= u64::MAX as f64 {
        return Err(bad_size(text));
    }
    #[expect(
        clippy::cast_possible_truncation,
        clippy::cast_sign_loss,
        reason = "checked finite, non-negative and below u64::MAX above"
    )]
    Ok(bytes.round() as u64)
}

fn bad_size(text: &str) -> FwError {
    FwError::invalid(format!("`{text}` is not a size"))
        .with_hint("use a number of bytes or a suffix: 500K, 2M, 1.5G, or `unlimited`")
}

/// Parses a yes/no value: `true/false`, `yes/no`, `on/off`, `1/0` (case-insensitive).
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for anything else.
///
/// ```
/// use frostwire::units::parse_bool;
/// assert!(parse_bool("Yes").unwrap());
/// assert!(!parse_bool("off").unwrap());
/// assert!(parse_bool("maybe").is_err());
/// ```
pub fn parse_bool(text: &str) -> Result<bool> {
    match text.trim().to_ascii_lowercase().as_str() {
        "true" | "yes" | "on" | "1" => Ok(true),
        "false" | "no" | "off" | "0" => Ok(false),
        _ => Err(FwError::invalid(format!("`{text}` is not true or false"))
            .with_hint("use true/false, yes/no, on/off or 1/0")),
    }
}

/// Parses a duration typed by a person, in seconds: a plain number of seconds, or numbers with
/// the units `s`, `m`, `h`, `d`, `w`, which may be joined (`90m`, `1d12h`). `0`, `unlimited`
/// and `none` are 0.
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for anything else and on overflow.
///
/// ```
/// use frostwire::units::parse_duration;
/// assert_eq!(parse_duration("30m").unwrap(), 1800);
/// assert_eq!(parse_duration("1d12h").unwrap(), 129_600);
/// assert_eq!(parse_duration("90").unwrap(), 90);
/// assert_eq!(parse_duration("unlimited").unwrap(), 0);
/// assert!(parse_duration("1.5h").is_err());
/// ```
pub fn parse_duration(text: &str) -> Result<u64> {
    let t = text.trim().to_ascii_lowercase();
    if t == "unlimited" || t == "none" {
        return Ok(0);
    }
    if let Ok(seconds) = t.parse::<u64>() {
        return Ok(seconds);
    }
    let bad = || {
        FwError::invalid(format!("`{text}` is not a duration"))
            .with_hint("use a number of seconds or units: 30m, 12h, 7d, 1d12h, or `unlimited`")
    };
    let mut total = 0_u64;
    let mut rest = t.as_str();
    while !rest.is_empty() {
        let digits = rest.find(|c: char| !c.is_ascii_digit()).ok_or_else(bad)?;
        let (number, tail) = rest.split_at(digits);
        let number: u64 = number.parse().map_err(|_| bad())?;
        let unit = match tail.chars().next() {
            Some('s') => 1,
            Some('m') => 60,
            Some('h') => 3600,
            Some('d') => 86_400,
            Some('w') => 604_800,
            _ => return Err(bad()),
        };
        total = number
            .checked_mul(unit)
            .and_then(|n| total.checked_add(n))
            .ok_or_else(bad)?;
        rest = &tail[1..];
    }
    if t.is_empty() {
        return Err(bad());
    }
    Ok(total)
}

/// Parses a share ratio typed by a person: a number such as `1`, `1.5` or `0.5`, or
/// `unlimited` / `none` / `0` for no limit.
///
/// # Errors
/// [`crate::error::ErrorCode::InvalidInput`] for anything else, negative numbers, numbers
/// below 0.001 and above a million.
///
/// ```
/// use frostwire::units::parse_ratio;
/// assert_eq!(parse_ratio("1.5").unwrap().milli(), 1500);
/// assert_eq!(parse_ratio("unlimited").unwrap().milli(), 0);
/// assert!(parse_ratio("-1").is_err());
/// assert!(parse_ratio("inf").is_err());
/// ```
pub fn parse_ratio(text: &str) -> Result<crate::seeding::Ratio> {
    let t = text.trim().to_ascii_lowercase();
    if t == "unlimited" || t == "none" {
        return Ok(crate::seeding::Ratio::UNLIMITED);
    }
    let bad = || {
        FwError::invalid(format!("`{text}` is not a ratio"))
            .with_hint("use a number such as 1, 1.5 or 2, or `unlimited`")
    };
    let plain = !t.is_empty() && t.chars().all(|c| c.is_ascii_digit() || c == '.');
    let value: f64 = t.parse().ok().filter(|_| plain).ok_or_else(bad)?;
    if value > 1_000_000.0 {
        return Err(bad());
    }
    crate::seeding::Ratio::try_from(value).map_err(|_| bad())
}
