// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Explicit, foreground updates from the official GitHub releases.
use crate::error::{ErrorCode, FwError, Result};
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
                "fw {v} available (running {}). Run fw update to install.",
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

pub(crate) fn run(check: bool) -> Result<UpdateReport> {
    let agent: ureq::Agent = ureq::Agent::config_builder()
        .https_only(true)
        .timeout_global(Some(Duration::from_secs(120)))
        .user_agent(concat!("FrostWire-CLI/", env!("CARGO_PKG_VERSION")))
        .build()
        .into();
    let exe = std::env::current_exe()
        .and_then(|p| p.canonicalize())
        .map_err(|e| FwError::io("locate fw", &e))?;
    update_with(check, &exe, |url, limit| {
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
    })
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
