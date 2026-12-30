// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Where `fw` keeps its state: the home directory and the files in it.
//!
//! The home is `--home`, else `$FW_HOME`, else the configuration directory plus
//! `frostwire`. Each home runs an independent engine.
//!
//! ```
//! use frostwire::paths::Home;
//! let home = Home::at("/tmp/fw-example");
//! assert!(home.settings_file().ends_with("settings.json"));
//! assert!(home.daemon_file().ends_with("daemon.json"));
//! ```

use crate::error::{FwError, Result};
use std::path::{Path, PathBuf};

/// The environment variable that selects the home directory.
pub const HOME_ENV: &str = "FW_HOME";

/// The state directory of one FrostWire CLI installation.
///
/// ```
/// use frostwire::paths::Home;
/// let home = Home::at("/tmp/x");
/// assert_eq!(home.root(), std::path::Path::new("/tmp/x"));
/// ```
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Home {
    root: PathBuf,
}

impl Home {
    /// A home at an explicit directory (not created yet).
    ///
    /// ```
    /// let home = frostwire::paths::Home::at("/tmp/y");
    /// assert!(home.transfers_dir().starts_with("/tmp/y"));
    /// ```
    pub fn at(root: impl Into<PathBuf>) -> Self {
        Home { root: root.into() }
    }

    /// Resolves the home: `explicit` (from `--home`), else `$FW_HOME`, else the platform default.
    ///
    /// # Errors
    /// [`crate::error::ErrorCode::NotFound`] when there is no explicit home and the platform has
    /// no configuration directory.
    ///
    /// ```
    /// use frostwire::paths::Home;
    /// let home = Home::resolve(Some(std::path::Path::new("/tmp/z"))).unwrap();
    /// assert_eq!(home.root(), std::path::Path::new("/tmp/z"));
    /// ```
    pub fn resolve(explicit: Option<&Path>) -> Result<Self> {
        if let Some(p) = explicit {
            return Ok(Home::at(p));
        }
        if let Some(p) = std::env::var_os(HOME_ENV).filter(|v| !v.is_empty()) {
            return Ok(Home::at(PathBuf::from(p)));
        }
        #[cfg(windows)]
        let config = dirs::config_dir();
        #[cfg(not(windows))]
        let config = std::env::var_os("XDG_CONFIG_HOME")
            .map(PathBuf::from)
            .filter(|path| path.is_absolute())
            .or_else(|| dirs::home_dir().map(|home| home.join(".config")));
        config
            .map(|d| Home::at(d.join("frostwire")))
            .ok_or_else(|| {
                FwError::new(
                    crate::error::ErrorCode::NotFound,
                    "this system has no configuration directory for the FrostWire home",
                )
                .with_hint("set FW_HOME or pass --home <DIR>")
            })
    }

    /// The home directory.
    ///
    /// ```
    /// assert_eq!(frostwire::paths::Home::at("/a").root(), std::path::Path::new("/a"));
    /// ```
    #[must_use]
    pub fn root(&self) -> &Path {
        &self.root
    }

    /// Creates the home directory (and its private permissions on Unix) when missing.
    ///
    /// # Errors
    /// [`crate::error::ErrorCode::Io`] when the directory cannot be created.
    ///
    /// ```
    /// let dir = std::env::temp_dir().join(format!("fw-doc-home-{}", std::process::id()));
    /// let home = frostwire::paths::Home::at(&dir);
    /// home.ensure().unwrap();
    /// assert!(dir.is_dir());
    /// std::fs::remove_dir_all(dir).unwrap();
    /// ```
    pub fn ensure(&self) -> Result<()> {
        let existed = self.root.is_dir();
        std::fs::create_dir_all(&self.root)
            .map_err(|e| FwError::io(&format!("creating {}", self.root.display()), &e))?;
        // Only a home fw creates is made private: `--home ~/Downloads` keeps its permissions.
        #[cfg(not(unix))]
        let _ = existed;
        #[cfg(unix)]
        if !existed {
            use std::os::unix::fs::PermissionsExt;
            let _ = std::fs::set_permissions(&self.root, std::fs::Permissions::from_mode(0o700));
        }
        Ok(())
    }

    /// `settings.json`: the persisted [`crate::settings::Settings`].
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").settings_file().ends_with("settings.json"));
    /// ```
    #[must_use]
    pub fn settings_file(&self) -> PathBuf {
        self.root.join("settings.json")
    }

    /// `daemon.json`: how to reach the running engine (address, token, pid). Private (0600).
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").daemon_file().ends_with("daemon.json"));
    /// ```
    #[must_use]
    pub fn daemon_file(&self) -> PathBuf {
        self.root.join("daemon.json")
    }

    /// `engine.lock`: locked by the running engine. It stays when the engine ends; only the lock
    /// on it counts.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").lock_file().ends_with("engine.lock"));
    /// ```
    #[must_use]
    pub fn lock_file(&self) -> PathBuf {
        self.root.join("engine.lock")
    }

    /// `daemon.log`: what the background engine prints.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").log_file().ends_with("daemon.log"));
    /// ```
    #[must_use]
    pub fn log_file(&self) -> PathBuf {
        self.root.join("daemon.log")
    }

    /// `transfers/`: one record per transfer, so transfers survive engine restarts.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").transfers_dir().ends_with("transfers"));
    /// ```
    #[must_use]
    pub fn transfers_dir(&self) -> PathBuf {
        self.root.join("transfers")
    }

    /// `ip_filter.txt`: the IP filter's ranges, one `first<TAB>last<TAB>description` a line.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").ip_filter_file().ends_with("ip_filter.txt"));
    /// ```
    #[must_use]
    pub fn ip_filter_file(&self) -> PathBuf {
        self.root.join("ip_filter.txt")
    }

    /// `incoming/`: `.torrent` files fetched from URLs before they are handed to the engine.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").incoming_dir().ends_with("incoming"));
    /// ```
    #[must_use]
    pub fn incoming_dir(&self) -> PathBuf {
        self.root.join("incoming")
    }

    /// `i2p/`: the built-in I2P router's keys and the routers it knows.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").i2p_dir().ends_with("i2p"));
    /// ```
    #[must_use]
    pub fn i2p_dir(&self) -> PathBuf {
        self.root.join("i2p")
    }

    /// `identity.dat`: the IceBridge identity, in FrostWire's file format.
    ///
    /// ```
    /// assert!(frostwire::paths::Home::at("/a").identity_file().ends_with("identity.dat"));
    /// ```
    #[must_use]
    pub fn identity_file(&self) -> PathBuf {
        self.root.join("identity.dat")
    }
}

fn downloads_dir() -> PathBuf {
    #[cfg(windows)]
    let home = std::env::var_os("USERPROFILE")
        .map(PathBuf::from)
        .filter(|p| p.is_absolute())
        .or_else(dirs::home_dir);
    #[cfg(not(windows))]
    let home = dirs::home_dir();
    home.unwrap_or_else(|| PathBuf::from(".")).join("Downloads")
}

/// Default folder for downloaded content: `~/Downloads/FrostWire`.
///
/// ```
/// assert!(frostwire::paths::default_save_dir().ends_with("Downloads/FrostWire"));
/// ```
#[must_use]
pub fn default_save_dir() -> PathBuf {
    downloads_dir().join("FrostWire")
}

/// Default folder for user-visible torrent files.
pub(crate) fn torrents_dir() -> PathBuf {
    downloads_dir().join("Torrents")
}

/// Writes `bytes` to `path` atomically (a temporary file in the same folder, then a rename),
/// private to the user on Unix when `private` is set.
///
/// # Errors
/// [`crate::error::ErrorCode::Io`] when writing or renaming fails.
///
/// ```
/// let p = std::env::temp_dir().join(format!("fw-doc-atomic-{}.txt", std::process::id()));
/// frostwire::paths::write_atomic(&p, b"hello", true).unwrap();
/// assert_eq!(std::fs::read(&p).unwrap(), b"hello");
/// std::fs::remove_file(p).unwrap();
/// ```
pub fn write_atomic(path: &Path, bytes: &[u8], private: bool) -> Result<()> {
    use std::io::Write;
    static COUNTER: std::sync::atomic::AtomicU64 = std::sync::atomic::AtomicU64::new(0);
    let n = COUNTER.fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    let mut name = path.file_name().unwrap_or_default().to_os_string();
    name.push(format!(".{}-{n}.tmp", std::process::id()));
    let tmp = path.with_file_name(name);
    let mut options = std::fs::OpenOptions::new();
    // create_new: never follow or reuse a file someone else put there.
    options.write(true).create_new(true);
    #[cfg(unix)]
    {
        use std::os::unix::fs::OpenOptionsExt;
        options.mode(if private { 0o600 } else { 0o644 });
    }
    #[cfg(not(unix))]
    let _ = private;
    let what = format!("writing {}", path.display());
    let mut file = options.open(&tmp).map_err(|e| FwError::io(&what, &e))?;
    let written = file.write_all(bytes).and_then(|()| file.sync_all());
    drop(file);
    written
        .and_then(|()| std::fs::rename(&tmp, path))
        .map_err(|e| {
            let _ = std::fs::remove_file(&tmp);
            FwError::io(&what, &e)
        })?;
    sync_parent(path);
    Ok(())
}

/// Best effort: not all filesystems support syncing directory entries.
pub(crate) fn sync_parent(path: &Path) {
    #[cfg(not(unix))]
    let _ = path;
    #[cfg(unix)]
    if let Some(dir) = path.parent() {
        let _ = std::fs::File::open(dir).and_then(|file| file.sync_all());
    }
}
