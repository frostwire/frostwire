// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw icebridge`: the IceBridge identity (through `icebridge-rs`).
//!
//! An IceBridge node is known by an Ed25519 key whose node id (`SHA-1` of the public key) has
//! at least [`POW_BITS`] leading zero bits: a proof of work that makes identities costly to
//! mass-produce. The identity lives in `identity.dat`, in the same format as FrostWire for
//! Desktop and Android, so an identity can move between them. The background node uses this
//! identity after explicit activation with `fw icebridge start`.
//!
//! ```
//! use icebridge::identity_file::IdentityFile;
//! let summary = frostwire::icebridge::summarize(&IdentityFile::new([1; 32], [2; 32]), "x".into());
//! assert_eq!(summary.node_id.len(), 40);
//! assert_eq!(summary.public_key.len(), 64);
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::magnet::hex;
use icebridge::identity::{leading_zero_bits, node_id_of};
use icebridge::identity_file::IdentityFile;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

/// The proof-of-work bits FrostWire requires of an identity.
pub const POW_BITS: u32 = 20;

/// What `fw icebridge identity` reports (never the secret keys).
///
/// ```
/// let s = frostwire::icebridge::IdentitySummary { file: "/x".into(), public_key: "00".into(), x25519_public_key: "00".into(), node_id: "00".into(), pow_bits: 20, valid: true, created: false };
/// assert!(s.valid);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct IdentitySummary {
    /// The identity file.
    pub file: PathBuf,
    /// The Ed25519 public key, hex.
    pub public_key: String,
    /// The X25519 public key, hex.
    pub x25519_public_key: String,
    /// The DHT node id, hex.
    pub node_id: String,
    /// Leading zero bits of the node id.
    pub pow_bits: u32,
    /// Whether FrostWire peers accept it (at least [`POW_BITS`]).
    pub valid: bool,
    /// Whether this command created it.
    pub created: bool,
}

/// Summarizes an identity.
#[must_use]
pub fn summarize(id: &IdentityFile, file: PathBuf) -> IdentitySummary {
    let identity = id.identity();
    let node_id = node_id_of(identity.public());
    let bits = leading_zero_bits(&node_id);
    IdentitySummary {
        file,
        public_key: hex(identity.public()),
        x25519_public_key: hex(&id.x25519_public()),
        node_id: hex(&node_id),
        pow_bits: bits,
        valid: bits >= POW_BITS,
        created: false,
    }
}

/// Reads an identity file.
///
/// # Errors
/// [`ErrorCode::NotFound`] when it does not exist, [`ErrorCode::InvalidInput`] when it is not
/// an identity file.
///
/// ```
/// assert!(frostwire::icebridge::read(std::path::Path::new("/no/identity.dat")).is_err());
/// ```
pub fn read(path: &Path) -> Result<IdentitySummary> {
    let bytes = std::fs::read(path).map_err(|e| {
        FwError::io(&format!("reading {}", path.display()), &e)
            .with_hint("create one with `fw icebridge identity --create`")
    })?;
    let id = IdentityFile::decode(&bytes).ok_or_else(|| {
        FwError::invalid(format!(
            "{} is not an IceBridge identity file",
            path.display()
        ))
    })?;
    Ok(summarize(&id, path.to_path_buf()))
}

/// Mines a new identity with `bits` of proof of work and writes it to `path` (private).
///
/// # Errors
/// [`ErrorCode::Conflict`] when the file exists, [`ErrorCode::Internal`] without randomness,
/// [`ErrorCode::Io`] when it cannot be written.
pub fn create(path: &Path, bits: u32) -> Result<IdentitySummary> {
    if path.exists() {
        return Err(FwError::new(
            ErrorCode::Conflict,
            format!("{} already exists", path.display()),
        )
        .with_hint("an identity is never overwritten; move it away first"));
    }
    let mut start = [0u8; 32];
    let mut x = [0u8; 32];
    getrandom::fill(&mut start)
        .and_then(|()| getrandom::fill(&mut x))
        .map_err(|e| FwError::internal(format!("no system randomness: {e}")))?;
    let threads = std::thread::available_parallelism().map_or(1, std::num::NonZero::get);
    let seed = icebridge::miner::mine(bits, threads, &start)
        .ok_or_else(|| FwError::invalid(format!("{bits} bits of proof of work is too many")))?;
    let file = IdentityFile::new(seed, x);
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)
            .map_err(|e| FwError::io(&format!("creating {}", parent.display()), &e))?;
    }
    crate::paths::write_atomic(path, &file.encode(), true)?;
    let mut summary = summarize(&file, path.to_path_buf());
    summary.created = true;
    Ok(summary)
}
