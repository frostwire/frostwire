// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Updates from the official GitHub releases.
//!
//! Installing is always explicit: `fw update`. Published builds also ask GitHub once a day
//! whether a newer version exists, so that `fw status` and every command on a
//! terminal can say so. `fw settings set update_check off` turns that off. While VPN-Drop
//! protection waits for a VPN, nothing is asked.
use crate::error::{ErrorCode, FwError, Result};
use crate::paths::{Home, write_atomic};
use crate::settings::Settings;
use schemars::JsonSchema;
use semver::Version;
use serde::{Deserialize, Serialize};
use sha2::{Digest, Sha256};
use std::{fmt, io::Write, path::Path, time::Duration};

/// Result of a manual update request.
#[derive(Debug, Serialize, JsonSchema)]
pub struct UpdateReport {
    /// Version running when the user invoked the command.
    pub current: String,
    /// Most recent stable CLI release found.
    pub latest: Option<String>,
    /// Whether the release was newer than the invoking version.
    pub update_available: bool,
    /// Whether the executable was replaced.
    pub installed: bool,
}

impl fmt::Display for UpdateReport {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match &self.latest {
            None => write!(
                f,
                "No stable fw release found. Running fw {}.",
                self.current
            ),
            Some(v) if self.installed => write!(
                f,
                "Installed fw {v}. Restart any running engine with fw stop and fw start when convenient."
            ),
            Some(v) if self.update_available => write!(
                f,
                "fw {v} available (running {}). Run this command to install it.\n  fw upgrade",
                self.current
            ),
            Some(_) => write!(f, "fw {} is up to date.", self.current),
        }
    }
}

#[derive(Deserialize)]
struct Release {
    tag_name: String,
    draft: bool,
    prerelease: bool,
    assets: Vec<Asset>,
}

#[derive(Deserialize)]
struct Asset {
    name: String,
    size: u64,
    digest: Option<String>,
}

/// Official standalone binary for a Rust OS and architecture.
#[must_use]
pub fn asset_name(os: &str, arch: &str) -> Option<&'static str> {
    Some(match (os, arch) {
        ("windows", "x86_64") => "fw.exe",
        ("macos", "x86_64") => "fw_macos.x86_64",
        ("macos", "aarch64") => "fw_macos.arm64",
        ("linux", "x86_64") => "fw_linux.x86_64",
        ("linux", "aarch64") => "fw_linux.arm64",
        _ => return None,
    })
}

fn network(message: &str) -> FwError {
    FwError::new(ErrorCode::Network, message)
}

const DAY: u64 = 24 * 3600;
const HOUR: u64 = 3600;

/// A newer `fw` than the running one, and how to get it.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct UpdateNotice {
    /// The running version.
    pub current: String,
    /// The newest version.
    pub latest: String,
    /// The command that installs it.
    pub command: String,
    /// What is new in it.
    pub url: String,
}

impl fmt::Display for UpdateNotice {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        write!(
            f,
            "fw {} is out (running {}). Release notes at {}\nRestart a running engine after upgrading with fw stop and fw start.\n  {}",
            self.latest, self.current, self.url, self.command
        )
    }
}

/// What the daily check left in `update.json`, in seconds since 1970.
#[derive(Default, Serialize, Deserialize)]
#[serde(default)]
struct Memory {
    next_check: u64,
    latest: Option<String>,
    told: Option<u64>,
}

impl Memory {
    fn load(home: &Home) -> Self {
        std::fs::read(home.root().join("update.json"))
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default()
    }

    fn save(&self, home: &Home) -> bool {
        home.ensure().is_ok()
            && serde_json::to_vec(self)
                .is_ok_and(|b| write_atomic(&home.root().join("update.json"), &b, true).is_ok())
    }
}

/// The command that updates the `fw` at `exe`: Cargo's for one that Cargo installed.
///
/// ```
/// use frostwire::update::how_to_update;
/// assert_eq!(how_to_update(std::path::Path::new("/opt/fw/fw")), "fw upgrade");
/// ```
#[must_use]
pub fn how_to_update(exe: &Path) -> &'static str {
    let by_cargo = exe
        .parent()
        .and_then(Path::parent)
        .is_some_and(|root| root.join(".crates.toml").is_file());
    if by_cargo {
        "cargo install frostwire --locked"
    } else {
        "fw upgrade"
    }
}

/// The update the last check found, if the person wants to know. Asks nobody.
#[must_use]
pub fn known(home: &Home) -> Option<UpdateNotice> {
    if !Settings::load(home).is_ok_and(|s| s.update_check) {
        return None;
    }
    let current = Version::parse(env!("CARGO_PKG_VERSION")).ok()?;
    let latest = Version::parse(&Memory::load(home).latest?).ok()?;
    (latest > current).then(|| UpdateNotice {
        current: current.to_string(),
        command: std::env::current_exe()
            .and_then(|p| p.canonicalize())
            .map_or("fw upgrade", |exe| how_to_update(&exe))
            .into(),
        url: format!("https://github.com/frostwire/frostwire/releases/tag/fw-v{latest}"),
        latest: latest.to_string(),
    })
}

/// Like [`known`], but at most once a day. `now` is in seconds since 1970.
#[must_use]
pub fn remind(home: &Home, now: u64) -> Option<UpdateNotice> {
    let notice = known(home)?;
    let mut memory = Memory::load(home);
    if memory.told.is_some_and(|t| t <= now && now - t < DAY) {
        return None;
    }
    memory.told = Some(now);
    // Unable to remember it: silence is better than saying it at every command.
    memory.save(home).then_some(notice)
}

/// Asks GitHub for the newest version when a day has passed, or an hour after a check that
/// failed. Returns whether it asked. `fetch` is as in [`update_with`].
pub fn refresh_with(
    home: &Home,
    now: u64,
    fetch: impl FnMut(&str, u64) -> Result<Vec<u8>>,
) -> bool {
    let mut memory = Memory::load(home);
    // Further away than a day: the clock was set back.
    let waiting = now < memory.next_check && memory.next_check <= now.saturating_add(DAY);
    if waiting || !Settings::load(home).is_ok_and(|s| s.update_check) {
        return false;
    }
    // Written first, so that commands running side by side do not all ask.
    memory.next_check = now.saturating_add(HOUR);
    if !memory.save(home) {
        return false;
    }
    if let Ok(report) = update_with(true, Path::new(""), fetch) {
        let mut memory = Memory::load(home);
        memory.next_check = now.saturating_add(DAY);
        memory.latest = report.latest;
        memory.save(home);
    }
    true
}

/// Give short interactive commands a bounded opportunity to refresh a stale cache.
/// A slow or offline connection must never prevent the command from finishing.
pub(crate) fn refresh_terminal(home: &Home) {
    if !crate::reports::is_release_build() {
        return;
    }
    let now = crate::logs::now_secs();
    let next = Memory::load(home).next_check;
    if (next > now && next <= now.saturating_add(DAY))
        || !Settings::load(home).is_ok_and(|s| s.update_check)
    {
        return;
    }
    let home = home.clone();
    let (tx, rx) = std::sync::mpsc::channel();
    let _ = std::thread::Builder::new()
        .name("fw-terminal-update".into())
        .spawn(move || {
            if Settings::load(&home).is_ok_and(|s| !s.vpn_required || crate::vpn::detect().active) {
                refresh_with(&home, now, github(Duration::from_secs(1)));
            }
            let _ = tx.send(());
        });
    let _ = rx.recv_timeout(Duration::from_millis(1250));
}

/// Runs the daily check on its own thread. The engine keeps `repeat`ing it; a command asks at
/// most once and does not wait for the answer. Builds from source never ask.
pub(crate) fn check_in_background(home: &Home, repeat: bool) {
    if !crate::reports::is_release_build() {
        return;
    }
    let home = home.clone();
    let _ = std::thread::Builder::new()
        .name("fw-update-check".into())
        .spawn(move || {
            loop {
                let vpn_ready = Settings::load(&home)
                    .is_ok_and(|s| !s.vpn_required || crate::vpn::detect().active);
                if vpn_ready {
                    refresh_with(
                        &home,
                        crate::logs::now_secs(),
                        github(Duration::from_secs(30)),
                    );
                }
                if !repeat {
                    return;
                }
                std::thread::sleep(Duration::from_secs(60));
            }
        });
}

/// GitHub over HTTPS.
fn github(timeout: Duration) -> impl FnMut(&str, u64) -> Result<Vec<u8>> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .https_only(true)
        .timeout_global(Some(timeout))
        .user_agent(concat!("FrostWire-CLI/", env!("CARGO_PKG_VERSION")))
        .build()
        .into();
    move |url, limit| {
        let mut response = agent
            .get(url)
            .call()
            .map_err(|_| network("GitHub update request failed"))?;
        if response.status() != 200 {
            return Err(network("incomplete GitHub response"));
        }
        response
            .body_mut()
            .with_config()
            .limit(limit)
            .read_to_vec()
            .map_err(|_| network("cannot read GitHub update response"))
    }
}

pub(crate) fn run(check: bool) -> Result<UpdateReport> {
    let exe = std::env::current_exe()
        .and_then(|p| p.canonicalize())
        .map_err(|e| FwError::io("locate fw", &e))?;
    update_with(check, &exe, github(Duration::from_secs(120)))
}

/// Check GitHub using a trusted HTTPS transport and optionally replace the specified executable.
/// The transport must authenticate GitHub and enforce the supplied byte limit.
/// Passing true for `check` skips all asset downloads and filesystem access.
///
/// # Errors
/// Returns an error for failed requests, invalid assets or failed installation.
pub fn update_with(
    check: bool,
    exe: &Path,
    mut fetch: impl FnMut(&str, u64) -> Result<Vec<u8>>,
) -> Result<UpdateReport> {
    let current = Version::parse(env!("CARGO_PKG_VERSION"))
        .map_err(|_| FwError::internal("invalid build version"))?;
    let mut latest = None;
    for page in 1..=10 {
        let url = format!(
            "https://api.github.com/repos/frostwire/frostwire/releases?per_page=100&page={page}"
        );
        let releases: Vec<Release> = serde_json::from_slice(&fetch(&url, 8 << 20)?)
            .map_err(|_| network("invalid GitHub release list"))?;
        let last = releases.len() < 100;
        latest = releases
            .into_iter()
            .filter_map(|r| {
                let v = Version::parse(r.tag_name.strip_prefix("fw-v")?).ok()?;
                (!r.draft && !r.prerelease && v.pre.is_empty() && v.build.is_empty())
                    .then_some((v, r))
            })
            .chain(latest)
            .max_by(|a, b| a.0.cmp(&b.0));
        if last {
            break;
        }
        if page == 10 {
            return Err(network(
                "too many GitHub releases to verify the newest version",
            ));
        }
    }
    let mut report = UpdateReport {
        current: current.to_string(),
        latest: latest.as_ref().map(|(v, _)| v.to_string()),
        update_available: false,
        installed: false,
    };
    if let Some((version, release)) = latest
        && version > current
    {
        report.update_available = true;
        if !check {
            let name = asset_name(std::env::consts::OS, std::env::consts::ARCH)
                .ok_or_else(|| FwError::invalid("no standalone fw build for this platform"))?;
            let mut matches = release.assets.iter().filter(|a| a.name == name);
            let asset = matches
                .next()
                .ok_or_else(|| network("release is missing the fw binary"))?;
            let hash = asset
                .digest
                .as_deref()
                .and_then(|d| d.strip_prefix("sha256:"))
                .filter(|h| h.len() == 64 && h.bytes().all(|b| b.is_ascii_hexdigit()))
                .ok_or_else(|| network("missing or invalid GitHub SHA-256 digest"))?;
            if matches.next().is_some() || !(1..=128 << 20).contains(&asset.size) {
                return Err(network("invalid fw release asset"));
            }
            let url = format!(
                "https://github.com/frostwire/frostwire/releases/download/fw-v{version}/{name}"
            );
            let bytes = fetch(&url, asset.size)?;
            if bytes.len() as u64 != asset.size
                || !crate::magnet::hex(&Sha256::digest(&bytes)).eq_ignore_ascii_case(hash)
            {
                return Err(network("fw download failed size or SHA-256 verification"));
            }
            install(exe, &bytes).map_err(|e| FwError::io("replace fw", &e))?;
            report.installed = true;
        }
    }
    Ok(report)
}

fn install(exe: &Path, bytes: &[u8]) -> std::io::Result<()> {
    let dir = exe
        .parent()
        .ok_or_else(|| std::io::Error::other("missing install directory"))?;
    let mut tmp = tempfile::NamedTempFile::new_in(dir)?;
    tmp.write_all(bytes)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        tmp.as_file()
            .set_permissions(std::fs::Permissions::from_mode(
                exe.metadata()?.permissions().mode() & 0o777,
            ))?;
    }
    tmp.as_file().sync_all()?;
    #[cfg(windows)]
    {
        // Windows allows renaming a running executable but cannot overwrite it.
        let backup = tempfile::tempdir_in(dir)?;
        let old = backup.path().join("previous.exe");
        std::fs::rename(exe, &old)?;
        if let Err(e) = tmp.persist_noclobber(exe) {
            if std::fs::rename(&old, exe).is_err() {
                let path = backup.keep();
                return Err(std::io::Error::other(format!(
                    "restore previous.exe from {}",
                    path.display()
                )));
            }
            return Err(e.error);
        }
    }
    #[cfg(not(windows))]
    tmp.persist(exe).map_err(|e| e.error)?;
    Ok(())
}
