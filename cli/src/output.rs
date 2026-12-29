// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Output for people and for agents.
//!
//! With `--json` (or `FW_JSON=1`) every command prints exactly one JSON document on stdout, a
//! success [`Envelope`] or a failure envelope, and nothing else (progress goes to stderr, and
//! only for people). Without it, output is friendly text; colors are used only when the stream
//! is a terminal, never when `NO_COLOR` is set, and `--color always|never` overrides both.
//!
//! ```
//! use frostwire::output::{success_json, failure_json};
//! use frostwire::error::FwError;
//! let ok = success_json("vpn", serde_json::json!({"active": false}));
//! assert_eq!(ok, serde_json::json!({"schema_version": 1, "ok": true, "command": "vpn", "data": {"active": false}}));
//! let err = failure_json("pause", &FwError::invalid("bad id"));
//! assert_eq!(err["error"]["code"], "invalid_input");
//! assert_eq!(err["ok"], false);
//! ```

use crate::error::FwError;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::io::{self, IsTerminal, Write};

/// Replaces control characters in a reported field with spaces.
///
/// ```
/// assert_eq!(frostwire::output::single_line("東京\n駅\x1b"), "東京 駅 ");
/// ```
#[must_use]
pub fn single_line(text: &str) -> String {
    text.replace(char::is_control, " ")
}

const BOLD: &str = "\x1b[1m";
const DIM: &str = "\x1b[2m";
const GREEN: &str = "\x1b[32m";
const YELLOW: &str = "\x1b[33m";
const RED: &str = "\x1b[31m";
const CYAN: &str = "\x1b[36m";
const RESET: &str = "\x1b[0m";
pub(crate) const CLEAR_LINE: &str = "\x1b[2K";
const CODES: &[&str] = &[BOLD, DIM, GREEN, YELLOW, RED, CYAN, RESET, CLEAR_LINE];

/// Writes human output one line at a time. Only layout characters and the exact
/// sequences for colors and progress are allowed. Flush after a partial line.
pub struct Terminal<W> {
    out: W,
    pending: Vec<u8>,
}

impl<W: Write> Terminal<W> {
    /// Wraps a stream for human output. Use [`single_line`] for individual fields.
    pub fn new(out: W) -> Self {
        Self {
            out,
            pending: Vec::new(),
        }
    }

    fn emit(&mut self) -> io::Result<()> {
        let text = String::from_utf8_lossy(&self.pending);
        let safe: String = text
            .char_indices()
            .map(|(i, c)| match c {
                '\n' | '\r' | '\t' => c,
                '\x1b' if CODES.iter().any(|code| text[i..].starts_with(code)) => c,
                _ if c.is_control() => ' ',
                _ => c,
            })
            .collect();
        self.pending.clear();
        self.out.write_all(safe.as_bytes())
    }
}

impl<W: Write> Write for Terminal<W> {
    fn write(&mut self, buf: &[u8]) -> io::Result<usize> {
        for line in buf.split_inclusive(|&b| b == b'\n') {
            self.pending.extend_from_slice(line);
            if line.ends_with(b"\n") {
                self.emit()?;
            }
        }
        Ok(buf.len())
    }

    fn flush(&mut self) -> io::Result<()> {
        self.emit()?;
        self.out.flush()
    }
}

/// JSON already escapes C0. Escape DEL and C1 too, preserving the decoded values.
pub(crate) fn json_line(value: &serde_json::Value) -> String {
    use std::fmt::Write as _;
    let json = value.to_string();
    if !json.contains(char::is_control) {
        return json;
    }
    let mut line = String::with_capacity(json.len());
    for c in json.chars() {
        if c.is_control() {
            let _ = write!(line, "\\u{:04x}", u32::from(c));
        } else {
            line.push(c);
        }
    }
    line
}

/// The version of the JSON envelope. Raised only for an incompatible change; adding fields is
/// compatible and does not raise it.
pub const SCHEMA_VERSION: u32 = 1;

/// How to support development: shown to people with the help, `fw version` and when the engine
/// starts, never in `--json`.
pub const SUPPORT: &str = "Support development: https://www.frostwire.com/give";

/// The success envelope: `{"schema_version":1,"ok":true,"command":"...","data":{...}}`.
///
/// ```
/// let e = frostwire::output::Envelope { schema_version: 1, ok: true, command: "x".into(), data: 5 };
/// assert_eq!(serde_json::to_string(&e).unwrap(), r#"{"schema_version":1,"ok":true,"command":"x","data":5}"#);
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct Envelope<T> {
    /// [`SCHEMA_VERSION`].
    pub schema_version: u32,
    /// Always `true`.
    pub ok: bool,
    /// The command (`transfers`, `settings.get`, ...).
    pub command: String,
    /// The command's result.
    pub data: T,
}

/// The failure envelope: `{"schema_version":1,"ok":false,"command":"...","error":{...}}`.
///
/// ```
/// let f = frostwire::output::Failure { schema_version: 1, ok: false, command: "x".into(), error: frostwire::error::FwError::invalid("y") };
/// assert!(!f.ok);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct Failure {
    /// [`SCHEMA_VERSION`].
    pub schema_version: u32,
    /// Always `false`.
    pub ok: bool,
    /// The command that failed (`fw` when the command line could not be parsed).
    pub command: String,
    /// What went wrong.
    pub error: FwError,
}

/// The success document of `command`.
#[must_use]
pub fn success_json(command: &str, data: serde_json::Value) -> serde_json::Value {
    serde_json::to_value(Envelope {
        schema_version: SCHEMA_VERSION,
        ok: true,
        command: command.to_string(),
        data,
    })
    .unwrap_or(serde_json::Value::Null)
}

/// The failure document of `command`.
#[must_use]
pub fn failure_json(command: &str, error: &FwError) -> serde_json::Value {
    serde_json::to_value(Failure {
        schema_version: SCHEMA_VERSION,
        ok: false,
        command: command.to_string(),
        error: error.clone(),
    })
    .unwrap_or(serde_json::Value::Null)
}

/// When to use colors.
///
/// ```
/// use frostwire::output::ColorChoice;
/// assert!(ColorChoice::Always.enabled(false, true));
/// assert!(!ColorChoice::Auto.enabled(true, true)); // NO_COLOR is set
/// assert!(ColorChoice::Auto.enabled(false, true));
/// assert!(!ColorChoice::Auto.enabled(false, false)); // not a terminal
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, clap::ValueEnum)]
pub enum ColorChoice {
    /// Colors on a terminal, unless `NO_COLOR` is set.
    #[default]
    Auto,
    /// Always.
    Always,
    /// Never.
    Never,
}

impl ColorChoice {
    /// Whether colors are on, given whether `NO_COLOR` is set and the stream is a terminal.
    #[must_use]
    pub fn enabled(self, no_color: bool, terminal: bool) -> bool {
        match self {
            ColorChoice::Always => true,
            ColorChoice::Never => false,
            ColorChoice::Auto => !no_color && terminal,
        }
    }
}

/// Colors for one stream.
///
/// ```
/// let s = frostwire::output::Style { color: true };
/// assert_eq!(s.green("ok"), "\u{1b}[32mok\u{1b}[0m");
/// assert_eq!(frostwire::output::Style { color: false }.green("ok"), "ok");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Style {
    /// Whether to emit ANSI colors.
    pub color: bool,
}

impl Style {
    /// The style for stdout (`stderr = false`) or stderr.
    #[must_use]
    pub fn for_stream(choice: ColorChoice, stderr: bool) -> Self {
        let no_color = std::env::var_os("NO_COLOR").is_some_and(|v| !v.is_empty());
        let terminal = if stderr {
            std::io::stderr().is_terminal()
        } else {
            std::io::stdout().is_terminal()
        };
        Style {
            color: choice.enabled(no_color, terminal),
        }
    }

    fn paint(self, code: &str, text: &str) -> String {
        if self.color {
            format!("{code}{text}{RESET}")
        } else {
            text.to_string()
        }
    }

    /// Bold.
    #[must_use]
    pub fn bold(self, text: &str) -> String {
        self.paint(BOLD, text)
    }

    /// Dim, for secondary text.
    #[must_use]
    pub fn dim(self, text: &str) -> String {
        self.paint(DIM, text)
    }

    /// Green, for success.
    #[must_use]
    pub fn green(self, text: &str) -> String {
        self.paint(GREEN, text)
    }

    /// Yellow, for warnings.
    #[must_use]
    pub fn yellow(self, text: &str) -> String {
        self.paint(YELLOW, text)
    }

    /// Red, for errors.
    #[must_use]
    pub fn red(self, text: &str) -> String {
        self.paint(RED, text)
    }

    /// Cyan, for ids and names.
    #[must_use]
    pub fn cyan(self, text: &str) -> String {
        self.paint(CYAN, text)
    }
}

/// Pads or cuts `text` to `width` characters (for tables).
///
/// ```
/// assert_eq!(frostwire::output::fit("abcdef", 4), "abc…");
/// assert_eq!(frostwire::output::fit("ab", 4), "ab  ");
/// ```
#[must_use]
pub fn fit(text: &str, width: usize) -> String {
    let count = text.chars().count();
    if count > width {
        let mut s: String = text.chars().take(width.saturating_sub(1)).collect();
        s.push('…');
        s
    } else {
        format!("{text}{}", " ".repeat(width - count))
    }
}
