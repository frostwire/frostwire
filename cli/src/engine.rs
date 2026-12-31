// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The BitTorrent engine: one libtorrent session (through `frostwire-rlibtorrent`) owned by
//! the background process, plus the records that let transfers survive restarts.
//!
//! Each transfer has `transfers/<id>.json` (where it saves, whether the user paused it, the
//! magnet link) and, once the metadata is known, `transfers/<id>.torrent`. When the engine
//! starts it prefers `<id>.fastresume` snapshots, falling back to normal file checking.
//!
//! ```
//! use frostwire::{engine::settings_pack, settings::Settings};
//! let mut s = Settings::default();
//! s.listen_interfaces = "127.0.0.1:0".into();
//! let pack = settings_pack(&s).unwrap();
//! assert_eq!(pack.get_str(rlibtorrent::settings::strings::LISTEN_INTERFACES).unwrap(), "127.0.0.1:0");
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::files::{FilesReport, Priority, Selection, TransferFile};
use crate::i2p_tracker::{FALLBACK, is_i2p, magnet_without, saved_without};
use crate::magnet::Magnet;
use crate::paths::{Home, write_atomic};
use crate::protocol::AddSource;
use crate::router::{Builtin, RouterKind, RouterStatus, Want};
use crate::seeding::{Overrides, SeedOptions, StopReason};
use crate::settings::Settings;
use crate::transfer::{IdMatch, Transfer, derive_state, eta, resolve_id};
use rlibtorrent::ResumeDataFlags;
use rlibtorrent::alert::AlertKind;
use rlibtorrent::manager::AlertListener;
use rlibtorrent::{
    AddTorrentParams, Alert, RemoveFlags, SessionManager, SettingsPack, TorrentFlags,
    TorrentHandle, settings,
};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::net::SocketAddr;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Condvar, Mutex, MutexGuard, PoisonError, RwLock};
use std::time::{Duration, Instant};

pub mod accounting;
mod limits;
mod sharing;

/// The user agent the engine announces.
///
/// ```
/// assert!(frostwire::engine::user_agent().starts_with("FrostWire CLI/"));
/// ```
#[must_use]
pub fn user_agent() -> String {
    format!(
        "FrostWire CLI/{} libtorrent/{}",
        env!("CARGO_PKG_VERSION"),
        rlibtorrent::libtorrent_version()
    )
}

/// The libtorrent settings for `fw`'s settings.
///
/// # Errors
/// [`ErrorCode::Engine`] when libtorrent refuses a setting.
///
/// ```
/// use frostwire::{engine::settings_pack, settings::Settings};
/// let mut s = Settings::default();
/// s.listen_port = 6881;
/// s.download_limit = 1024;
/// let pack = settings_pack(&s).unwrap();
/// assert_eq!(pack.get_str(rlibtorrent::settings::strings::LISTEN_INTERFACES).unwrap(), "0.0.0.0:6881,[::]:6881");
/// assert_eq!(pack.get_int(rlibtorrent::settings::ints::DOWNLOAD_RATE_LIMIT).unwrap(), 1024);
/// ```
pub fn settings_pack(s: &Settings) -> Result<SettingsPack> {
    settings_pack_with(s, None)
}

/// As [`settings_pack`], with the SAM address of the built-in I2P router once it is ready.
/// Until then libtorrent has no I2P, and I2P only transfers find no peers.
///
/// # Errors
/// As [`settings_pack`].
///
/// ```
/// use frostwire::{engine::settings_pack_with, settings::Settings};
/// use rlibtorrent::settings::{ints::I2P_PORT, strings::I2P_HOSTNAME};
/// let mut s = Settings::default();
/// s.i2p.enabled = true;
/// assert_eq!(settings_pack_with(&s, None).unwrap().get_str(I2P_HOSTNAME).unwrap(), "");
/// let pack = settings_pack_with(&s, Some("127.0.0.1:4000".parse().unwrap())).unwrap();
/// assert_eq!(pack.get_str(I2P_HOSTNAME).unwrap(), "127.0.0.1");
/// assert_eq!(pack.get_int(I2P_PORT).unwrap(), 4000);
/// ```
pub fn settings_pack_with(s: &Settings, builtin: Option<SocketAddr>) -> Result<SettingsPack> {
    let mut p = SettingsPack::new();
    let mask = rlibtorrent::AlertCategory::ERROR
        | rlibtorrent::AlertCategory::STATUS
        | rlibtorrent::AlertCategory::STORAGE;
    p.set_int(settings::ints::ALERT_MASK, i64::from(mask.bits()))?;
    let interfaces = if s.listen_interfaces.trim().is_empty() {
        format!("0.0.0.0:{0},[::]:{0}", s.listen_port)
    } else {
        s.listen_interfaces.trim().to_string()
    };
    p.set_str(settings::strings::LISTEN_INTERFACES, &interfaces)?;
    p.set_str(
        settings::strings::PEER_FINGERPRINT,
        &SessionManager::peer_fingerprint("FW"),
    )?;
    p.set_str(settings::strings::USER_AGENT, &user_agent())?;
    p.set_int(
        settings::ints::DOWNLOAD_RATE_LIMIT,
        i64::try_from(s.download_limit).unwrap_or(i64::MAX),
    )?;
    p.set_int(
        settings::ints::UPLOAD_RATE_LIMIT,
        i64::try_from(s.upload_limit).unwrap_or(i64::MAX),
    )?;
    p.set_int(
        settings::ints::CONNECTIONS_LIMIT,
        i64::from(s.max_connections),
    )?;
    p.set_bool(settings::bools::ENABLE_DHT, s.dht)?;
    p.set_bool(settings::bools::ENABLE_LSD, s.lsd)?;
    p.set_bool(settings::bools::ENABLE_UPNP, s.upnp)?;
    p.set_bool(settings::bools::ENABLE_NATPMP, s.natpmp)?;
    // Loopback peers (tests, a seed on the same machine) count as different peers.
    p.set_bool(settings::bools::ALLOW_MULTIPLE_CONNECTIONS_PER_IP, true)?;
    let sam = match s.i2p.router {
        _ if !s.i2p.enabled => None,
        RouterKind::External => Some((s.i2p.host.clone(), s.i2p.port)),
        RouterKind::Builtin => builtin.map(|a| (a.ip().to_string(), a.port())),
    };
    if let Some((host, port)) = sam {
        p.set_str(settings::strings::I2P_HOSTNAME, &host)?;
        p.set_int(settings::ints::I2P_PORT, i64::from(port))?;
        p.set_bool(settings::bools::ALLOW_I2P_MIXED, s.i2p.allow_mixed)?;
    } else {
        p.set_str(settings::strings::I2P_HOSTNAME, "")?;
    }
    Ok(p)
}

/// What the built-in router should do with settings `s`, while VPN-Drop protection holds traffic
/// back (`vpn_blocked`) or not. It asks the home router with UPnP only when `upnp` is on and
/// VPN-Drop protection is off: a mapping on the home router would publish the address that the
/// VPN hides.
///
/// ```
/// use frostwire::{engine::router_want, router::Want, settings::Settings};
/// let mut s = Settings::default();
/// assert_eq!(router_want(&s, false), Want::Off);
/// s.i2p.enabled = true;
/// s.vpn_required = true;
/// assert_eq!(router_want(&s, true), Want::NoVpn);
/// assert_eq!(router_want(&s, false), Want::On { reseed: true, share: 64 * 1024, upnp: false });
/// ```
#[must_use]
pub fn router_want(s: &Settings, vpn_blocked: bool) -> Want {
    if !uses_builtin(s) {
        Want::Off
    } else if vpn_blocked {
        Want::NoVpn
    } else {
        Want::On {
            reseed: s.i2p.reseed,
            share: s.i2p.share,
            upnp: s.upnp && !s.vpn_required,
        }
    }
}

fn uses_builtin(s: &Settings) -> bool {
    s.i2p.enabled && s.i2p.router == RouterKind::Builtin
}

/// The largest `.torrent` file `--delete-torrent` reads to check it.
const MAX_SOURCE_TORRENT: u64 = 64 * 1024 * 1024;

/// Deletes the `.torrent` file a transfer was added from, or the copy fw saved, only while it is
/// still that transfer's torrent: a regular file (not a link) whose info hash is `id`. A file
/// since replaced by something else is left alone.
fn delete_source_torrent(path: &Path, id: &str) -> bool {
    let Ok(meta) = std::fs::symlink_metadata(path) else {
        return false;
    };
    if !meta.file_type().is_file() || meta.len() > MAX_SOURCE_TORRENT {
        return false;
    }
    let Ok(bytes) = std::fs::read(path) else {
        return false;
    };
    let same = AddTorrentParams::from_bytes(&bytes).is_ok_and(|p| p.info_hash().to_hex() == id);
    same && std::fs::remove_file(path).is_ok()
}

/// Connects `peers` (`host:port`, already validated) to a transfer.
fn connect_peers(handle: &TorrentHandle, peers: &[String]) {
    for peer in peers {
        if let Ok((host, port)) = crate::input::parse_peer(peer) {
            let _ = handle.connect_peer(&host, port, 0, 0);
        }
    }
}

/// Reject a conflicting explicit network before adding peers to an existing torrent.
fn existing_download(
    handle: &TorrentHandle,
    peers: &[String],
    network: Option<crate::network::NetworkMode>,
) -> Result<AddResult> {
    let transfer = transfer_of(handle)?;
    if let Some(mode) = network
        && transfer.network != mode
    {
        return Err(FwError::invalid(format!(
            "this transfer already uses {}",
            transfer.network.name()
        ))
        .with_hint(format!(
            "change it explicitly with fw network {} {}",
            transfer.id,
            mode.name()
        )));
    }
    connect_peers(handle, peers);
    Ok(AddResult {
        added: false,
        transfer,
    })
}

/// The local `.torrent` file a transfer is added from, if any.
fn source_file(source: &AddSource) -> Option<PathBuf> {
    match source {
        AddSource::TorrentFile(path) => Some(path.clone()),
        AddSource::Magnet(_) => None,
    }
}

/// The torrent behind `source`: its parameters, magnet link and, for a file, its bytes.
fn read_source(source: &AddSource) -> Result<(AddTorrentParams, String, Option<Vec<u8>>)> {
    Ok(match source {
        AddSource::Magnet(uri) => {
            let m = Magnet::parse(uri)?;
            // libtorrent wants the lower-case scheme; the parsed form is normalized.
            let p = AddTorrentParams::from_magnet(&m.to_uri()).map_err(|e| {
                FwError::invalid(format!("libtorrent cannot read the magnet link: {e}"))
            })?;
            (p, m.to_uri(), None)
        }
        AddSource::TorrentFile(path) => {
            let bytes = std::fs::read(path)
                .map_err(|e| FwError::io(&format!("reading {}", path.display()), &e))?;
            let p = AddTorrentParams::from_bytes(&bytes).map_err(|e| {
                FwError::invalid(format!(
                    "{} is not a valid .torrent file: {e}",
                    path.display()
                ))
            })?;
            let magnet = p.torrent_info().map_or_default(|i| i.make_magnet_uri());
            (p, magnet, Some(bytes))
        }
    })
}

/// A new transfer's folder, pause, order and networks.
fn configure_new(
    params: &mut AddTorrentParams,
    dir: &Path,
    paused: bool,
    sequential: bool,
    network: crate::network::NetworkMode,
) -> Result<()> {
    params.set_save_path(&dir.to_string_lossy())?;
    if paused {
        let flags = (params.flags() | TorrentFlags::PAUSED) & !TorrentFlags::AUTO_MANAGED;
        params.set_flags(flags);
    }
    if sequential {
        params.set_flags(params.flags() | TorrentFlags::SEQUENTIAL_DOWNLOAD);
    }
    params.set_peer_networks(network.peer_networks());
    Ok(())
}

/// The persisted record of one transfer (`transfers/<id>.json`).
///
/// ```
/// let r: frostwire::engine::Record = serde_json::from_str(
///     r#"{"magnet":"magnet:?xt=urn:btih:00","save_dir":"/tmp","paused":false,"added_at":0}"#,
/// ).unwrap();
/// assert!(!r.paused && r.only.is_empty() && r.file_priorities.is_none() && !r.sequential);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent facts persisted as JSON"
)]
pub struct Record {
    /// The transfer's magnet link (used when no `.torrent` was saved yet).
    pub magnet: String,
    /// Where it saves.
    pub save_dir: PathBuf,
    /// Whether the user paused it.
    pub paused: bool,
    /// When it was added, Unix seconds.
    pub added_at: u64,
    /// The `--only` patterns it was added with.
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub only: Vec<String>,
    /// libtorrent's per-file priorities, once chosen (by `--only` or `fw priority`); `None`
    /// keeps libtorrent's default, and with `only` set means the metadata has not arrived.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub file_priorities: Option<Vec<u8>>,
    /// Whether pieces are downloaded in order.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub sequential: bool,
    /// The local `.torrent` file it was added from, for `fw rmtransfer --delete-torrent`.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub source: Option<PathBuf>,
    /// The networks it may use.
    #[serde(default, skip_serializing_if = "is_mixed")]
    pub network: crate::network::NetworkMode,
    /// Paused by fw because it is I2P only and I2P went off; resumed when I2P is back.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub i2p_hold: bool,
    /// Its own download limit, bytes per second (0: only the global limit).
    #[serde(default, skip_serializing_if = "is_zero")]
    pub download_limit: u64,
    /// Its own upload limit, bytes per second (0: only the global limit).
    #[serde(default, skip_serializing_if = "is_zero")]
    pub upload_limit: u64,
    /// Its own seeding choices, over the global settings.
    #[serde(default, skip_serializing_if = "is_no_override")]
    pub seeding: Overrides,
    /// Published by the person (`fw create-torrent --seed`): global limits leave it alone.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub published: bool,
    /// Resumed by hand after reaching a limit: no limit until one is set again.
    #[serde(default, skip_serializing_if = "std::ops::Not::not")]
    pub seed_waived: bool,
    /// Why it was stopped from seeding (and is paused), when `fw` did it.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub stop_reason: Option<StopReason>,
    /// Bytes uploaded, ever (libtorrent's own count is lost after a crash).
    #[serde(default, skip_serializing_if = "is_zero")]
    pub uploaded: u64,
    /// Milliseconds spent seeding, ever.
    #[serde(default, skip_serializing_if = "is_zero")]
    pub seeded_ms: u64,
}

fn is_no_override(o: &Overrides) -> bool {
    *o == Overrides::default()
}

#[expect(
    clippy::trivially_copy_pass_by_ref,
    reason = "serde's skip_serializing_if passes a reference"
)]
fn is_zero(n: &u64) -> bool {
    *n == 0
}

/// A limit for libtorrent, which takes `int` bytes per second (-1 or 0: none).
fn limit_for_libtorrent(bytes_per_second: u64) -> i32 {
    i32::try_from(bytes_per_second).unwrap_or(i32::MAX)
}

#[expect(
    clippy::trivially_copy_pass_by_ref,
    reason = "serde's skip_serializing_if passes a reference"
)]
fn is_mixed(mode: &crate::network::NetworkMode) -> bool {
    *mode == crate::network::NetworkMode::Mixed
}

/// The records of the transfers, `transfers/<id>.json`. Nothing else reads or writes those files,
/// so each is read once and then kept in memory: the seeding limits look at every record each
/// second. Changes go through [`Records::update`], so the alert thread and requests never lose
/// each other's edits.
struct Records {
    dir: PathBuf,
    /// What the files hold. Never locked while a file is read or written.
    kept: Mutex<HashMap<String, Arc<Record>>>,
    /// Held while a file is read, written or deleted.
    file: Mutex<()>,
}

impl Records {
    fn new(dir: PathBuf) -> Self {
        Records {
            dir,
            kept: Mutex::default(),
            file: Mutex::default(),
        }
    }

    fn path(&self, id: &str) -> PathBuf {
        self.dir.join(format!("{id}.json"))
    }

    fn kept(&self) -> MutexGuard<'_, HashMap<String, Arc<Record>>> {
        self.kept.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn file(&self) -> MutexGuard<'_, ()> {
        self.file.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn read(&self, id: &str) -> Option<Arc<Record>> {
        let kept = self.kept().get(id).cloned();
        kept.or_else(|| self.load(id, &self.file()))
    }

    fn load(&self, id: &str, _file: &MutexGuard<'_, ()>) -> Option<Arc<Record>> {
        if let Some(record) = self.kept().get(id) {
            return Some(Arc::clone(record));
        }
        let bytes = std::fs::read(self.path(id)).ok()?;
        let record: Arc<Record> = Arc::new(serde_json::from_slice(&bytes).ok()?);
        self.kept().insert(id.to_string(), Arc::clone(&record));
        Some(record)
    }

    fn write(&self, id: &str, record: Record) -> Result<()> {
        self.save(id, record, &self.file())
    }

    fn save(&self, id: &str, record: Record, _file: &MutexGuard<'_, ()>) -> Result<()> {
        std::fs::create_dir_all(&self.dir)
            .map_err(|e| FwError::io("creating the transfers folder", &e))?;
        let bytes = serde_json::to_vec_pretty(&record)
            .map_err(|e| FwError::internal(format!("encoding a transfer record: {e}")))?;
        write_atomic(&self.path(id), &bytes, true)?;
        self.kept().insert(id.to_string(), Arc::new(record));
        Ok(())
    }

    /// Applies `change` to the record of `id`, when there is one, and saves it. Returns whether
    /// it was saved.
    fn update(&self, id: &str, change: impl FnOnce(&mut Record)) -> bool {
        let file = self.file();
        let Some(record) = self.load(id, &file) else {
            return false;
        };
        let mut record = Record::clone(&record);
        change(&mut record);
        self.save(id, record, &file)
            .inspect_err(|e| crate::daemon_log!("saving the record of {id}: {e}"))
            .is_ok()
    }

    fn remove(&self, id: &str) {
        let _file = self.file();
        let _ = std::fs::remove_file(self.path(id));
        self.kept().remove(id);
    }
}

/// The priorities `--only` patterns give the files of `info`; `None` when no file matches.
fn only_priorities(patterns: &[String], info: &rlibtorrent::TorrentInfo) -> Option<Vec<u8>> {
    let files = info.files();
    let paths: Vec<String> = files
        .iter()
        .map(|f| crate::files::portable_path(&f.path))
        .collect();
    let mut priorities = crate::files::select(patterns, &paths);
    for (p, f) in priorities.iter_mut().zip(&files) {
        if f.flags & rlibtorrent::files::FLAG_PAD_FILE != 0 {
            *p = 0;
        }
    }
    priorities.iter().any(|&p| p > 0).then_some(priorities)
}

/// libtorrent's `metadata_received_alert` type id.
const METADATA_RECEIVED_ALERT: i32 = 45;

/// When a magnet's metadata arrives: saves its `.torrent` and applies pending `--only`
/// patterns before more than a few pieces of unwanted files are requested.
struct MetadataWatch {
    records: Arc<Records>,
    snapshots: Arc<ResumeWatch>,
}

/// Where fw saves its copy of a torrent that was added from a magnet link, a hash or a URL.
fn exported_torrent(id: &str) -> PathBuf {
    crate::paths::torrents_dir().join(format!("{id}.torrent"))
}

// Keep a user copy independent of the private restart cache. Never trust a
// peer-supplied path or replace a file already in the user's Downloads folder.
fn export_torrent(id: &str, bytes: &[u8]) {
    use std::io::Write;
    if std::fs::create_dir_all(crate::paths::torrents_dir()).is_err() {
        return;
    }
    let path = exported_torrent(id);
    let mut options = std::fs::OpenOptions::new();
    options.write(true).create_new(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(0o600);
    }
    if let Ok(mut file) = options.open(&path)
        && file.write_all(bytes).is_err()
    {
        drop(file);
        let _ = std::fs::remove_file(path);
    }
}

fn save_metadata(path: &Path, id: &str, bytes: &[u8]) {
    if write_atomic(path, bytes, true).is_ok() {
        export_torrent(id, bytes);
    }
}

impl AlertListener for MetadataWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![METADATA_RECEIVED_ALERT])
    }

    fn alert(&self, alert: &Alert) {
        let Some(h) = &alert.torrent else { return };
        let Ok(id) = h.info_hash().map(|i| i.to_hex()) else {
            return;
        };
        let torrent = self.records.dir.join(format!("{id}.torrent"));
        if !torrent.exists()
            && self.records.path(&id).exists()
            && let Some(bytes) = self.snapshots.torrent_file(h)
        {
            save_metadata(&torrent, &id, &bytes);
        }
        self.records.update(&id, |r| {
            if r.only.is_empty() || r.file_priorities.is_some() {
                return;
            }
            let Ok(Some(info)) = h.torrent_info() else {
                return;
            };
            // Nothing matched: download nothing rather than everything; `fw files` shows it.
            let priorities = only_priorities(&r.only, &info).unwrap_or_else(|| {
                crate::daemon_log!("--only matched no file of {id}; every file is skipped");
                vec![0; info.files().len()]
            });
            if h.prioritize_files(&priorities).is_ok() {
                r.file_priorities = Some(priorities);
            }
        });
    }
}

/// What `fw status` reports about the engine.
///
/// ```
/// let s = frostwire::engine::EngineStatus::example();
/// assert!(s.running);
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent facts reported as JSON"
)]
pub struct EngineStatus {
    /// Always `true` (a stopped engine answers nothing).
    pub running: bool,
    /// The engine's process id.
    pub pid: u32,
    /// The `fw` version.
    pub version: String,
    /// The libtorrent version.
    pub libtorrent_version: String,
    /// Seconds since the engine started.
    pub uptime_seconds: u64,
    /// The home directory.
    pub home: String,
    /// The default save folder.
    pub save_dir: String,
    /// The BitTorrent listen port (0 while not listening).
    pub listen_port: u16,
    /// Whether the DHT runs.
    pub dht_running: bool,
    /// Nodes in the DHT routing table.
    pub dht_nodes: u64,
    /// Number of transfers.
    pub transfers: usize,
    /// Session download speed, bytes per second.
    pub download_rate: u64,
    /// Session upload speed, bytes per second.
    pub upload_rate: u64,
    /// Whether VPN-Drop protection is on.
    pub vpn_required: bool,
    /// Whether BitTorrent is held back because VPN-Drop protection found no VPN.
    pub vpn_blocked: bool,
    /// Whether the session uses the I2P router.
    pub i2p_enabled: bool,
}

impl EngineStatus {
    /// A filled-in status for documentation and tests.
    ///
    /// ```
    /// assert_eq!(frostwire::engine::EngineStatus::example().transfers, 1);
    /// ```
    #[must_use]
    pub fn example() -> Self {
        EngineStatus {
            running: true,
            pid: 42,
            version: env!("CARGO_PKG_VERSION").into(),
            libtorrent_version: "2.1.0".into(),
            uptime_seconds: 5,
            home: "/home/me/.config/frostwire".into(),
            save_dir: "/home/me/Downloads/FrostWire".into(),
            listen_port: 6881,
            dht_running: true,
            dht_nodes: 120,
            transfers: 1,
            download_rate: 1000,
            upload_rate: 10,
            vpn_required: false,
            vpn_blocked: false,
            i2p_enabled: false,
        }
    }
}

/// The answer to an add.
///
/// ```
/// let r = frostwire::engine::AddResult { added: true, transfer: frostwire::transfer::Transfer::example() };
/// assert!(r.added);
/// ```
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct AddResult {
    /// `false` when the transfer already existed (it is returned as it is).
    pub added: bool,
    /// The transfer.
    pub transfer: Transfer,
}

/// The answer to a remove.
///
/// ```
/// let r = frostwire::engine::RemoveResult {
///     id: "ab".into(), name: "x".into(), files_deleted: false, torrent_deleted: None,
/// };
/// assert!(!r.files_deleted);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct RemoveResult {
    /// The removed transfer's id.
    pub id: String,
    /// Its name.
    pub name: String,
    /// Whether its files were deleted too.
    pub files_deleted: bool,
    /// The `.torrent` file it was added from, or the copy fw saved in `Downloads/Torrents`, when
    /// `--delete-torrent` deleted it.
    #[serde(default)]
    pub torrent_deleted: Option<PathBuf>,
}

fn now_secs() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

fn clamp_u64(v: i64) -> u64 {
    u64::try_from(v).unwrap_or(0)
}

fn clamp_u32(v: i32) -> u32 {
    u32::try_from(v).unwrap_or(0)
}

/// The error of a transfer that [`stopped_writing`], until libtorrent's alert says more.
const NOT_WRITTEN: &str = "its files can't be written";

/// Whether libtorrent gave up writing a download, for example because the disk is full. It sets
/// no error then: it only turns on upload mode, and tries again after about ten minutes. Nothing
/// here turns that mode on.
///
/// A complete transfer counts too: libtorrent has a piece once its hash is right, so the last
/// ones can fail to be written after it finished. [`Unwritten`] then checks its files again.
fn stopped_writing(state: crate::transfer::TransferState, flags: TorrentFlags) -> bool {
    use crate::transfer::TransferState as S;
    matches!(state, S::Downloading | S::Finished | S::Seeding)
        && flags.contains(TorrentFlags::UPLOAD_MODE)
}

/// Builds a [`Transfer`] from a torrent handle.
///
/// # Errors
/// [`ErrorCode::Engine`] when libtorrent cannot report the status.
pub fn transfer_of(handle: &TorrentHandle) -> Result<Transfer> {
    let s = handle.status()?;
    let id = s.info_hash.to_hex();
    let magnet = handle.make_magnet_uri().unwrap_or_default();
    let name = if s.name.is_empty() {
        Magnet::parse(&magnet)
            .ok()
            .and_then(|m| m.name)
            .unwrap_or_else(|| id.clone())
    } else {
        s.name
    };
    let total = clamp_u64(s.total_wanted);
    let done = clamp_u64(s.total_wanted_done);
    let rate = u64::from(clamp_u32(s.download_payload_rate));
    let mut state = derive_state(
        s.state,
        s.flags.contains(TorrentFlags::PAUSED),
        s.flags.contains(TorrentFlags::AUTO_MANAGED),
        &s.error,
    );
    let mut error = (!s.error.is_empty()).then(|| crate::output::single_line(&s.error));
    if stopped_writing(state, s.flags) {
        state = crate::transfer::TransferState::Error;
        error = Some(NOT_WRITTEN.into());
    }
    Ok(Transfer {
        id,
        name: crate::output::single_line(&name),
        state,
        progress: f64::from(s.progress.clamp(0.0, 1.0)),
        total_bytes: total,
        done_bytes: done,
        download_rate: rate,
        upload_rate: u64::from(clamp_u32(s.upload_payload_rate)),
        peers: clamp_u32(s.num_peers),
        seeds: clamp_u32(s.num_seeds),
        eta_seconds: if state == crate::transfer::TransferState::Downloading {
            eta(total, done, rate)
        } else {
            None
        },
        save_path: s.save_path.clone(),
        magnet,
        error,
        network: crate::network::NetworkMode::of(rlibtorrent::PeerNetworks::from_flags(s.flags)),
        download_limit: handle
            .download_limit()
            .ok()
            .and_then(|l| u64::try_from(l).ok())
            .unwrap_or(0),
        upload_limit: handle
            .upload_limit()
            .ok()
            .and_then(|l| u64::try_from(l).ok())
            .unwrap_or(0),
        stop_reason: None,
        sharing: crate::seeding::Sharing::default(),
    })
}

/// libtorrent's `cache_flushed_alert` type id.
const CACHE_FLUSHED_ALERT: i32 = 58;

/// How long [`Engine::settle`] waits for libtorrent to say a torrent's cache is on disk.
const SETTLE_TIMEOUT: Duration = Duration::from_secs(15);

/// Remembers which torrents libtorrent has reported flushed to disk.
#[derive(Default)]
struct FlushWatch {
    flushed: Mutex<std::collections::HashSet<String>>,
    changed: Condvar,
}

impl FlushWatch {
    fn lock(&self) -> std::sync::MutexGuard<'_, std::collections::HashSet<String>> {
        self.flushed
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }
}

impl AlertListener for FlushWatch {
    fn alert(&self, alert: &Alert) {
        let id = alert
            .torrent
            .as_ref()
            .and_then(|h| h.status().ok())
            .map(|s| s.info_hash.to_hex());
        if let Some(id) = id {
            self.lock().insert(id);
            self.changed.notify_all();
        }
    }

    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![CACHE_FLUSHED_ALERT])
    }
}

/// libtorrent's `file_error_alert` type id.
const FILE_ERROR_ALERT: i32 = 43;

/// How long [`FileErrors::wait`] waits for the alert that says why a write failed.
const FILE_ERROR_WAIT: Duration = Duration::from_millis(300);

/// Why a file of each transfer could not be read or written, by id. The first reason stays until
/// the transfer runs again: later ones, like failing to read a piece that was not written, are
/// its consequence.
#[derive(Default)]
struct FileErrors {
    first: Mutex<std::collections::HashMap<String, String>>,
    changed: Condvar,
}

impl FileErrors {
    fn lock(&self) -> std::sync::MutexGuard<'_, std::collections::HashMap<String, String>> {
        self.first
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }

    fn add(&self, id: String, error: String) {
        self.lock().entry(id).or_insert(error);
        self.changed.notify_all();
    }

    /// The first reason, waiting for it up to `limit`: libtorrent's status can show a failed
    /// write a moment before its alert arrives here.
    fn wait(&self, id: &str, limit: Duration) -> Option<String> {
        self.changed
            .wait_timeout_while(self.lock(), limit, |m| !m.contains_key(id))
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .0
            .get(id)
            .cloned()
    }

    /// Forgets the reasons of transfers that are not `stopped` (any more), as after libtorrent
    /// tried again by itself. New alerts wait meanwhile, so none is lost.
    fn keep(&self, stopped: impl Fn(&str) -> bool) {
        self.lock().retain(|id, _| stopped(id));
    }

    fn forget(&self, id: &str) {
        self.lock().remove(id);
    }
}

impl AlertListener for FileErrors {
    fn alert(&self, alert: &Alert) {
        if let AlertKind::FileError { filename, error } = &alert.kind
            && let Some(id) = alert.torrent.as_ref().and_then(|h| h.info_hash().ok())
        {
            self.add(id.to_hex(), format!("{error}: {filename}"));
        }
    }

    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![FILE_ERROR_ALERT])
    }
}

/// Checks the files of a complete transfer again when one of its last pieces could not be
/// written. libtorrent goes on counting it as complete, and would seed it.
struct Unwritten {
    seeds: Arc<sharing::Seeds>,
    snapshots: Arc<ResumeWatch>,
}

/// Whether libtorrent counts a transfer as complete although some of it was not written.
fn is_unwritten(h: &TorrentHandle) -> bool {
    h.status()
        .is_ok_and(|s| sharing::is_complete(&s) && s.flags.contains(TorrentFlags::UPLOAD_MODE))
}

/// Has libtorrent look again at what is on disk, when [`is_unwritten`].
fn check_unwritten(snapshots: &ResumeWatch, h: &TorrentHandle) -> bool {
    if !is_unwritten(h) {
        return false;
    }
    // Finished resume data would say that the pieces are there.
    let forgotten = snapshots.invalidate(h);
    let checked = h.force_recheck().map_err(FwError::from);
    for e in [forgotten.err(), checked.err()].into_iter().flatten() {
        crate::daemon_log!("checking a transfer that was not all written: {e}");
    }
    true
}

impl AlertListener for Unwritten {
    fn alert(&self, alert: &Alert) {
        if let Some(h) = &alert.torrent
            && check_unwritten(&self.snapshots, h)
        {
            self.seeds.not_finished(h);
        }
    }

    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![FILE_ERROR_ALERT])
    }
}

const PEER_INFO_ALERT: i32 = 100;

/// The latest `peer_info` answer of each transfer, by id.
#[derive(Default)]
struct PeerWatch {
    answers: Mutex<std::collections::HashMap<String, Vec<rlibtorrent::PeerInfo>>>,
    changed: Condvar,
}

impl PeerWatch {
    fn lock(
        &self,
    ) -> std::sync::MutexGuard<'_, std::collections::HashMap<String, Vec<rlibtorrent::PeerInfo>>>
    {
        self.answers
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }
}

impl AlertListener for PeerWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![PEER_INFO_ALERT])
    }

    fn alert(&self, alert: &Alert) {
        let (Some(h), AlertKind::PeerInfoList { peers }) = (&alert.torrent, &alert.kind) else {
            return;
        };
        let Ok(id) = h.info_hash().map(|i| i.to_hex()) else {
            return;
        };
        self.lock().insert(id, peers.clone());
        self.changed.notify_all();
    }
}

/// How long `fw peers` waits for libtorrent's answer.
const PEERS_TIMEOUT: Duration = Duration::from_secs(10);

const STORAGE_MOVED_ALERT: i32 = 33;
const STORAGE_MOVED_FAILED_ALERT: i32 = 34;

/// Outcomes of `move_storage`, by transfer id: the new folder, or why it failed. A move that
/// worked is written to the transfer's record, so the next start uses the new folder.
struct MoveWatch {
    records: Arc<Records>,
    outcomes: Mutex<std::collections::HashMap<String, std::result::Result<String, String>>>,
    changed: Condvar,
}

impl MoveWatch {
    fn lock(
        &self,
    ) -> std::sync::MutexGuard<
        '_,
        std::collections::HashMap<String, std::result::Result<String, String>>,
    > {
        self.outcomes
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }
}

impl AlertListener for MoveWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![STORAGE_MOVED_ALERT, STORAGE_MOVED_FAILED_ALERT])
    }

    fn alert(&self, alert: &Alert) {
        let Some(h) = &alert.torrent else { return };
        let Ok(id) = h.info_hash().map(|i| i.to_hex()) else {
            return;
        };
        let outcome = match &alert.kind {
            AlertKind::StorageMoved { path, .. } => {
                let dir = PathBuf::from(path);
                self.records.update(&id, |r| r.save_dir.clone_from(&dir));
                Ok(path.clone())
            }
            _ => Err(alert.message.clone()),
        };
        self.lock().insert(id, outcome);
        self.changed.notify_all();
    }
}

/// The answer to `fw move`.
///
/// ```
/// let r = frostwire::engine::MoveResult {
///     id: "ab".into(), name: "x".into(), from: "/a".into(), to: "/b".into(), moved: true,
/// };
/// assert!(r.moved);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct MoveResult {
    /// The transfer's id.
    pub id: String,
    /// Its name.
    pub name: String,
    /// The folder it was in.
    pub from: PathBuf,
    /// The folder it is in now.
    pub to: PathBuf,
    /// Whether anything moved (`false` when it already was there).
    pub moved: bool,
}

const TORRENT_FINISHED_ALERT: i32 = 26;
const SAVE_RESUME_DATA_ALERT: i32 = 37;
const SAVE_RESUME_DATA_FAILED_ALERT: i32 = 38;
const MAX_SNAPSHOT_BYTES: u64 = 32 * 1024 * 1024;

struct SaveState {
    id: String,
    flushing: bool,
    pending: usize,
    // Ignore replies to requests made before the last resume, including late replies.
    discard: usize,
    /// Whether it has [`FALLBACK`] because we added it, not its owner.
    fallback: bool,
}

/// The tier after every tracker of `list`.
fn next_tier(list: &[rlibtorrent::Tracker]) -> u8 {
    list.iter()
        .map(|t| t.tier)
        .max()
        .map_or(0, |m| m.saturating_add(1))
}

// A native handle's hash becomes zero on expiration. Unindex it before native
// removal, and only look up registered handles while the session is alive.
type LiveTransfers = std::collections::HashMap<TorrentHandle, SaveState>;

/// Coordinates cache-flush alerts, resume requests and atomic snapshot writes.
/// Only pause and shutdown callers wait, with one deadline for the entire batch.
/// Track exact handles: removing and re-adding the same hash creates a new generation.
struct ResumeWatch {
    dir: PathBuf,
    live: Mutex<LiveTransfers>,
    // Serialize invalidation with writes without holding the waiters' mutex during fsync.
    files: Mutex<()>,
    changed: Condvar,
}

impl ResumeWatch {
    fn path(&self, id: &str) -> PathBuf {
        self.dir.join(format!("{id}.fastresume"))
    }

    fn load(&self, id: &str) -> Option<AddTorrentParams> {
        use std::io::Read;
        let path = self.path(id);
        if !path.is_file() {
            return None;
        }
        let mut data = Vec::new();
        std::fs::File::open(path)
            .ok()?
            .take(MAX_SNAPSHOT_BYTES + 1)
            .read_to_end(&mut data)
            .ok()?;
        if data.len() as u64 > MAX_SNAPSHOT_BYTES {
            return None;
        }
        let params = AddTorrentParams::from_resume_data(&data).ok()?;
        (params.info_hash().to_hex() == id && params.torrent_info()?.info_hash().to_hex() == id)
            .then_some(params)
    }

    fn lock(&self) -> std::sync::MutexGuard<'_, LiveTransfers> {
        self.live
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }

    fn files(&self) -> std::sync::MutexGuard<'_, ()> {
        self.files
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }

    fn add(&self, manager: &SessionManager, params: &AddTorrentParams) -> Result<TorrentHandle> {
        // Register before an immediate finished alert can reach request().
        let mut live = self.lock();
        let h = manager.session().add_torrent(params)?;
        live.entry(h.clone()).or_insert_with(|| SaveState {
            id: params.info_hash().to_hex(),
            flushing: false,
            pending: 0,
            discard: 0,
            fallback: false,
        });
        drop(live);
        self.sync_fallback(&h);
        Ok(h)
    }

    /// Gives an I2P only transfer the fallback tracker while it has no I2P tracker of its own
    /// and is not known to be private, and takes it back otherwise.
    fn sync_fallback(&self, h: &TorrentHandle) {
        if let Err(e) = self.edit_trackers(h, |_| ()) {
            crate::daemon_log!("the I2P fallback tracker: {e}");
        }
    }

    /// Changes a transfer's own trackers, which never include the fallback, then does as
    /// [`Self::sync_fallback`]. Returns whether it has trackers.
    fn edit_trackers(
        &self,
        h: &TorrentHandle,
        edit: impl FnOnce(&mut Vec<rlibtorrent::Tracker>),
    ) -> Result<bool> {
        let mut live = self.lock();
        let mut list = h.trackers()?;
        let before = list.clone();
        let Some(state) = live.get_mut(h) else {
            return Ok(!list.is_empty());
        };
        if state.fallback {
            list.retain(|t| t.url != FALLBACK);
        }
        edit(&mut list);
        let needed = rlibtorrent::PeerNetworks::from_flags(h.flags()?)
            == rlibtorrent::PeerNetworks::I2pOnly
            && !list.iter().any(|t| is_i2p(&t.url))
            && h.torrent_info()?.is_none_or(|i| !i.is_private());
        if needed {
            list.push(rlibtorrent::Tracker {
                url: FALLBACK.into(),
                tier: next_tier(&list),
            });
        }
        if list != before {
            h.replace_trackers(&list)?;
        }
        if state.fallback && !needed {
            // Saves on their way still list it, and would no longer be cleaned.
            state.discard = state.pending;
        }
        state.fallback = needed;
        Ok(!list.is_empty())
    }

    /// The transfer's `.torrent`, which libtorrent makes with the trackers it has now.
    fn torrent_file(&self, h: &TorrentHandle) -> Option<Vec<u8>> {
        let bytes = h.torrent_file_with_hashes().ok()??.to_torrent_bytes();
        if self.has_fallback(h) {
            saved_without(&bytes)
        } else {
            Some(bytes)
        }
    }

    /// Whether the fallback tracker of this transfer is ours.
    fn has_fallback(&self, h: &TorrentHandle) -> bool {
        self.lock().get(h).is_some_and(|s| s.fallback)
    }

    fn request(&self, h: &TorrentHandle) {
        let mut live = self.lock();
        let Some(state) = live.get_mut(h) else { return };
        // A magnet without metadata has neither pieces nor a useful info dictionary.
        if !state.flushing && h.status().is_ok_and(|s| s.has_metadata) {
            state.flushing = h.flush_cache().is_ok();
        }
    }

    // Never block the dispatcher waiting for another alert. The native
    // FLUSH_DISK_CACHE flag alone queues I/O but does not wait for it.
    fn flushed(&self, h: &TorrentHandle) {
        let mut live = self.lock();
        let Some(state) = live.get_mut(h) else { return };
        if std::mem::take(&mut state.flushing) {
            if h.save_resume_data(ResumeDataFlags::SAVE_INFO_DICT).is_ok() {
                state.pending += 1;
            } else {
                self.changed.notify_all();
            }
        }
    }

    fn wait(&self, handle: Option<&TorrentHandle>) {
        let (_live, timeout) = self
            .changed
            .wait_timeout_while(self.lock(), Duration::from_secs(5), |live| {
                handle.map_or_else(
                    || live.values().any(|s| s.flushing || s.pending > 0),
                    |h| live.get(h).is_some_and(|s| s.flushing || s.pending > 0),
                )
            })
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        if timeout.timed_out() {
            crate::daemon_log!("timed out saving resume data");
        }
    }

    fn invalidate(&self, h: &TorrentHandle) -> Result<()> {
        let _files = self.files();
        if let Some(state) = self.lock().get_mut(h) {
            state.flushing = false;
            state.discard = state.pending;
            self.unlink(&state.id)?;
        }
        Ok(())
    }

    fn unlink(&self, id: &str) -> Result<()> {
        let path = self.path(id);
        if path.is_file() {
            std::fs::remove_file(&path).map_err(|e| FwError::io("invalidating resume data", &e))?;
            crate::paths::sync_parent(&path);
        }
        Ok(())
    }

    fn remove(
        &self,
        manager: &SessionManager,
        h: &TorrentHandle,
        id: &str,
        flags: RemoveFlags,
    ) -> Result<()> {
        let _files = self.files();
        let mut live = self.lock();
        // Native handle IDs (and thus Hash) expire with the torrent. Unindex first,
        // keeping registration and alert delivery excluded until removal completes.
        let state = live.remove(h);
        if let Err(e) = manager.session().remove_torrent(h, flags) {
            if let Some(state) = state {
                live.insert(h.clone(), state);
            }
            return Err(e.into());
        }
        drop(live);
        let _ = self.unlink(id);
        let _ = std::fs::remove_file(self.path(id).with_extension("fastresume.rejected"));
        self.changed.notify_all();
        Ok(())
    }
}

impl AlertListener for ResumeWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![
            CACHE_FLUSHED_ALERT,
            TORRENT_FINISHED_ALERT,
            SAVE_RESUME_DATA_ALERT,
            SAVE_RESUME_DATA_FAILED_ALERT,
            METADATA_RECEIVED_ALERT,
        ])
    }

    fn alert(&self, alert: &Alert) {
        let Some(h) = &alert.torrent else { return };
        if alert.type_id == CACHE_FLUSHED_ALERT {
            self.flushed(h);
            return;
        }
        if matches!(alert.kind, AlertKind::TorrentFinished) {
            self.request(h);
            return;
        }
        if alert.type_id == METADATA_RECEIVED_ALERT {
            // Only now it says whether it is private.
            self.sync_fallback(h);
            return;
        }
        let _files = self.files();
        let (id, fallback) = {
            let mut live = self.lock();
            let Some(state) = live.get_mut(h) else { return };
            if state.discard > 0 {
                state.discard -= 1;
                state.pending -= 1;
                self.changed.notify_all();
                return;
            }
            (state.id.clone(), state.fallback)
        };
        if let AlertKind::SaveResumeData { params } = &alert.kind {
            let result = params
                .write_resume_data()
                .map_err(FwError::from)
                .and_then(|data| {
                    if fallback {
                        saved_without(&data)
                            .ok_or_else(|| FwError::internal("unreadable resume data"))
                    } else {
                        Ok(data)
                    }
                })
                .and_then(|data| write_atomic(&self.path(&id), &data, true));
            if let Err(e) = result {
                crate::daemon_log!("saving resume data for {id}: {e}");
            }
        } else {
            crate::daemon_log!("libtorrent could not save resume data for {id}");
        }
        if let Some(state) = self.lock().get_mut(h) {
            state.pending = state.pending.saturating_sub(1);
            self.changed.notify_all();
        }
    }
}

/// How long the engine waits before it tries a failed BitTorrent port again; each further try
/// waits twice as long, up to [`LISTEN_RETRY_MAX`].
pub const LISTEN_RETRY: Duration = Duration::from_secs(2);

/// The longest wait between two tries to open the BitTorrent port.
pub const LISTEN_RETRY_MAX: Duration = Duration::from_secs(60);

const LISTEN_FAILED_ALERT: i32 = 48;

/// Logs why libtorrent could not open a port.
struct ListenWatch;

impl AlertListener for ListenWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![LISTEN_FAILED_ALERT])
    }

    fn alert(&self, alert: &Alert) {
        crate::daemon_log!("no BitTorrent port: {}", alert.message);
    }
}

/// When to try the BitTorrent port again.
struct ListenRetry {
    at: Instant,
    wait: Duration,
}

impl ListenRetry {
    fn new() -> Self {
        ListenRetry {
            at: Instant::now() + LISTEN_RETRY,
            wait: LISTEN_RETRY,
        }
    }
}

/// The running engine.
pub struct Engine {
    // Serializes creation/removal of the record and the corresponding native handle.
    membership: Mutex<()>,
    accounting: Mutex<accounting::Ledger>,
    home: Home,
    settings: Arc<Mutex<Settings>>,
    manager: RwLock<Option<SessionManager>>,
    started: Instant,
    vpn_blocked: Arc<AtomicBool>,
    seeds: Arc<sharing::Seeds>,
    /// Whether the session was really paused for `vpn_blocked`.
    vpn_held: Mutex<bool>,
    flushes: Arc<FlushWatch>,
    snapshots: Arc<ResumeWatch>,
    records: Arc<Records>,
    moves: Arc<MoveWatch>,
    peer_answers: Arc<PeerWatch>,
    file_errors: Arc<FileErrors>,
    router: Builtin,
    /// The built-in router's SAM address as libtorrent knows it. Held while that changes.
    router_sam: Mutex<Option<SocketAddr>>,
    listen_retry: Mutex<ListenRetry>,
}

impl Engine {
    /// Starts a session with the settings in `home` and adds back the saved transfers.
    ///
    /// # Errors
    /// [`ErrorCode::Engine`] when libtorrent cannot start, [`ErrorCode::Io`] when the home
    /// cannot be created.
    pub fn start(home: Home) -> Result<Self> {
        home.ensure()?;
        let s = Settings::load(&home)?;
        let manager = SessionManager::start(&settings_pack(&s)?)?;
        let flushes = Arc::new(FlushWatch::default());
        manager.add_listener(flushes.clone());
        let snapshots = Arc::new(ResumeWatch {
            dir: home.transfers_dir(),
            live: Mutex::default(),
            files: Mutex::new(()),
            changed: Condvar::new(),
        });
        manager.add_listener(snapshots.clone());
        let records = Arc::new(Records::new(home.transfers_dir()));
        manager.add_listener(Arc::new(MetadataWatch {
            records: Arc::clone(&records),
            snapshots: Arc::clone(&snapshots),
        }));
        let moves = Arc::new(MoveWatch {
            records: Arc::clone(&records),
            outcomes: Mutex::default(),
            changed: Condvar::new(),
        });
        manager.add_listener(moves.clone());
        manager.add_listener(Arc::new(ListenWatch));
        let peer_answers = Arc::new(PeerWatch::default());
        manager.add_listener(peer_answers.clone());
        let file_errors = Arc::new(FileErrors::default());
        manager.add_listener(file_errors.clone());
        let settings = Arc::new(Mutex::new(s));
        let vpn_blocked = Arc::new(AtomicBool::new(false));
        let seeds = Arc::new(sharing::Seeds::new(
            Arc::clone(&records),
            Arc::clone(&snapshots),
            Arc::clone(&settings),
            Arc::clone(&vpn_blocked),
        ));
        manager.add_listener(Arc::new(sharing::FinishWatch(Arc::clone(&seeds))));
        manager.add_listener(Arc::new(Unwritten {
            seeds: Arc::clone(&seeds),
            snapshots: Arc::clone(&snapshots),
        }));
        let mut ledger = accounting::Ledger::load(&home)?;
        seeds.budget_blocked.store(
            ledger
                .report(
                    &settings.lock().unwrap_or_else(PoisonError::into_inner),
                    now_secs(),
                )
                .blocked,
            Ordering::SeqCst,
        );
        let engine = Engine {
            membership: Mutex::new(()),
            accounting: Mutex::new(ledger),
            seeds,
            peer_answers,
            file_errors,
            snapshots,
            records,
            moves,
            router: Builtin::new(home.i2p_dir()),
            router_sam: Mutex::new(None),
            listen_retry: Mutex::new(ListenRetry::new()),
            home,
            settings,
            manager: RwLock::new(Some(manager)),
            started: Instant::now(),
            vpn_blocked,
            vpn_held: Mutex::new(false),
            flushes,
        };
        // With VPN-Drop protection on, decide before any transfer is re-added: without a VPN
        // the session is paused first, so restored transfers never announce in the clear.
        engine.vpn_tick(None);
        if let Err(e) = engine.apply_ip_filter() {
            crate::daemon_log!("the IP filter was not applied: {e}");
        }
        engine.restore();
        engine.sample_usage(true, true)?;
        Ok(engine)
    }

    fn with<T>(&self, f: impl FnOnce(&SessionManager) -> Result<T>) -> Result<T> {
        let guard = self
            .manager
            .read()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        match guard.as_ref() {
            Some(m) => f(m),
            None => Err(FwError::new(ErrorCode::Engine, "the engine is stopping")),
        }
    }

    fn settings(&self) -> Settings {
        self.settings
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .clone()
    }

    fn torrent_path(&self, id: &str) -> PathBuf {
        self.home.transfers_dir().join(format!("{id}.torrent"))
    }

    fn read_record(&self, id: &str) -> Option<Arc<Record>> {
        self.records.read(id)
    }

    /// Adds a saved transfer back with its record's folder, pause, order, file choices and
    /// networks (which libtorrent reads only when a torrent is added).
    fn add_saved(
        &self,
        id: &str,
        record: &Record,
        mut p: AddTorrentParams,
        paused: bool,
    ) -> Result<TorrentHandle> {
        p.set_save_path(&record.save_dir.to_string_lossy())?;
        let flags = if paused {
            (p.flags() | TorrentFlags::PAUSED) & !TorrentFlags::AUTO_MANAGED
        } else {
            (p.flags() | TorrentFlags::AUTO_MANAGED) & !TorrentFlags::PAUSED
        };
        // Saved after a failed write: try again now.
        let flags = flags & !TorrentFlags::UPLOAD_MODE;
        self.file_errors.forget(id);
        p.set_flags(if record.sequential {
            flags | TorrentFlags::SEQUENTIAL_DOWNLOAD
        } else {
            flags & !TorrentFlags::SEQUENTIAL_DOWNLOAD
        });
        p.set_peer_networks(record.network.peer_networks());
        if let Some(priorities) = &record.file_priorities {
            p.set_file_priorities(priorities);
        } else if !record.only.is_empty()
            && let Some(info) = p.torrent_info()
        {
            // The metadata arrived but the engine stopped before applying --only.
            let priorities =
                only_priorities(&record.only, &info).unwrap_or_else(|| vec![0; info.files().len()]);
            p.set_file_priorities(&priorities);
            self.records
                .update(id, |r| r.file_priorities = Some(priorities.clone()));
        }
        let h = self.with(|m| self.snapshots.add(m, &p))?;
        if record.download_limit > 0 {
            let _ = h.set_download_limit(limit_for_libtorrent(record.download_limit));
        }
        if record.upload_limit > 0 {
            let _ = h.set_upload_limit(limit_for_libtorrent(record.upload_limit));
        }
        Ok(h)
    }

    /// Adds back every saved transfer; a record that cannot be added is logged and skipped.
    fn restore(&self) {
        let Ok(entries) = std::fs::read_dir(self.home.transfers_dir()) else {
            return;
        };
        for entry in entries.flatten() {
            let path = entry.path();
            if path.extension().and_then(|e| e.to_str()) != Some("json") {
                continue;
            }
            let Some(id) = path
                .file_stem()
                .and_then(|s| s.to_str())
                .map(str::to_string)
            else {
                continue;
            };
            let Some(record) = self.read_record(&id) else {
                crate::daemon_log!("skipping unreadable record {}", path.display());
                continue;
            };
            let expired = record.seeding.deadline.is_some_and(|end| now_secs() >= end);
            if expired && (!record.paused || record.stop_reason == Some(StopReason::Swarm)) {
                self.records.update(&id, |r| {
                    r.paused = true;
                    r.stop_reason = Some(StopReason::Deadline);
                });
            }
            // Fail closed: an I2P only transfer never starts while I2P is off.
            let held = record.network == crate::network::NetworkMode::I2pOnly
                && !record.paused
                && !self.settings().i2p.enabled;
            if held && !record.i2p_hold {
                self.records.update(&id, |r| r.i2p_hold = true);
            }
            let add = |p: AddTorrentParams, paused: bool| {
                self.add_saved(&id, &record, p, paused || held || expired)
                    .map(|_| ())
            };
            let path = self.snapshots.path(&id);
            if path.is_file() {
                if let Some(params) = self.snapshots.load(&id) {
                    // Consume before starting: a crash must never hide newer pieces on disk.
                    if !record.paused
                        && let Err(e) = self.snapshots.unlink(&id)
                    {
                        crate::daemon_log!("could not invalidate {id}: {e}");
                        // Keep the transfer visible but do not advance behind a stale map.
                        if add(params, true).is_ok() {
                            continue;
                        }
                    } else if add(params, record.paused).is_ok() {
                        continue;
                    }
                }
                crate::daemon_log!("rejected resume data for {id}; using original source");
                let _ = std::fs::rename(&path, path.with_extension("fastresume.rejected"));
            }
            let result = AddTorrentParams::from_file(self.torrent_path(&id))
                .or_else(|_| AddTorrentParams::from_magnet(&record.magnet))
                .map_err(FwError::from)
                .and_then(|p| add(p, record.paused));
            if let Err(e) = result {
                crate::daemon_log!("could not restore {id}: {e}");
            }
        }
    }

    /// The engine's status.
    ///
    /// # Errors
    /// [`ErrorCode::Engine`] while the engine stops.
    pub fn status(&self) -> Result<EngineStatus> {
        let s = self.settings();
        self.with(|m| {
            let stats = m.stats();
            Ok(EngineStatus {
                running: true,
                pid: std::process::id(),
                version: env!("CARGO_PKG_VERSION").into(),
                libtorrent_version: rlibtorrent::libtorrent_version(),
                uptime_seconds: self.started.elapsed().as_secs(),
                home: self.home.root().display().to_string(),
                save_dir: s.save_dir.display().to_string(),
                listen_port: m.session().listen_port(),
                dht_running: m.session().is_dht_running(),
                dht_nodes: clamp_u64(stats.dht_nodes),
                transfers: m.session().torrents().len(),
                download_rate: clamp_u64(stats.download_rate),
                upload_rate: clamp_u64(stats.upload_rate),
                vpn_required: s.vpn_required,
                vpn_blocked: self.vpn_blocked.load(Ordering::SeqCst),
                i2p_enabled: s.i2p.enabled,
            })
        })
    }

    /// Adds a transfer (or returns the existing one with the same info hash).
    ///
    /// # Errors
    /// [`ErrorCode::InvalidInput`] for an unreadable torrent, [`ErrorCode::Engine`] when
    /// libtorrent refuses it.
    pub fn add(
        &self,
        source: &AddSource,
        save_dir: Option<&Path>,
        peers: &[String],
        paused: bool,
        selection: &Selection,
    ) -> Result<AddResult> {
        self.add_seeding(
            source,
            save_dir,
            peers,
            paused,
            selection,
            &SeedOptions::default(),
            false,
        )
    }

    /// As [`Engine::add`], with the transfer's own seeding limits, and `published` for what the
    /// person shares themselves (`fw create-torrent --seed`), which the global limits do not
    /// stop. Both also apply to a transfer that already exists.
    ///
    /// # Errors
    /// As [`Engine::add`].
    #[expect(
        clippy::too_many_arguments,
        reason = "one request's fields, as the protocol carries them"
    )]
    pub fn add_seeding(
        &self,
        source: &AddSource,
        save_dir: Option<&Path>,
        peers: &[String],
        paused: bool,
        selection: &Selection,
        seeding: &SeedOptions,
        published: bool,
    ) -> Result<AddResult> {
        self.vpn_guard()?;
        crate::files::check_patterns(&selection.only)?;
        let (mut params, magnet, bytes) = read_source(source)?;
        let id = params.info_hash().to_hex();
        let _membership = self
            .membership
            .lock()
            .unwrap_or_else(PoisonError::into_inner);
        if let Some(existing) = self.with(|m| Ok(m.session().find_torrent(params.info_hash())))? {
            if seeding.new_only {
                return Err(FwError::new(
                    ErrorCode::Conflict,
                    "transfer already exists; use fw limit to adjust it",
                ));
            }
            let mut result = existing_download(&existing, peers, selection.network)?;
            if !seeding.is_empty() || published {
                self.change_seeding(&existing, &id, seeding, published)?;
            }
            result.transfer = self.view(&existing)?;
            return Ok(result);
        }
        let mut own = Overrides::default();
        own.apply(seeding);
        let dir = save_dir.map_or_else(|| self.settings().save_dir, Path::to_path_buf);
        std::fs::create_dir_all(&dir)
            .map_err(|e| FwError::io(&format!("creating {}", dir.display()), &e))?;
        let mut file_priorities = None;
        if !selection.only.is_empty()
            && let Some(info) = params.torrent_info()
        {
            let priorities = only_priorities(&selection.only, &info).ok_or_else(|| {
                FwError::invalid(format!(
                    "--only matches none of the {} files of {}",
                    info.num_files(),
                    info.name()
                ))
                .with_hint("see its files with `fw torrent-info <file>`")
            })?;
            params.set_file_priorities(&priorities);
            file_priorities = Some(priorities);
        }
        let network = selection
            .network
            .unwrap_or(self.settings().i2p.default_network);
        if network == crate::network::NetworkMode::I2pOnly && !paused {
            self.i2p_guard()?;
        }
        configure_new(&mut params, &dir, paused, selection.sequential, network)?;
        for peer in peers {
            let (host, port) = crate::input::parse_peer(peer)?;
            params.add_peer(&host, port)?;
        }
        if let Some(bytes) = &bytes {
            std::fs::create_dir_all(self.home.transfers_dir())
                .map_err(|e| FwError::io("creating the transfers folder", &e))?;
            write_atomic(&self.torrent_path(&id), bytes, true)?;
        }
        self.records.write(
            &id,
            Record {
                magnet,
                save_dir: dir,
                paused,
                added_at: now_secs(),
                only: selection.only.clone(),
                file_priorities,
                sequential: selection.sequential,
                source: source_file(source),
                network,
                i2p_hold: false,
                download_limit: 0,
                upload_limit: 0,
                seeding: own,
                published,
                seed_waived: false,
                stop_reason: None,
                uploaded: 0,
                seeded_ms: 0,
            },
        )?;
        let handle = match self.with(|m| self.snapshots.add(m, &params)) {
            Ok(h) => h,
            Err(e) => {
                // Nothing to restore at the next start for a transfer that was never added.
                self.records.remove(&id);
                let _ = std::fs::remove_file(self.torrent_path(&id));
                return Err(e);
            }
        };
        if let (AddSource::TorrentFile(path), Some(data)) = (source, bytes)
            && path.starts_with(self.home.incoming_dir())
        {
            export_torrent(&id, &data);
        }
        connect_peers(&handle, peers);
        Ok(AddResult {
            added: true,
            transfer: self.view(&handle)?,
        })
    }

    /// [`transfer_of`] with what only the record knows: seeding counts, limits, stop reason.
    fn view(&self, h: &TorrentHandle) -> Result<Transfer> {
        let mut t = transfer_of(h)?;
        if self.snapshots.has_fallback(h) {
            t.magnet = magnet_without(&t.magnet);
        }
        self.seeds.describe(h, &mut t);
        if t.state == crate::transfer::TransferState::Error {
            let limit = if t.error.as_deref() == Some(NOT_WRITTEN) {
                FILE_ERROR_WAIT
            } else {
                Duration::ZERO
            };
            t.error = self.file_errors.wait(&t.id, limit).or(t.error);
        }
        Ok(t)
    }

    /// Lets libtorrent run a transfer, writing again if a failed write had stopped that.
    fn run(&self, h: &TorrentHandle, id: &str) -> Result<()> {
        self.file_errors.forget(id);
        check_unwritten(&self.snapshots, h);
        h.unset_flags(TorrentFlags::UPLOAD_MODE)?;
        h.set_flags(TorrentFlags::AUTO_MANAGED)?;
        h.resume()?;
        Ok(())
    }

    /// Applies seeding changes to a transfer that exists, starting it again when the new limits
    /// no longer stop it, or stopping it when they do.
    fn change_seeding(
        &self,
        h: &TorrentHandle,
        id: &str,
        change: &SeedOptions,
        published: bool,
    ) -> Result<()> {
        {
            let _gate = self.seeds.gate();
            let original = self
                .read_record(id)
                .ok_or_else(|| FwError::new(ErrorCode::NotFound, "missing transfer"))?;
            if change.deadline.is_some()
                && (original.stop_reason != Some(StopReason::NoSeed)
                    || original.seeding.publish != Some(false)
                    || !original.paused
                    || !h.status().is_ok_and(|s| sharing::is_complete(&s)))
            {
                return Err(FwError::new(
                    ErrorCode::Conflict,
                    "transfer changed before preservation",
                ));
            }
            let failure = || FwError::new(ErrorCode::Io, "could not save seeding choices");
            if !self.records.update(id, |r| {
                if r.seeding.apply(change) {
                    r.seed_waived = false;
                }
                r.published |= published;
            }) {
                return Err(failure());
            }
            if original.stop_reason.is_some()
                && !original.i2p_hold
                && (original.network != crate::network::NetworkMode::I2pOnly
                    || self.settings().i2p.enabled)
                && (!SeedOptions {
                    publish: None,
                    ..*change
                }
                .is_empty()
                    || published)
            {
                if let Some(reason) = self.seeds.reached(h) {
                    if !self.records.update(id, |r| r.stop_reason = Some(reason)) {
                        return Err(failure());
                    }
                } else {
                    self.restart_locked(h, id)?;
                }
            }
        }
        self.seeds.check(h, None);
        Ok(())
    }

    /// Starts again a transfer that a limit had stopped.
    fn restart(&self, h: &TorrentHandle, id: &str) -> Result<()> {
        let _gate = self.seeds.gate();
        self.restart_locked(h, id)
    }

    fn restart_locked(&self, h: &TorrentHandle, id: &str) -> Result<()> {
        self.snapshots.invalidate(h)?;
        self.records.update(id, |r| {
            r.paused = false;
            r.stop_reason = None;
        });
        self.run(h, id)
    }

    /// Sets a transfer's own seeding limits; see [`SeedOptions`]. Kept across restarts.
    ///
    /// # Errors
    /// As [`Engine::get`].
    pub fn set_seeding(&self, id: &str, change: &SeedOptions) -> Result<Transfer> {
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        self.change_seeding(&h, &t.id, change, false)?;
        self.view(&h)
    }

    /// Counts what every transfer uploaded and seeded up to `now`, and stops those that reached
    /// a limit. The engine calls it once a second; a test may give it its own clock.
    pub fn seed_tick(&self, now: Instant) {
        let handles = self.handles().unwrap_or_default();
        for h in &handles {
            self.seeds.check(h, Some(now));
        }
        if let Err(e) = self.sample_usage(false, false) {
            crate::daemon_log!("accounting: {}", e.message);
        }
        self.file_errors.keep(|id| {
            handles
                .iter()
                .find(|h| h.info_hash().is_ok_and(|i| i.to_hex() == id))
                .and_then(|h| h.status().ok())
                .is_some_and(|s| !s.error.is_empty() || s.flags.contains(TorrentFlags::UPLOAD_MODE))
        });
    }

    /// The transfers being seeded to the open network, by id: running, complete and not I2P only.
    pub(crate) fn open_seeds(&self, list_by_default: bool) -> Vec<(String, TorrentHandle)> {
        let seeding = |h: &TorrentHandle| {
            let t = transfer_of(h).ok()?;
            let r = self.read_record(&t.id)?;
            (r.seeding.publish.unwrap_or(list_by_default)
                && !self.seeds.policy(&r).no_seed
                && !self.seeds.budget_blocked.load(Ordering::SeqCst)
                && t.state == crate::transfer::TransferState::Seeding
                && t.network != crate::network::NetworkMode::I2pOnly)
                .then_some(t.id)
        };
        self.handles()
            .unwrap_or_default()
            .into_iter()
            .filter_map(|h| Some((seeding(&h)?, h)))
            .collect()
    }

    fn handles(&self) -> Result<Vec<TorrentHandle>> {
        self.with(|m| Ok(m.session().torrents()))
    }

    fn find(&self, prefix: &str) -> Result<TorrentHandle> {
        let handles = self.handles()?;
        let ids: Vec<String> = handles
            .iter()
            .map(|h| h.info_hash().map_or_default(|i| i.to_hex()))
            .collect();
        match resolve_id(prefix, ids.iter().map(String::as_str)) {
            IdMatch::One(id) => {
                let index = ids.iter().position(|i| *i == id).unwrap_or_default();
                handles
                    .into_iter()
                    .nth(index)
                    .ok_or_else(|| FwError::internal("transfer vanished"))
            }
            IdMatch::None => Err(FwError::new(
                ErrorCode::NotFound,
                format!("no transfer has the id `{prefix}`"),
            )
            .with_hint("list the transfers and their ids with `fw transfers`")),
            IdMatch::Ambiguous(many) => Err(FwError::new(
                ErrorCode::Conflict,
                format!("`{prefix}` matches {} transfers", many.len()),
            )
            .with_hint("type more characters of the id")),
            IdMatch::TooShort => Err(FwError::invalid(format!(
                "`{prefix}` is too short to be a transfer id"
            ))
            .with_hint("use at least 4 characters of the id shown by `fw transfers`")),
        }
    }

    /// Saves the `.torrent` of a magnet transfer once its metadata arrived.
    fn remember_metadata(&self, handle: &TorrentHandle, id: &str) {
        let path = self.torrent_path(id);
        if path.exists() || self.read_record(id).is_none() {
            return;
        }
        if let Some(bytes) = self.snapshots.torrent_file(handle) {
            save_metadata(&path, id, &bytes);
        }
    }

    /// Every transfer, in the session's order.
    ///
    /// # Errors
    /// [`ErrorCode::Engine`] when libtorrent cannot report a status.
    pub fn list(&self) -> Result<Vec<Transfer>> {
        let mut out = Vec::new();
        for h in self.handles()? {
            let t = self.view(&h);
            // Asked after the status: libtorrent begins a removal by clearing the paused flag, so
            // what a torrent on its way out says of itself is not to be trusted. The session has
            // forgotten it by then; `in_session` only knows whether the handle is still alive.
            let known = h.info_hash().ok().map(|hash| {
                self.with(|m| Ok(m.session().find_torrent(hash)))
                    .map(|found| found.is_some_and(|f| f == h))
            });
            if !known.transpose()?.unwrap_or(false) {
                continue;
            }
            let t = t?;
            if t.total_bytes > 0 {
                self.remember_metadata(&h, &t.id);
            }
            out.push(t);
        }
        Ok(out)
    }

    /// One transfer by id or prefix.
    ///
    /// # Errors
    /// [`ErrorCode::NotFound`], [`ErrorCode::Conflict`] for an ambiguous prefix.
    pub fn get(&self, id: &str) -> Result<Transfer> {
        let h = self.find(id)?;
        let t = self.view(&h)?;
        if t.total_bytes > 0 {
            self.remember_metadata(&h, &t.id);
        }
        Ok(t)
    }

    /// One transfer, once what it has downloaded is written to disk.
    ///
    /// libtorrent posts "finished" while the last blocks can still sit in its write cache, so a
    /// caller that reads the files right away may find them empty (seen on Windows). This asks
    /// for a flush and waits, up to 15 seconds, for libtorrent to confirm it.
    ///
    /// # Errors
    /// As [`Engine::get`]; [`ErrorCode::Timeout`] when it is not confirmed in time. A slow disk
    /// may still be writing, and that can still fail: ask again.
    pub fn settle(&self, id: &str) -> Result<Transfer> {
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        self.flushes.lock().remove(&t.id);
        if let Err(e) = h.flush_cache() {
            // Removed meanwhile is "not found".
            self.get(id)?;
            return Err(e.into());
        }
        let (seen, timeout) = self
            .flushes
            .changed
            .wait_timeout_while(self.flushes.lock(), SETTLE_TIMEOUT, |seen| {
                !seen.contains(&t.id)
            })
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        drop(seen);
        let settled = self.get(id)?;
        if timeout.timed_out() && settled.is_complete() {
            return Err(FwError::new(
                ErrorCode::Timeout,
                format!("{} is still being written to disk", settled.name),
            ));
        }
        Ok(settled)
    }

    /// Moves a transfer's files into `dir` (created when missing) and saves there from then
    /// on, waiting up to `timeout` for libtorrent to finish. Files already in `dir` with the
    /// same names are never replaced.
    ///
    /// # Errors
    /// As [`Engine::get`]; [`ErrorCode::InvalidInput`] for a relative folder,
    /// [`ErrorCode::Conflict`] when `dir` already holds one of its files (checked first;
    /// libtorrent's `fail_if_exist` guards the rest), [`ErrorCode::Io`] when the move fails, [`ErrorCode::Timeout`] when it is still moving (it goes on).
    pub fn move_to(&self, id: &str, dir: &Path, timeout: Duration) -> Result<MoveResult> {
        if !dir.is_absolute() {
            return Err(FwError::invalid(format!(
                "{} is not an absolute folder",
                dir.display()
            )));
        }
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        let from = PathBuf::from(&t.save_path);
        let answer = |to: PathBuf, moved| MoveResult {
            id: t.id.clone(),
            name: t.name.clone(),
            from: from.clone(),
            to,
            moved,
        };
        if from == dir {
            return Ok(answer(dir.to_path_buf(), false));
        }
        if let Ok(Some(info)) = h.torrent_info()
            && let Some(file) = info
                .files()
                .iter()
                .find(|f| std::fs::symlink_metadata(dir.join(&f.path)).is_ok())
        {
            return Err(FwError::new(
                ErrorCode::Conflict,
                format!(
                    "{} already has {}, a file of {}",
                    dir.display(),
                    crate::files::portable_path(&file.path),
                    t.name
                ),
            )
            .with_hint("move those files away, or pick another folder"));
        }
        std::fs::create_dir_all(dir)
            .map_err(|e| FwError::io(&format!("creating {}", dir.display()), &e))?;
        self.moves.lock().remove(&t.id);
        h.move_storage(
            &dir.to_string_lossy(),
            rlibtorrent::enums::MoveFlags::FailIfExist.to_raw(),
        )?;
        let guard = self.moves.lock();
        let (mut outcomes, _) = self
            .moves
            .changed
            .wait_timeout_while(guard, timeout, |o| !o.contains_key(&t.id))
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        match outcomes.remove(&t.id) {
            Some(Ok(to)) => Ok(answer(PathBuf::from(to), true)),
            Some(Err(why)) => Err(FwError::new(
                ErrorCode::Io,
                format!("moving {} failed: {why}", t.name),
            )),
            None => Err(FwError::new(
                ErrorCode::Timeout,
                format!("{} is still moving to {}", t.name, dir.display()),
            )
            .with_hint("it goes on in the engine; see where it is with `fw show <id>`")),
        }
    }

    fn set_paused_record(&self, id: &str, paused: bool) {
        self.records.update(id, |r| {
            r.paused = paused;
            if paused && matches!(r.stop_reason, Some(StopReason::Swarm | StopReason::NoSeed)) {
                r.stop_reason = None;
            }
        });
    }

    /// The files of a transfer with their progress and priorities.
    fn files_of(&self, h: &TorrentHandle) -> Result<FilesReport> {
        let t = transfer_of(h)?;
        let record = self.read_record(&t.id);
        let pending_only = record
            .filter(|r| r.file_priorities.is_none())
            .map_or_else(Vec::new, |r| r.only.clone());
        let sequential = h.flags()?.contains(TorrentFlags::SEQUENTIAL_DOWNLOAD);
        let Some(info) = h.torrent_info()? else {
            return Ok(FilesReport {
                id: t.id,
                name: t.name,
                metadata: false,
                sequential,
                pending_only,
                files: Vec::new(),
            });
        };
        let progress = h.file_progress(false)?;
        let priorities = h.file_priorities()?;
        let files = info
            .files()
            .into_iter()
            .enumerate()
            .filter(|(_, f)| f.flags & rlibtorrent::files::FLAG_PAD_FILE == 0)
            .map(|(i, f)| {
                TransferFile::new(
                    i,
                    crate::files::portable_path(&f.path),
                    f.size,
                    progress.get(i).copied().unwrap_or(0),
                    priorities.get(i).copied().unwrap_or(4),
                )
            })
            .collect();
        Ok(FilesReport {
            id: t.id,
            name: t.name,
            metadata: true,
            sequential,
            pending_only,
            files,
        })
    }

    /// The files of a transfer: path, size, progress and priority of each.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn files(&self, id: &str) -> Result<FilesReport> {
        self.files_of(&self.find(id)?)
    }

    /// Sets the priority of the files `targets` name (indexes from `fw files`, or patterns),
    /// and saves it in the record so it survives restarts.
    ///
    /// # Errors
    /// As [`Engine::get`]; [`ErrorCode::Conflict`] while a magnet's file list is unknown;
    /// [`ErrorCode::InvalidInput`] for a target that names no file.
    pub fn prioritize(
        &self,
        id: &str,
        priority: Priority,
        targets: &[String],
    ) -> Result<FilesReport> {
        let h = self.find(id)?;
        let Some(info) = h.torrent_info()? else {
            return Err(FwError::new(
                ErrorCode::Conflict,
                "the file list is not known yet (the magnet's metadata has not arrived)",
            )
            .with_hint("try again once `fw files <id>` lists the files, or add it with --only"));
        };
        let files = info.files();
        let paths: Vec<String> = files
            .iter()
            .map(|f| crate::files::portable_path(&f.path))
            .collect();
        let selectable: Vec<bool> = files
            .iter()
            .map(|f| f.flags & rlibtorrent::files::FLAG_PAD_FILE == 0)
            .collect();
        let chosen = crate::files::resolve_targets(targets, &paths, &selectable)?;
        let mut priorities = h.file_priorities()?;
        priorities.resize(files.len(), Priority::Normal.level());
        for i in chosen {
            if let Some(p) = priorities.get_mut(i) {
                *p = priority.level();
            }
        }
        h.prioritize_files(&priorities)?;
        let t = transfer_of(&h)?;
        self.records
            .update(&t.id, |r| r.file_priorities = Some(priorities.clone()));
        // A transfer stopped only because it was complete downloads again when more is chosen.
        let progress = h.file_progress(false)?;
        let missing = files.iter().enumerate().any(|(i, f)| {
            priorities.get(i).copied().unwrap_or(0) > 0
                && progress.get(i).copied().unwrap_or(0) < f.size
        });
        if missing
            && self
                .read_record(&t.id)
                .is_some_and(|r| r.stop_reason.is_some())
        {
            self.restart(&h, &t.id)?;
        }
        self.files_of(&h)
    }

    /// Turns sequential (in-order) download on or off, and saves it in the record.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn set_sequential(&self, id: &str, on: bool) -> Result<FilesReport> {
        let h = self.find(id)?;
        if on {
            h.set_flags(TorrentFlags::SEQUENTIAL_DOWNLOAD)?;
        } else {
            h.unset_flags(TorrentFlags::SEQUENTIAL_DOWNLOAD)?;
        }
        let t = transfer_of(&h)?;
        self.records.update(&t.id, |r| r.sequential = on);
        self.files_of(&h)
    }

    /// Pauses a transfer: auto-management off first (or libtorrent's queue would resume it),
    /// then pause and wait up to five seconds for a resume snapshot.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn pause(&self, id: &str) -> Result<Transfer> {
        let h = self.find(id)?;
        let gate = self.seeds.gate();
        h.unset_flags(TorrentFlags::AUTO_MANAGED)?;
        h.pause()?;
        self.seeds.count(&h, Instant::now(), true);
        self.set_paused_record(&transfer_of(&h)?.id, true);
        drop(gate);
        self.snapshots.request(&h);
        self.snapshots.wait(Some(&h));
        // Last: what was still to be written when it paused can fail too.
        h.clear_error()?;
        self.view(&h)
    }

    /// Resumes without waiving a seeding limit.
    ///
    /// # Errors
    /// As [`Engine::get`], or a conflict if the seeding policy already stopped it.
    pub fn resume(&self, id: &str) -> Result<Transfer> {
        self.vpn_guard()?;
        let h = self.find(id)?;
        let transfer = transfer_of(&h)?;
        if transfer.network == crate::network::NetworkMode::I2pOnly {
            self.i2p_guard()?;
        }
        let id = transfer.id;
        {
            let _gate = self.seeds.gate();
            if !is_unwritten(&h)
                && h.status().is_ok_and(|s| sharing::is_complete(&s))
                && let Some(reason) = self.seeds.reached(&h)
            {
                return Err(FwError::new(ErrorCode::Conflict,reason.label()).with_hint(
                    format!("raise the limit with fw limit {id} or explicitly run fw resume {id} --unlimited")));
            }
            self.snapshots.invalidate(&h)?;
            self.records.update(&id, |r| {
                r.paused = false;
                r.stop_reason = None;
            });
            self.run(&h, &id)?;
        }
        self.view(&h)
    }

    /// Removes a transfer and its resume snapshot, optionally deleting payload files.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn remove(
        &self,
        id: &str,
        delete_files: bool,
        delete_torrent: bool,
    ) -> Result<RemoveResult> {
        let _membership = self
            .membership
            .lock()
            .unwrap_or_else(PoisonError::into_inner);
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        let flags = if delete_files {
            RemoveFlags::DELETE_FILES
        } else {
            RemoveFlags::NONE
        };
        // a fetched .torrent is gone from incoming/ after the add: the saved copy stands for it
        let torrent = self.read_record(&t.id).map(|r| {
            r.source
                .clone()
                .filter(|p| !p.starts_with(self.home.incoming_dir()))
                .unwrap_or_else(|| exported_torrent(&t.id))
        });
        self.sample_usage(false, true)?;
        self.with(|m| self.snapshots.remove(m, &h, &t.id, flags))?;
        self.records.remove(&t.id);
        self.seeds.forget(&t.id);
        self.forget_usage(&t.id);
        self.file_errors.forget(&t.id);
        let _ = std::fs::remove_file(self.torrent_path(&t.id));
        let torrent_deleted = torrent.filter(|p| delete_torrent && delete_source_torrent(p, &t.id));
        Ok(RemoveResult {
            id: t.id,
            name: t.name,
            files_deleted: delete_files,
            torrent_deleted,
        })
    }

    /// Re-reads `settings.json` and applies it to the session.
    ///
    /// # Errors
    /// As [`Settings::load`], and [`ErrorCode::Engine`].
    pub fn reload_settings(&self) -> Result<()> {
        let s = Settings::load(&self.home)?;
        let i2p = s.i2p.enabled;
        {
            let mut sam = self.router_sam();
            if !uses_builtin(&s) {
                *sam = None;
            }
            let pack = settings_pack_with(&s, *sam)?;
            self.with(|m| Ok(m.session().apply_settings(&pack)?))?;
            *self
                .settings
                .lock()
                .unwrap_or_else(std::sync::PoisonError::into_inner) = s;
        }
        self.vpn_tick(None);
        self.enforce_i2p(i2p);
        self.seed_tick(Instant::now());
        Ok(())
    }

    /// VPN-Drop protection: pauses the whole session while no VPN is connected and resumes it
    /// when one is back. `vpn` overrides the detection (tests); `None` detects.
    pub fn vpn_tick(&self, vpn: Option<bool>) {
        self.vpn_check(vpn);
        self.router_tick();
    }

    /// [`Self::vpn_tick`] for BitTorrent alone, without the I2P router. A pause that failed is
    /// tried again at the next call.
    pub fn vpn_check(&self, vpn: Option<bool>) {
        let mut held = self
            .vpn_held
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let required = self.settings().vpn_required;
        let blocked = required && !vpn.unwrap_or_else(|| crate::vpn::detect().active);
        let changed = self.vpn_blocked.swap(blocked, Ordering::SeqCst) != blocked;
        self.apply_hold(&mut held, blocked, changed);
    }

    fn apply_hold(&self, held: &mut bool, vpn: bool, changed: bool) {
        let blocked = vpn || self.seeds.budget_blocked.load(Ordering::SeqCst);
        if *held == blocked {
            return;
        }
        if changed && vpn {
            crate::daemon_log!("no VPN, holding BitTorrent back (VPN-Drop protection)");
        } else if changed {
            crate::daemon_log!("VPN back (or protection off)");
        }
        let applied = self.with(|m| {
            let _busy = crate::reports::busy("upkeep.vpn-apply", crate::reports::STALL_AFTER);
            if blocked {
                m.session().pause()?;
            } else {
                m.session().resume()?;
            }
            Ok(())
        });
        match applied {
            Ok(()) => *held = blocked,
            Err(e) => crate::daemon_log!("session hold will retry: {}", e.message),
        }
    }

    /// Whether VPN-Drop protection holds traffic back right now.
    ///
    /// ```no_run
    /// # fn f(engine: &frostwire::engine::Engine) {
    /// if engine.vpn_blocked() {
    ///     println!("waiting for the VPN");
    /// }
    /// # }
    /// ```
    #[must_use]
    pub fn vpn_blocked(&self) -> bool {
        self.vpn_blocked.load(Ordering::SeqCst)
    }

    fn router_sam(&self) -> std::sync::MutexGuard<'_, Option<SocketAddr>> {
        self.router_sam
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    }

    /// Starts, stops or revives the built-in I2P router to match the settings and VPN-Drop
    /// protection, and tells libtorrent when it became ready or went away.
    pub fn router_tick(&self) {
        let mut known = self.router_sam();
        let s = self.settings();
        let want = router_want(&s, self.vpn_blocked.load(Ordering::SeqCst));
        let sam = self.router.sync(want);
        self.use_router(&s, sam, &mut known);
    }

    /// Tells libtorrent where the built-in router's SAM bridge is (`None`: nowhere), as
    /// [`Engine::router_tick`] does when the router becomes ready or goes away.
    pub fn set_router_address(&self, sam: Option<SocketAddr>) {
        let mut known = self.router_sam();
        self.use_router(&self.settings(), sam, &mut known);
    }

    fn use_router(&self, s: &Settings, sam: Option<SocketAddr>, known: &mut Option<SocketAddr>) {
        if sam == *known {
            return;
        }
        let applied = settings_pack_with(s, sam)
            .and_then(|pack| self.with(|m| Ok(m.session().apply_settings(&pack)?)));
        match applied {
            Ok(()) => *known = sam,
            Err(e) => crate::daemon_log!("libtorrent did not take the I2P router: {e}"),
        }
        if *known == sam && sam.is_some() {
            self.announce_on_i2p();
        }
    }

    /// Opens the BitTorrent port again when there is none. libtorrent tries only once, so a port
    /// that was taken for a moment would leave the engine without incoming connections for good.
    pub fn listen_tick(&self) {
        let mut retry = self
            .listen_retry
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        if Instant::now() < retry.at {
            return;
        }
        let listening = self.with(|m| {
            let listening = m.session().is_listening();
            if !listening {
                m.session().reopen_network_sockets(false)?;
            }
            Ok(listening)
        });
        if listening.unwrap_or(true) {
            *retry = ListenRetry::new();
        } else {
            retry.at = Instant::now() + retry.wait;
            retry.wait = (retry.wait * 2).min(LISTEN_RETRY_MAX);
        }
    }

    /// Asks I2P trackers again: they could not be reached before the router was ready.
    fn announce_on_i2p(&self) {
        for h in self.handles().unwrap_or_default() {
            if h.trackers().is_ok_and(|l| l.iter().any(|t| is_i2p(&t.url))) {
                let _ = h.force_reannounce(0, -1);
            }
        }
    }

    /// What the built-in I2P router is doing.
    #[must_use]
    pub fn router_status(&self) -> RouterStatus {
        self.router.status()
    }

    /// Applies the IP filter kept in the home (`ip_filter.txt`) to the session, replacing the
    /// one it had; returns how many ranges it applied.
    ///
    /// # Errors
    /// As [`crate::ipfilter::load`], and [`ErrorCode::Engine`].
    pub fn apply_ip_filter(&self) -> Result<usize> {
        let ranges = crate::ipfilter::load(&self.home)?;
        let (filter, refused) = crate::ipfilter::to_libtorrent(&ranges);
        if refused > 0 {
            crate::daemon_log!("libtorrent refused {refused} IP filter ranges");
        }
        self.with(|m| Ok(m.session().set_ip_filter(&filter)?))?;
        Ok(ranges.len() - refused)
    }

    /// Pauses every running transfer and waits up to five seconds for their resume data.
    ///
    /// # Errors
    /// [`ErrorCode::Engine`].
    pub fn pause_all(&self) -> Result<Vec<Transfer>> {
        let mut paused = Vec::new();
        for h in self.handles()? {
            let _gate = self.seeds.gate();
            let Ok(t) = transfer_of(&h) else { continue };
            if t.state == crate::transfer::TransferState::Paused {
                if self.read_record(&t.id).is_some_and(|r| {
                    r.stop_reason == Some(StopReason::Swarm)
                        || (r.stop_reason == Some(StopReason::NoSeed)
                            && r.seeding.publish == Some(false))
                }) {
                    self.set_paused_record(&t.id, true);
                }
                continue;
            }
            h.unset_flags(TorrentFlags::AUTO_MANAGED)?;
            h.pause()?;
            self.seeds.count(&h, Instant::now(), true);
            self.set_paused_record(&t.id, true);
            self.snapshots.request(&h);
            paused.push(h);
        }
        self.snapshots.wait(None);
        for h in paused {
            // Fails only for one that was removed meanwhile.
            let _ = h.clear_error();
        }
        self.list()
    }

    /// Resumes every paused or failed transfer that may run: I2P only ones wait while I2P is
    /// off, and those a seeding limit stopped stay stopped (resume one by id to seed it anyway).
    ///
    /// # Errors
    /// [`ErrorCode::VpnRequired`] while VPN-Drop protection holds BitTorrent back, and
    /// [`ErrorCode::Engine`].
    pub fn resume_all(&self) -> Result<Vec<Transfer>> {
        self.vpn_guard()?;
        for h in self.handles()? {
            let Ok(t) = transfer_of(&h) else { continue };
            if !matches!(
                t.state,
                crate::transfer::TransferState::Paused | crate::transfer::TransferState::Error
            ) || self
                .read_record(&t.id)
                .is_some_and(|r| r.stop_reason.is_some())
            {
                continue;
            }
            match self.resume(&t.id) {
                Ok(_) => {}
                Err(e) if e.code == ErrorCode::Conflict => {}
                Err(e) if e.code == ErrorCode::I2pUnavailable => {
                    self.records.update(&t.id, |r| {
                        r.paused = false;
                        r.i2p_hold = true;
                    });
                }
                Err(e) => return Err(e),
            }
        }
        self.list()
    }

    /// Checks a transfer's files against its pieces again (after files changed on disk).
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn recheck(&self, id: &str) -> Result<Transfer> {
        let h = self.find(id)?;
        // The saved piece map is stale once a recheck starts.
        self.snapshots.invalidate(&h)?;
        h.force_recheck()?;
        self.view(&h)
    }

    /// Announces a transfer to its trackers (and the DHT) now, to find peers sooner.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn announce(&self, id: &str) -> Result<Transfer> {
        let h = self.find(id)?;
        h.force_reannounce(0, -1)?;
        if self.settings().dht {
            let _ = h.force_dht_announce();
        }
        self.view(&h)
    }

    /// The peers a transfer is connected to, fastest first.
    ///
    /// # Errors
    /// As [`Engine::get`]; [`ErrorCode::Timeout`] when libtorrent does not answer in time.
    pub fn peers(&self, id: &str) -> Result<crate::peers::PeersReport> {
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        self.peer_answers.lock().remove(&t.id);
        h.post_peer_info()?;
        let guard = self.peer_answers.lock();
        let (mut answers, _) = self
            .peer_answers
            .changed
            .wait_timeout_while(guard, PEERS_TIMEOUT, |a| !a.contains_key(&t.id))
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        let Some(infos) = answers.remove(&t.id) else {
            return Err(FwError::new(
                ErrorCode::Timeout,
                format!("the engine did not list the peers of {}", t.name),
            ));
        };
        let mut peers: Vec<_> = infos.iter().map(crate::peers::Peer::from_info).collect();
        peers.sort_by_key(|p| std::cmp::Reverse(p.download_rate + p.upload_rate));
        Ok(crate::peers::PeersReport {
            id: t.id,
            name: t.name,
            peers,
        })
    }

    /// A transfer's trackers and web seeds, after adding `add` (in a new last tier) and
    /// removing `remove`; changes are kept in its resume data and announced to at once.
    ///
    /// # Errors
    /// As [`Engine::get`]; [`ErrorCode::InvalidInput`] for a URL that cannot be a tracker,
    /// [`ErrorCode::NotFound`] for one to remove that it does not have.
    pub fn trackers(
        &self,
        id: &str,
        add: &[String],
        remove: &[String],
    ) -> Result<crate::peers::TrackersReport> {
        let h = self.find(id)?;
        if let Some(bad) = add.iter().find(|u| !crate::peers::valid_tracker(u)) {
            return Err(FwError::invalid(format!("`{bad}` is not a tracker URL"))
                .with_hint("trackers are http://, https:// or udp:// URLs"));
        }
        if self.snapshots.has_fallback(&h) && remove.iter().any(|u| u == FALLBACK) {
            return Err(FwError::invalid(
                "fw adds this tracker itself: an I2P only transfer without an I2P tracker finds no peers",
            )
            .with_hint("add an I2P tracker with --add, and fw takes this one out"));
        }
        let list = h.trackers()?;
        if let Some(missing) = remove.iter().find(|u| !list.iter().any(|t| &t.url == *u)) {
            return Err(
                FwError::new(ErrorCode::NotFound, format!("it has no tracker {missing}"))
                    .with_hint("see its trackers with `fw trackers <id>`"),
            );
        }
        if !add.is_empty() || !remove.is_empty() {
            let any = self.snapshots.edit_trackers(&h, |list| {
                list.retain(|t| !remove.contains(&t.url));
                let tier = next_tier(list);
                for url in add {
                    if !list.iter().any(|t| &t.url == url) {
                        list.push(rlibtorrent::Tracker {
                            url: url.clone(),
                            tier,
                        });
                    }
                }
            })?;
            if any {
                let _ = h.force_reannounce(0, -1);
            }
            self.snapshots.request(&h);
        }
        let t = transfer_of(&h)?;
        let mut trackers: Vec<_> = h
            .announce_entries()?
            .iter()
            .map(crate::peers::TrackerState::from_entry)
            .collect();
        let fallback = self.snapshots.has_fallback(&h);
        for t in &mut trackers {
            t.fallback = fallback && t.url == FALLBACK;
        }
        trackers.sort_by_key(|t| t.tier);
        Ok(crate::peers::TrackersReport {
            id: t.id,
            name: t.name,
            trackers,
            web_seeds: h.url_seeds().unwrap_or_default(),
        })
    }

    /// Sets a transfer's own speed limits (bytes per second, 0 for none beyond the global
    /// ones); `None` keeps a limit as it is. Kept across restarts.
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`].
    pub fn set_limits(
        &self,
        id: &str,
        download: Option<u64>,
        upload: Option<u64>,
    ) -> Result<Transfer> {
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        if let Some(d) = download {
            h.set_download_limit(limit_for_libtorrent(d))?;
        }
        if let Some(u) = upload {
            h.set_upload_limit(limit_for_libtorrent(u))?;
        }
        self.records.update(&t.id, |r| {
            if let Some(d) = download {
                r.download_limit = d;
            }
            if let Some(u) = upload {
                r.upload_limit = u;
            }
        });
        self.view(&h)
    }

    /// Refuses to start an I2P only transfer while I2P is off: it would have no peers, and
    /// fw never lets it fall back to the clearnet.
    fn i2p_guard(&self) -> Result<()> {
        if self.settings().i2p.enabled {
            return Ok(());
        }
        Err(FwError::new(
            ErrorCode::I2pUnavailable,
            "I2P is off, and this transfer is I2P only",
        )
        .with_hint(
            "turn I2P on with `fw i2p start` (it resumes by itself), change its network with \
             `fw network <id> mixed`, or add it with --paused",
        ))
    }

    /// Fails I2P only transfers closed when I2P goes off (pausing the running ones, marked as
    /// held), and resumes the held ones when it is back.
    fn enforce_i2p(&self, enabled: bool) {
        let Ok(handles) = self.handles() else { return };
        for h in handles {
            let Ok(t) = transfer_of(&h) else { continue };
            let Some(record) = self.read_record(&t.id) else {
                continue;
            };
            if record.network != crate::network::NetworkMode::I2pOnly {
                continue;
            }
            if !enabled && !record.paused && !record.i2p_hold {
                let _ = h.unset_flags(TorrentFlags::AUTO_MANAGED);
                let _ = h.pause();
                // As a pause by hand: save its pieces, so a later re-add skips a full check.
                self.snapshots.request(&h);
                self.records.update(&t.id, |r| r.i2p_hold = true);
                crate::daemon_log!("I2P is off, holding back I2P only transfer {}", t.id);
            } else if enabled && record.i2p_hold {
                self.records.update(&t.id, |r| r.i2p_hold = false);
                if !record.paused && self.snapshots.invalidate(&h).is_ok() {
                    let _ = self.run(&h, &t.id);
                }
            }
        }
    }

    /// Changes the networks a transfer may use. libtorrent reads them only when a torrent is
    /// added, so the transfer is paused (saving its resume data), taken out and added back
    /// with its pieces, files and choices; it runs again unless it was paused, or is now I2P
    /// only while I2P is off (then it is held until I2P is back).
    ///
    /// # Errors
    /// As [`Engine::get`], and [`ErrorCode::Engine`] when it cannot be added back.
    pub fn set_network(&self, id: &str, mode: crate::network::NetworkMode) -> Result<Transfer> {
        let h = self.find(id)?;
        let t = transfer_of(&h)?;
        if t.network == mode {
            return self.view(&h);
        }
        let was_paused = self.read_record(&t.id).is_none_or(|r| r.paused);
        self.pause(&t.id)?;
        let params = self.snapshots.load(&t.id);
        self.with(|m| self.snapshots.remove(m, &h, &t.id, RemoveFlags::NONE))?;
        let held = mode == crate::network::NetworkMode::I2pOnly
            && !was_paused
            && !self.settings().i2p.enabled;
        self.records.update(&t.id, |r| {
            r.network = mode;
            r.paused = was_paused;
            r.i2p_hold = held;
        });
        let record = self
            .read_record(&t.id)
            .ok_or_else(|| FwError::internal("the transfer's record vanished"))?;
        let params = match params {
            Some(p) => p,
            None => AddTorrentParams::from_file(self.torrent_path(&t.id))
                .or_else(|_| AddTorrentParams::from_magnet(&record.magnet))?,
        };
        let handle = self.add_saved(&t.id, &record, params, was_paused || held)?;
        self.view(&handle)
    }

    /// Refuses to start BitTorrent traffic while VPN-Drop protection holds it back.
    fn vpn_guard(&self) -> Result<()> {
        if self.vpn_blocked.load(Ordering::SeqCst) {
            return Err(FwError::vpn_required());
        }
        Ok(())
    }

    /// Requests snapshots and waits up to five seconds for the batch before stopping.
    /// Safe to call more than once.
    pub fn shutdown(&self) {
        if let Err(e) = self.sample_usage(false, true) {
            crate::daemon_log!("saving statistics: {}", e.message);
        }
        for h in self.handles().unwrap_or_default() {
            self.seeds.count(&h, Instant::now(), true);
        }
        let manager = self
            .manager
            .write()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .take();
        if let Some(m) = manager {
            // Freeze downloads before requesting the final batch.
            let _ = m.session().pause();
            for h in m.session().torrents() {
                self.snapshots.request(&h);
            }
            self.snapshots.wait(None);
            m.stop();
        }
        self.router.sync(Want::Off);
    }
}

#[cfg(test)]
mod tests {
    use super::{Duration, FileErrors};

    #[test]
    fn the_first_file_error_stays_until_its_transfer_runs_again() {
        let errors = FileErrors::default();
        errors.add("a".into(), "disk full: one.bin".into());
        errors.add("a".into(), "no such file: one.bin".into());
        errors.keep(|_| true);
        assert_eq!(
            errors.wait("a", Duration::ZERO).as_deref(),
            Some("disk full: one.bin")
        );
        // libtorrent wrote again by itself, and something else failed later.
        errors.keep(|_| false);
        errors.add("a".into(), "permission denied: two.bin".into());
        assert_eq!(
            errors.wait("a", Duration::ZERO).as_deref(),
            Some("permission denied: two.bin")
        );
        assert_eq!(errors.wait("b", Duration::ZERO), None);
    }
}
