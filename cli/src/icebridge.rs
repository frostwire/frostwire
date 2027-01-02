// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw icebridge`: the IceBridge identity (through `icebridge-rs`), and when the node runs.
//!
//! An IceBridge node is known by an Ed25519 key whose node id (`SHA-1` of the public key) has
//! at least [`POW_BITS`] leading zero bits: a proof of work that makes identities costly to
//! mass-produce. The identity lives in `identity.dat`, in the same format as FrostWire for
//! Desktop and Android, so an identity can move between them. The background node uses it.
//!
//! The node is on by default. [`Situation`] says when the engine may run it: not after
//! `fw icebridge stop`, not before the person was told ([`NOTICE`]), not without a VPN while
//! VPN-Drop protection is on, and not by default for someone whose transfers are I2P only.
//!
//! ```
//! use icebridge::identity_file::IdentityFile;
//! let summary = frostwire::icebridge::summarize(&IdentityFile::new([1; 32], [2; 32]), "x".into());
//! assert_eq!(summary.node_id.len(), 40);
//! assert_eq!(summary.public_key.len(), 64);
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::magnet::hex;
use crate::network::NetworkMode;
use crate::paths::{Home, write_atomic};
use crate::settings::Settings;
use icebridge::identity::{leading_zero_bits, node_id_of};
use icebridge::identity_file::IdentityFile;
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::net::{IpAddr, SocketAddr};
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

/// What a person is told once, before the default node sends its first packet.
pub const NOTICE: &str = "fw now runs an IceBridge node, FrostWire's peer-to-peer search: other peers see this computer's IP address and UDP port, it forwards their searches, and your fw searches go to them too. I2P does not cover it; with VPN-Drop protection on it waits for the VPN. To turn this off: fw icebridge stop";

/// What a person is told once, before the node lists what they seed.
pub const SHARING_NOTICE: &str = "IceBridge lists the public torrents you seed, so that other people can find and browse them: their names, sizes and hashes. Private, paused and I2P only transfers are never listed. To turn this off: fw settings set icebridge.share_seeding off";

/// The private loopback DHT (`127.0.0.1:port`) the default node joins instead of the public
/// one. A build from source starts no default node without it, so that tests and development
/// stay off public networks.
pub const BOOTSTRAP_ENV: &str = "FW_ICEBRIDGE_BOOTSTRAP";

/// Why the node does not run.
///
/// ```
/// use frostwire::icebridge::Waiting;
/// assert_eq!(serde_json::to_string(&Waiting::I2pOnly).unwrap(), "\"i2p_only\"");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Waiting {
    /// Turned off (`fw icebridge stop`, or `icebridge.enabled` off).
    Off,
    /// The person was not told yet; the next `fw start` does.
    Notice,
    /// New transfers are I2P only, so the node does not start by default.
    I2pOnly,
    /// VPN-Drop protection is on and no VPN is connected.
    Vpn,
    /// A build from source starts no public node by itself.
    SourceBuild,
    /// It is starting (the first time it mines an identity).
    Starting,
    /// It could not start; `fw logs` says why. It is tried again.
    Failed,
}

impl Waiting {
    /// The words shown to people.
    ///
    /// ```
    /// assert_eq!(frostwire::icebridge::Waiting::Off.label(), "turned off");
    /// ```
    #[must_use]
    pub fn label(self) -> &'static str {
        match self {
            Waiting::Off => "turned off",
            Waiting::Notice => "it starts after the next `fw start` tells you about it",
            Waiting::I2pOnly => "not started by default, as your transfers are I2P only",
            Waiting::Vpn => "waiting for the VPN (VPN-Drop protection)",
            Waiting::SourceBuild => "builds from source start no public node by themselves",
            Waiting::Starting => "starting",
            Waiting::Failed => "it could not start (see `fw logs`)",
        }
    }
}

/// What decides whether the node may run.
///
/// ```
/// use frostwire::{icebridge::{Situation, Waiting}, network::NetworkMode};
/// let fresh = Situation {
///     setting: None, configured: false, may_default: true,
///     default_network: NetworkMode::Mixed, told: false, vpn_blocked: false, local: false,
/// };
/// assert_eq!(fresh.waiting(), Some(Waiting::Notice));
/// assert_eq!(Situation { told: true, ..fresh }.waiting(), None);
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent facts the decision is made from"
)]
pub struct Situation {
    /// The `icebridge.enabled` setting, `None` when the person never chose.
    pub setting: Option<bool>,
    /// Whether a node was started by hand and its options are kept (`icebridge.json`).
    pub configured: bool,
    /// Whether this build may start a node nobody asked for.
    pub may_default: bool,
    /// The network of new transfers.
    pub default_network: NetworkMode,
    /// Whether the person was told ([`NOTICE`]).
    pub told: bool,
    /// Whether VPN-Drop protection holds traffic back.
    pub vpn_blocked: bool,
    /// Whether the node would stay on loopback.
    pub local: bool,
}

impl Situation {
    /// Why the node must not run, `None` when it may.
    #[must_use]
    pub fn waiting(self) -> Option<Waiting> {
        let chosen = self.setting == Some(true) || self.configured;
        if self.setting == Some(false) {
            Some(Waiting::Off)
        } else if !chosen && !self.may_default {
            Some(Waiting::SourceBuild)
        } else if !chosen && self.default_network == NetworkMode::I2pOnly {
            Some(Waiting::I2pOnly)
        } else if !chosen && !self.told {
            Some(Waiting::Notice)
        } else if self.vpn_blocked && !self.local {
            Some(Waiting::Vpn)
        } else {
            None
        }
    }
}

// RFC 2544 reserves 198.18.0.0/15 for benchmarking. Some proxies use it for fake IPs.
fn is_placeholder(ip: IpAddr) -> bool {
    matches!(ip.to_canonical(), IpAddr::V4(v4) if matches!(v4.octets(), [198, 18 | 19, ..]))
}

/// Explain an empty public bootstrap using the DNS answers sent to the DHT.
///
/// ```
/// use frostwire::icebridge::bootstrap_hint;
/// let answers = [("router.bittorrent.com", "198.18.0.1:6881".parse().unwrap())];
/// assert!(bootstrap_hint(Some(0), &answers).is_some());
/// ```
#[must_use]
pub fn bootstrap_hint(nodes: Option<usize>, answers: &[(&str, SocketAddr)]) -> Option<String> {
    if nodes != Some(0) {
        return None;
    }
    let (host, addr) = answers.iter().find(|(_, addr)| is_placeholder(addr.ip()))?;
    let ip = addr.ip().to_canonical();
    Some(format!(
        "DNS returned the placeholder address {ip} for {host}, which can prevent DHT discovery (see `fw skill`)."
    ))
}

/// The private bootstrap [`BOOTSTRAP_ENV`] names, when it is a loopback IPv4 address.
pub(crate) fn test_bootstrap() -> Option<std::net::SocketAddr> {
    std::env::var(BOOTSTRAP_ENV)
        .ok()?
        .parse::<std::net::SocketAddr>()
        .ok()
        .filter(|a| a.is_ipv4() && a.ip().is_loopback() && a.port() != 0)
}

/// Whether this build may start a node nobody asked for. A set but unusable
/// [`BOOTSTRAP_ENV`] means no, never the public network.
pub(crate) fn may_default() -> bool {
    if std::env::var_os(BOOTSTRAP_ENV).is_some() {
        test_bootstrap().is_some()
    } else {
        crate::reports::is_release_build()
    }
}

/// `icebridge.json`: the options of a node started by hand, and what it shares.
pub(crate) fn config_file(home: &Home) -> PathBuf {
    home.root().join("icebridge.json")
}

fn told_file(home: &Home) -> PathBuf {
    home.root().join("icebridge.told")
}

fn told_sharing_file(home: &Home) -> PathBuf {
    home.root().join("icebridge.told-sharing")
}

/// Says that the identity alone does not mean the node was stopped: it was made, or the node
/// turned off, by a version that records the choice in the settings.
pub(crate) fn recorded_file(home: &Home) -> PathBuf {
    home.root().join("icebridge.recorded")
}

/// Whether the home shows that `fw` 0.1 ran a node and the person stopped it: those versions
/// left only the identity. (An identity copied in from elsewhere reads the same.)
pub(crate) fn stopped_before(home: &Home) -> bool {
    home.identity_file().exists() && !config_file(home).exists() && !recorded_file(home).exists()
}

/// What the person was not told yet about the node that is going to run: [`NOTICE`] for the
/// default node, which may start from then on, and [`SHARING_NOTICE`] for any node, which may
/// then list what they seed.
#[must_use]
pub fn tell(home: &Home) -> Option<String> {
    let s = Settings::load(home).ok()?;
    let by_default = s.icebridge.enabled.is_none() && !config_file(home).exists();
    if s.icebridge.enabled == Some(false)
        || by_default && (!may_default() || s.i2p.default_network == NetworkMode::I2pOnly)
    {
        return None;
    }
    let once = |needed: bool, file: PathBuf, notice: &'static str| {
        (needed && !file.exists() && write_atomic(&file, b"", true).is_ok()).then_some(notice)
    };
    let notices: Vec<&str> = [
        once(by_default, told_file(home), NOTICE),
        once(
            s.icebridge.share_seeding.is_none(),
            told_sharing_file(home),
            SHARING_NOTICE,
        ),
    ]
    .into_iter()
    .flatten()
    .collect();
    (!notices.is_empty()).then(|| notices.join("\n"))
}

/// Whether the node may list what the person seeds: their choice, else once they were told.
pub(crate) fn shares_seeding(home: &Home) -> bool {
    Settings::load(home).is_ok_and(|s| {
        s.icebridge
            .share_seeding
            .unwrap_or_else(|| told_sharing_file(home).exists())
    })
}

/// Whether the person was told.
pub(crate) fn told(home: &Home) -> bool {
    told_file(home).exists()
}

/// Deletes what a node kept: its options and shared list, and that the person was told.
pub(crate) fn forget(home: &Home) -> Result<()> {
    for file in [config_file(home), told_file(home), told_sharing_file(home)] {
        match std::fs::remove_file(file) {
            Err(e) if e.kind() != std::io::ErrorKind::NotFound => {
                return Err(FwError::io("disabling IceBridge", &e));
            }
            _ => {}
        }
    }
    Ok(())
}

/// Saves the person's choice as the `icebridge.enabled` setting.
pub(crate) fn choose(home: &Home, on: bool) -> Result<()> {
    home.ensure()?;
    write_atomic(&recorded_file(home), b"", true)?;
    let mut s = crate::setup::current(home)?;
    s.icebridge.enabled = Some(on);
    s.save(home)
}

/// Turns the node off without an engine: the setting, and what it kept.
///
/// # Errors
/// [`ErrorCode::Io`] or [`ErrorCode::InvalidInput`] when the settings cannot be written.
///
/// ```
/// # let dir = tempfile::tempdir().unwrap();
/// let home = frostwire::paths::Home::at(dir.path());
/// frostwire::icebridge::turn_off(&home).unwrap();
/// let s = frostwire::settings::Settings::load(&home).unwrap();
/// assert_eq!(s.icebridge.enabled, Some(false));
/// ```
pub fn turn_off(home: &Home) -> Result<()> {
    choose(home, false)?;
    forget(home)
}
