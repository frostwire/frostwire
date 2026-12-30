// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Errors with stable, machine-readable codes and process exit codes.
//!
//! Every failure `fw` reports carries an [`ErrorCode`]: agents branch on the code (or on the
//! exit status), people read the message and the hint. The codes and exit statuses are part of
//! the stable interface documented in `docs/JSON.md`; a code is never renamed or renumbered.
//!
//! ```
//! use frostwire::error::{ErrorCode, FwError};
//!
//! let e = FwError::new(ErrorCode::DaemonNotRunning, "the FrostWire engine is not running")
//!     .with_hint("start it with `fw start`");
//! assert_eq!(e.code.exit_code(), 3);
//! assert_eq!(e.code.as_str(), "daemon_not_running");
//! assert_eq!(e.to_string(), "the FrostWire engine is not running");
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::fmt;

/// The kind of a failure. Serialized in `snake_case`; each one maps to a fixed exit status.
///
/// ```
/// use frostwire::error::ErrorCode;
/// assert_eq!(ErrorCode::NotFound.exit_code(), 4);
/// assert_eq!(serde_json::to_string(&ErrorCode::NotFound).unwrap(), "\"not_found\"");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Hash, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum ErrorCode {
    /// A bug or an unexpected condition (exit 1).
    Internal,
    /// The command line could not be parsed (exit 2).
    Usage,
    /// The command needs the background engine and it is not running (exit 3).
    DaemonNotRunning,
    /// A transfer, file, key or engine was not found (exit 4).
    NotFound,
    /// An argument or a value is not valid (exit 5).
    InvalidInput,
    /// A network request failed (exit 6).
    Network,
    /// Reading or writing a file failed (exit 7).
    Io,
    /// The request conflicts with the current state: already running, ambiguous id (exit 8).
    Conflict,
    /// Waiting took longer than allowed (exit 9).
    Timeout,
    /// VPN-Drop protection is on and no VPN is connected (exit 10).
    VpnRequired,
    /// No usable I2P router answers on the configured SAM address (exit 11).
    I2pUnavailable,
    /// The BitTorrent engine (libtorrent) refused the request (exit 12).
    Engine,
    /// The request is understood but not supported (yet) (exit 13).
    Unsupported,
}

impl ErrorCode {
    /// Every code, in exit-status order (for documentation and schema tests).
    ///
    /// ```
    /// use frostwire::error::ErrorCode;
    /// assert_eq!(ErrorCode::ALL.len(), 13);
    /// ```
    pub const ALL: [ErrorCode; 13] = [
        ErrorCode::Internal,
        ErrorCode::Usage,
        ErrorCode::DaemonNotRunning,
        ErrorCode::NotFound,
        ErrorCode::InvalidInput,
        ErrorCode::Network,
        ErrorCode::Io,
        ErrorCode::Conflict,
        ErrorCode::Timeout,
        ErrorCode::VpnRequired,
        ErrorCode::I2pUnavailable,
        ErrorCode::Engine,
        ErrorCode::Unsupported,
    ];

    /// The process exit status for this code (never 0).
    ///
    /// ```
    /// use frostwire::error::ErrorCode;
    /// assert_eq!(ErrorCode::Usage.exit_code(), 2);
    /// assert_eq!(ErrorCode::Unsupported.exit_code(), 13);
    /// ```
    #[must_use]
    pub const fn exit_code(self) -> u8 {
        match self {
            ErrorCode::Internal => 1,
            ErrorCode::Usage => 2,
            ErrorCode::DaemonNotRunning => 3,
            ErrorCode::NotFound => 4,
            ErrorCode::InvalidInput => 5,
            ErrorCode::Network => 6,
            ErrorCode::Io => 7,
            ErrorCode::Conflict => 8,
            ErrorCode::Timeout => 9,
            ErrorCode::VpnRequired => 10,
            ErrorCode::I2pUnavailable => 11,
            ErrorCode::Engine => 12,
            ErrorCode::Unsupported => 13,
        }
    }

    /// The `snake_case` name, as it appears in JSON.
    ///
    /// ```
    /// use frostwire::error::ErrorCode;
    /// assert_eq!(ErrorCode::I2pUnavailable.as_str(), "i2p_unavailable");
    /// ```
    #[must_use]
    pub const fn as_str(self) -> &'static str {
        match self {
            ErrorCode::Internal => "internal",
            ErrorCode::Usage => "usage",
            ErrorCode::DaemonNotRunning => "daemon_not_running",
            ErrorCode::NotFound => "not_found",
            ErrorCode::InvalidInput => "invalid_input",
            ErrorCode::Network => "network",
            ErrorCode::Io => "io",
            ErrorCode::Conflict => "conflict",
            ErrorCode::Timeout => "timeout",
            ErrorCode::VpnRequired => "vpn_required",
            ErrorCode::I2pUnavailable => "i2p_unavailable",
            ErrorCode::Engine => "engine",
            ErrorCode::Unsupported => "unsupported",
        }
    }
}

/// A failure: a code, a sentence for people and an optional hint saying what to do next.
///
/// ```
/// use frostwire::error::{ErrorCode, FwError};
/// let e = FwError::invalid("bad port");
/// assert_eq!(e.code, ErrorCode::InvalidInput);
/// assert!(e.hint.is_none());
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct FwError {
    /// The machine-readable kind.
    pub code: ErrorCode,
    /// What went wrong, one sentence.
    pub message: String,
    /// What to do about it, when there is something to do.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub hint: Option<String>,
}

impl FwError {
    /// An error with a code and a message.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// assert_eq!(FwError::new(ErrorCode::Io, "disk full").message, "disk full");
    /// ```
    pub fn new(code: ErrorCode, message: impl Into<String>) -> Self {
        FwError {
            code,
            message: message.into(),
            hint: None,
        }
    }

    /// The same error with a hint.
    ///
    /// ```
    /// use frostwire::error::FwError;
    /// let e = FwError::invalid("no").with_hint("try yes");
    /// assert_eq!(e.hint.as_deref(), Some("try yes"));
    /// ```
    #[must_use]
    pub fn with_hint(mut self, hint: impl Into<String>) -> Self {
        self.hint = Some(hint.into());
        self
    }

    /// An [`ErrorCode::InvalidInput`] error.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// assert_eq!(FwError::invalid("x").code, ErrorCode::InvalidInput);
    /// ```
    pub fn invalid(message: impl Into<String>) -> Self {
        FwError::new(ErrorCode::InvalidInput, message)
    }

    /// An [`ErrorCode::Internal`] error.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// assert_eq!(FwError::internal("x").code, ErrorCode::Internal);
    /// ```
    pub fn internal(message: impl Into<String>) -> Self {
        FwError::new(ErrorCode::Internal, message)
    }

    /// An [`ErrorCode::Io`] error about `what` (a path or an action), from an I/O error.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// let io = std::io::Error::new(std::io::ErrorKind::NotFound, "gone");
    /// let e = FwError::io("reading settings.json", &io);
    /// assert_eq!(e.code, ErrorCode::NotFound);
    /// assert!(e.message.contains("reading settings.json"));
    /// ```
    #[must_use]
    pub fn io(what: &str, err: &std::io::Error) -> Self {
        let code = if err.kind() == std::io::ErrorKind::NotFound {
            ErrorCode::NotFound
        } else {
            ErrorCode::Io
        };
        FwError::new(code, format!("{what}: {err}"))
    }

    /// The error for a command that needs the background engine when it is not running.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// let e = FwError::daemon_not_running();
    /// assert_eq!(e.code, ErrorCode::DaemonNotRunning);
    /// assert!(e.hint.unwrap().contains("fw start"));
    /// ```
    #[must_use]
    pub fn daemon_not_running() -> Self {
        FwError::new(
            ErrorCode::DaemonNotRunning,
            "the FrostWire engine is not running",
        )
        .with_hint("start it with `fw start` (it keeps transfers going in the background)")
    }

    /// The error for what VPN-Drop protection holds back while there is no VPN.
    ///
    /// ```
    /// use frostwire::error::{ErrorCode, FwError};
    /// let e = FwError::vpn_required();
    /// assert_eq!(e.code, ErrorCode::VpnRequired);
    /// assert!(e.hint.unwrap().contains("vpn_required off"));
    /// ```
    #[must_use]
    pub fn vpn_required() -> Self {
        FwError::new(
            ErrorCode::VpnRequired,
            "VPN-Drop protection is on and no VPN is connected",
        )
        .with_hint(
            "connect your VPN, or turn protection off with `fw settings set vpn_required off`",
        )
    }
}

impl fmt::Display for FwError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.message)
    }
}

impl std::error::Error for FwError {}

impl From<rlibtorrent::Error> for FwError {
    fn from(e: rlibtorrent::Error) -> Self {
        FwError::new(ErrorCode::Engine, format!("libtorrent: {e}"))
    }
}

impl From<serde_json::Error> for FwError {
    fn from(e: serde_json::Error) -> Self {
        FwError::new(ErrorCode::InvalidInput, format!("JSON: {e}"))
    }
}

/// The result type of the crate.
///
/// ```
/// fn half(n: u32) -> frostwire::error::Result<u32> {
///     if n % 2 == 0 { Ok(n / 2) } else { Err(frostwire::error::FwError::invalid("odd")) }
/// }
/// assert!(half(3).is_err());
/// ```
pub type Result<T> = std::result::Result<T, FwError>;
