// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Persisted settings (`settings.json` in the home) and their stable key names.
//!
//! Keys are `snake_case`, grouped with dots (`i2p.port`). `fw settings set` parses the text a
//! person types (`2M`, `on`, a path); JSON output always carries the typed value. A missing or
//! partial `settings.json` is fine: every key has a default.
//!
//! ```
//! use frostwire::settings::Settings;
//! let mut s = Settings::default();
//! s.set("download_limit", "2M").unwrap();
//! assert_eq!(s.download_limit, 2 * 1024 * 1024);
//! assert_eq!(s.get("download_limit").unwrap(), serde_json::json!(2097152));
//! assert!(s.set("no_such_key", "1").is_err());
//! ```

use crate::error::{ErrorCode, FwError, Result};
use crate::paths::{Home, default_save_dir, write_atomic};
use crate::units::{parse_bool, parse_duration, parse_ratio, parse_size};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::path::PathBuf;

/// What the built-in I2P router gives to other users' tunnels unless `i2p.share` says otherwise:
/// 64 KiB/s each way.
///
/// ```
/// assert_eq!(frostwire::settings::DEFAULT_I2P_SHARE, 64 * 1024);
/// ```
pub const DEFAULT_I2P_SHARE: u64 = 64 * 1024;

/// I2P settings: which router FrostWire uses, and how to reach one it does not run itself.
///
/// ```
/// let i2p = frostwire::settings::I2pSettings::default();
/// assert_eq!(i2p.port, 7656);
/// assert!(!i2p.enabled);
/// assert_eq!(i2p.router, frostwire::router::RouterKind::Builtin);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(default)]
pub struct I2pSettings {
    /// Whether BitTorrent uses the I2P router (`fw i2p start` / `fw i2p stop`).
    pub enabled: bool,
    /// FrostWire's own router, or one that already runs.
    pub router: crate::router::RouterKind,
    /// Whether the built-in router may fetch its first routers over HTTPS when it knows too
    /// few. Without it, a new router finds nobody.
    pub reseed: bool,
    /// Bytes per second, each way, that the built-in router gives to tunnels of other I2P
    /// users, which is how the network stays up. 0 gives none; below 12 KiB/s the network
    /// uses it for nothing.
    pub share: u64,
    /// The external router's SAM bridge host.
    pub host: String,
    /// The external router's SAM bridge port (7656 on a stock router).
    pub port: u16,
    /// Whether torrents may mix I2P and clearnet peers.
    pub allow_mixed: bool,
    /// The network new transfers use unless `fw download --network` says otherwise.
    pub default_network: crate::network::NetworkMode,
}

impl Default for I2pSettings {
    fn default() -> Self {
        I2pSettings {
            enabled: false,
            router: crate::router::RouterKind::Builtin,
            reseed: true,
            share: DEFAULT_I2P_SHARE,
            host: "127.0.0.1".to_string(),
            port: 7656,
            allow_mixed: true,
            default_network: crate::network::NetworkMode::Mixed,
        }
    }
}

/// IceBridge settings.
///
/// ```
/// let s = frostwire::settings::IcebridgeSettings::default();
/// assert_eq!(s.enabled, None); // never chosen: on
/// assert_eq!(s.share_seeding, None); // never chosen: on, once the person was told
/// ```
#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(default)]
pub struct IcebridgeSettings {
    /// Whether the engine runs the IceBridge node (`fw icebridge start` / `stop`). Absent
    /// while the person never chose, which means on.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub enabled: Option<bool>,
    /// Whether the node lists the public torrents being seeded. Absent while the person never
    /// chose, which means on once `fw` told them.
    #[serde(skip_serializing_if = "Option::is_none")]
    pub share_seeding: Option<bool>,
}

/// Search settings: which web search engines `fw search` asks. Separate from IceBridge's
/// distributed search, which has its own settings.
///
/// ```
/// let search = frostwire::settings::SearchSettings::default();
/// assert!(search.web);
/// assert_eq!(search.engines, "all");
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(default)]
pub struct SearchSettings {
    /// Whether `fw search` asks web search engines at all. Off, it asks none unless
    /// `--engine` names some.
    pub web: bool,
    /// The web search engines asked by default: `all`, or their names, comma separated
    /// (`apibay,nyaa`).
    pub engines: String,
}

impl Default for SearchSettings {
    fn default() -> Self {
        SearchSettings {
            web: true,
            engines: "all".to_string(),
        }
    }
}

impl SearchSettings {
    /// The web search engines `fw search` asks when `--engine` is not given: none while
    /// [`SearchSettings::web`] is off. Unknown names (from a hand-edited file) are skipped.
    ///
    /// ```
    /// use frostwire::search::Engine;
    /// let mut s = frostwire::settings::SearchSettings::default();
    /// assert_eq!(s.enabled_engines(), Engine::ALL.to_vec());
    /// s.engines = "nyaa, apibay, nope".into();
    /// assert_eq!(s.enabled_engines(), vec![Engine::Nyaa, Engine::ApiBay]);
    /// s.web = false;
    /// assert_eq!(s.enabled_engines(), vec![]);
    /// ```
    #[must_use]
    pub fn enabled_engines(&self) -> Vec<crate::search::Engine> {
        if !self.web {
            return Vec::new();
        }
        if self.engines.trim().eq_ignore_ascii_case("all") {
            return crate::search::Engine::ALL.to_vec();
        }
        let mut out = Vec::new();
        for e in self
            .engines
            .split(',')
            .filter_map(crate::search::Engine::from_name)
        {
            if !out.contains(&e) {
                out.push(e);
            }
        }
        out
    }
}

/// Reads a list of web search engine names typed by a person: `all`, or names separated by
/// commas. Returns the text to store (`all`, or the canonical names).
fn parse_engines(value: &str) -> Result<String> {
    let v = value.trim();
    if v.eq_ignore_ascii_case("all") {
        return Ok("all".to_string());
    }
    let known = || {
        crate::search::Engine::ALL
            .iter()
            .map(|e| e.name())
            .collect::<Vec<_>>()
            .join(", ")
    };
    let mut names: Vec<&str> = Vec::new();
    for part in v.split(',').map(str::trim).filter(|p| !p.is_empty()) {
        let e = crate::search::Engine::from_name(part).ok_or_else(|| {
            FwError::invalid(format!("there is no search engine `{part}`"))
                .with_hint(format!("known engines: {}, or all", known()))
        })?;
        if !names.contains(&e.name()) {
            names.push(e.name());
        }
    }
    if names.is_empty() {
        return Err(FwError::invalid("name at least one search engine, or all")
            .with_hint("to turn web search off, use `fw settings set search.web off`"));
    }
    Ok(names.join(","))
}

/// Everything `fw` remembers between runs.
///
/// ```
/// let s = frostwire::settings::Settings::default();
/// assert_eq!(s.download_limit, 0); // unlimited
/// assert!(s.dht);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(default)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent on/off settings persisted as JSON"
)]
pub struct Settings {
    /// Where downloads are saved.
    pub save_dir: PathBuf,
    /// Download limit in bytes per second, 0 for unlimited.
    pub download_limit: u64,
    /// Upload limit in bytes per second, 0 for unlimited.
    pub upload_limit: u64,
    /// Total upload allowance per UTC day in bytes. Zero means unlimited.
    pub upload_budget_daily: u64,
    /// Total upload allowance per UTC calendar month in bytes. Zero means unlimited.
    pub upload_budget_monthly: u64,
    /// Upload threshold for each completed download in bytes. Zero means unlimited.
    pub seed_bytes_limit: u64,
    /// The BitTorrent listen port; 0 lets the system pick one each time the engine starts.
    pub listen_port: u16,
    /// Advanced: libtorrent `listen_interfaces` (`127.0.0.1:0`, `0.0.0.0:6881,[::]:6881`);
    /// overrides `listen_port` when not empty.
    pub listen_interfaces: String,
    /// The most peer connections at once.
    pub max_connections: u32,
    /// Use the BitTorrent DHT (trackerless peers).
    pub dht: bool,
    /// Local peer discovery on the LAN.
    pub lsd: bool,
    /// Open the listen port on the router with UPnP.
    pub upnp: bool,
    /// Open the listen port on the router with NAT-PMP.
    pub natpmp: bool,
    /// VPN-Drop protection: BitTorrent only runs while a VPN is connected.
    pub vpn_required: bool,
    /// The share ratio at which a complete transfer stops seeding; 0 for no limit.
    pub seed_ratio_limit: crate::seeding::Ratio,
    /// Seconds a complete transfer seeds before it stops; 0 for no limit.
    pub seed_time_limit: u64,
    /// Whether complete transfers are seeded at all.
    pub seeding: bool,
    /// The I2P router.
    pub i2p: I2pSettings,
    /// Web search engines.
    pub search: SearchSettings,
    /// The IceBridge node.
    pub icebridge: IcebridgeSettings,
    /// Send anonymous crash and freeze reports ([`crate::reports`]).
    pub reports: bool,
    /// Ask GitHub once a day whether a newer fw exists ([`crate::update`]). Never installs it.
    pub update_check: bool,
}

impl Default for Settings {
    fn default() -> Self {
        Settings {
            save_dir: default_save_dir(),
            download_limit: 0,
            upload_limit: 0,
            upload_budget_daily: 0,
            upload_budget_monthly: 0,
            seed_bytes_limit: 0,
            seed_ratio_limit: crate::seeding::Ratio::UNLIMITED,
            seed_time_limit: 0,
            seeding: true,
            listen_port: 0,
            listen_interfaces: String::new(),
            max_connections: 200,
            dht: true,
            lsd: true,
            upnp: true,
            natpmp: true,
            vpn_required: false,
            i2p: I2pSettings::default(),
            search: SearchSettings::default(),
            icebridge: IcebridgeSettings::default(),
            reports: true,
            update_check: true,
        }
    }
}

/// One settings key: its name, what kind of value it holds and what it does.
///
/// ```
/// let key = frostwire::settings::KEYS.iter().find(|k| k.name == "save_dir").unwrap();
/// assert_eq!(key.kind, "path");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Key {
    /// The stable name (`i2p.port`).
    pub name: &'static str,
    /// `ratio`, `duration`, `path`, `bytes`, `bytes_per_second`, `port`, `string`, `count`, `bool`, `engines` or `network`.
    pub kind: &'static str,
    /// One line for `fw settings list`.
    pub description: &'static str,
}

/// Every settings key, in display order.
pub const KEYS: [Key; 31] = [
    Key {
        name: "save_dir",
        kind: "path",
        description: "where downloads are saved",
    },
    Key {
        name: "download_limit",
        kind: "bytes_per_second",
        description: "download limit (500K, 2M, unlimited)",
    },
    Key {
        name: "upload_limit",
        kind: "bytes_per_second",
        description: "upload limit (500K, 2M, unlimited)",
    },
    Key {
        name: "upload_budget_daily",
        kind: "bytes",
        description: "total upload allowance per UTC day (10G, unlimited)",
    },
    Key {
        name: "upload_budget_monthly",
        kind: "bytes",
        description: "total upload allowance per UTC calendar month (200G, unlimited)",
    },
    Key {
        name: "seed_bytes_limit",
        kind: "bytes",
        description: "stop seeding a download at this much total upload (5G, unlimited)",
    },
    Key {
        name: "seed_ratio_limit",
        kind: "ratio",
        description: "stop seeding at this share ratio (1.5, 2, unlimited)",
    },
    Key {
        name: "seed_time_limit",
        kind: "duration",
        description: "stop seeding after this long (30m, 12h, 7d, unlimited)",
    },
    Key {
        name: "seeding",
        kind: "bool",
        description: "seed complete downloads (off: stop as soon as they finish)",
    },
    Key {
        name: "listen_port",
        kind: "port",
        description: "BitTorrent listen port, 0 for a random one",
    },
    Key {
        name: "listen_interfaces",
        kind: "string",
        description: "advanced: libtorrent listen_interfaces, overrides listen_port",
    },
    Key {
        name: "max_connections",
        kind: "count",
        description: "most peer connections at once",
    },
    Key {
        name: "dht",
        kind: "bool",
        description: "use the BitTorrent DHT",
    },
    Key {
        name: "lsd",
        kind: "bool",
        description: "local peer discovery on the LAN",
    },
    Key {
        name: "upnp",
        kind: "bool",
        description: "open the listen port with UPnP",
    },
    Key {
        name: "natpmp",
        kind: "bool",
        description: "open the listen port with NAT-PMP",
    },
    Key {
        name: "vpn_required",
        kind: "bool",
        description: "VPN-Drop protection: BitTorrent runs only behind a VPN",
    },
    Key {
        name: "i2p.enabled",
        kind: "bool",
        description: "use the I2P router (fw i2p start/stop)",
    },
    Key {
        name: "i2p.router",
        kind: "router",
        description: "which I2P router: builtin (FrostWire's own) or external (i2p.host, i2p.port)",
    },
    Key {
        name: "i2p.reseed",
        kind: "bool",
        description: "let the built-in I2P router fetch its first routers over HTTPS",
    },
    Key {
        name: "i2p.share",
        kind: "bytes_per_second",
        description: "bandwidth each way the built-in I2P router gives to other I2P users' tunnels (64K, 0 for none)",
    },
    Key {
        name: "i2p.host",
        kind: "string",
        description: "SAM bridge host of the external I2P router",
    },
    Key {
        name: "i2p.port",
        kind: "port",
        description: "SAM bridge port of the external I2P router",
    },
    Key {
        name: "i2p.allow_mixed",
        kind: "bool",
        description: "let torrents mix I2P and clearnet peers",
    },
    Key {
        name: "i2p.default_network",
        kind: "network",
        description: "network of new transfers: mixed, i2p (only) or clearnet (only)",
    },
    Key {
        name: "search.web",
        kind: "bool",
        description: "fw search asks web search engines (off: none, unless --engine)",
    },
    Key {
        name: "search.engines",
        kind: "engines",
        description: "web search engines asked by default: all, or names (apibay,nyaa)",
    },
    Key {
        name: "icebridge.enabled",
        kind: "bool",
        description: "run the IceBridge node, FrostWire's peer-to-peer search (fw icebridge start/stop)",
    },
    Key {
        name: "icebridge.share_seeding",
        kind: "bool",
        description: "let IceBridge peers find and browse the public torrents you seed (never private or I2P only ones)",
    },
    Key {
        name: "reports",
        kind: "bool",
        description: "send anonymous crash and freeze reports to FrostWire's developers",
    },
    Key {
        name: "update_check",
        kind: "bool",
        description: "ask GitHub once a day whether a newer fw exists, and say so (never installs it)",
    },
];

fn unknown_key(key: &str) -> FwError {
    FwError::new(ErrorCode::NotFound, format!("there is no setting `{key}`"))
        .with_hint("list the settings with `fw settings list`")
}

/// Parses a byte allowance. Rates and fractions rounding to zero cannot set a budget.
///
/// # Errors
/// Returns an invalid input error for a rate, malformed size or sub-byte allowance.
///
/// ```
/// assert_eq!(frostwire::settings::parse_budget("2G").unwrap(), 2 << 30);
/// assert!(frostwire::settings::parse_budget("2G/s").is_err());
/// ```
pub fn parse_budget(value: &str) -> Result<u64> {
    let bytes = parse_size(value)?;
    if value.contains('/') || (bytes == 0 && value.bytes().any(|b| matches!(b, b'1'..=b'9'))) {
        return Err(FwError::invalid(
            "use a byte count such as 500M, 2G or unlimited",
        ));
    }
    Ok(bytes)
}

/// Reads `i2p.share`: a rate such as `64k` or `1m`, or 0 for none. "unlimited" means nothing
/// here, as a share is always a limit.
fn parse_share(value: &str) -> Result<u64> {
    if matches!(
        value.trim().to_ascii_lowercase().as_str(),
        "unlimited" | "none"
    ) {
        return Err(FwError::invalid(format!("`{value}` is not a rate"))
            .with_hint("use a rate such as 64k, or 0 to give none"));
    }
    parse_size(value)
}

fn parse_port(value: &str) -> Result<u16> {
    value.trim().parse::<u16>().map_err(|_| {
        FwError::invalid(format!("`{value}` is not a port")).with_hint("use 0 to 65535")
    })
}

impl Settings {
    /// Reads `settings.json` from `home`; defaults when the file does not exist.
    ///
    /// # Errors
    /// [`ErrorCode::Io`] when the file cannot be read, [`ErrorCode::InvalidInput`] when it is
    /// not valid JSON.
    ///
    /// ```
    /// let home = frostwire::paths::Home::at("/nonexistent/fw-home");
    /// assert_eq!(frostwire::settings::Settings::load(&home).unwrap(),
    ///            frostwire::settings::Settings::default());
    /// ```
    pub fn load(home: &Home) -> Result<Self> {
        let path = home.settings_file();
        match std::fs::read(&path) {
            Ok(bytes) => serde_json::from_slice(&bytes).map_err(|e| {
                FwError::invalid(format!("{} is not valid: {e}", path.display()))
                    .with_hint("fix the file or reset it with `fw settings reset`")
            }),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(Settings::default()),
            Err(e) => Err(FwError::io(&format!("reading {}", path.display()), &e)),
        }
        .map(|mut s: Settings| {
            // Someone who stopped the node of an older fw stays without it.
            if s.icebridge.enabled.is_none() && crate::icebridge::stopped_before(home) {
                s.icebridge.enabled = Some(false);
            }
            s
        })
    }

    /// Writes `settings.json` into `home` (created when missing).
    ///
    /// # Errors
    /// [`ErrorCode::Io`] when the file cannot be written.
    ///
    /// ```
    /// let dir = std::env::temp_dir().join(format!("fw-doc-settings-{}", std::process::id()));
    /// let home = frostwire::paths::Home::at(&dir);
    /// let mut s = frostwire::settings::Settings::default();
    /// s.dht = false;
    /// s.save(&home).unwrap();
    /// assert!(!frostwire::settings::Settings::load(&home).unwrap().dht);
    /// std::fs::remove_dir_all(dir).unwrap();
    /// ```
    pub fn save(&self, home: &Home) -> Result<()> {
        home.ensure()?;
        let bytes = serde_json::to_vec_pretty(self)
            .map_err(|e| FwError::internal(format!("encoding settings: {e}")))?;
        write_atomic(&home.settings_file(), &bytes, true)
    }

    /// The typed value of one key as JSON.
    ///
    /// # Errors
    /// [`ErrorCode::NotFound`] for an unknown key.
    ///
    /// ```
    /// let s = frostwire::settings::Settings::default();
    /// assert_eq!(s.get("i2p.port").unwrap(), serde_json::json!(7656));
    /// ```
    pub fn get(&self, key: &str) -> Result<serde_json::Value> {
        use serde_json::json;
        Ok(match key {
            "save_dir" => json!(self.save_dir),
            "download_limit" => json!(self.download_limit),
            "upload_limit" => json!(self.upload_limit),
            "upload_budget_daily" => json!(self.upload_budget_daily),
            "upload_budget_monthly" => json!(self.upload_budget_monthly),
            "seed_bytes_limit" => json!(self.seed_bytes_limit),
            "seed_ratio_limit" => json!(self.seed_ratio_limit),
            "seed_time_limit" => json!(self.seed_time_limit),
            "seeding" => json!(self.seeding),
            "listen_port" => json!(self.listen_port),
            "listen_interfaces" => json!(self.listen_interfaces),
            "max_connections" => json!(self.max_connections),
            "dht" => json!(self.dht),
            "lsd" => json!(self.lsd),
            "upnp" => json!(self.upnp),
            "natpmp" => json!(self.natpmp),
            "vpn_required" => json!(self.vpn_required),
            "i2p.enabled" => json!(self.i2p.enabled),
            "i2p.router" => json!(self.i2p.router),
            "i2p.reseed" => json!(self.i2p.reseed),
            "i2p.share" => json!(self.i2p.share),
            "i2p.host" => json!(self.i2p.host),
            "i2p.port" => json!(self.i2p.port),
            "i2p.allow_mixed" => json!(self.i2p.allow_mixed),
            "i2p.default_network" => json!(self.i2p.default_network),
            "search.web" => json!(self.search.web),
            "search.engines" => json!(self.search.engines),
            "icebridge.enabled" => json!(self.icebridge.enabled.unwrap_or(true)),
            "icebridge.share_seeding" => json!(self.icebridge.share_seeding.unwrap_or(true)),
            "reports" => json!(self.reports),
            "update_check" => json!(self.update_check),
            _ => return Err(unknown_key(key)),
        })
    }

    /// Sets one key from the text a person typed.
    ///
    /// # Errors
    /// [`ErrorCode::NotFound`] for an unknown key, [`ErrorCode::InvalidInput`] for a value the
    /// key cannot hold.
    ///
    /// ```
    /// let mut s = frostwire::settings::Settings::default();
    /// s.set("upnp", "off").unwrap();
    /// s.set("listen_port", "6881").unwrap();
    /// assert!(!s.upnp);
    /// assert_eq!(s.listen_port, 6881);
    /// assert!(s.set("listen_port", "70000").is_err());
    /// ```
    pub fn set(&mut self, key: &str, value: &str) -> Result<()> {
        match key {
            "save_dir" => {
                if value.trim().is_empty() {
                    return Err(FwError::invalid("the save folder cannot be empty"));
                }
                self.save_dir = absolute(PathBuf::from(value.trim()));
            }
            "download_limit" => self.download_limit = parse_size(value)?,
            "upload_limit" => self.upload_limit = parse_size(value)?,
            "upload_budget_daily" => self.upload_budget_daily = parse_budget(value)?,
            "upload_budget_monthly" => self.upload_budget_monthly = parse_budget(value)?,
            "seed_bytes_limit" => self.seed_bytes_limit = parse_budget(value)?,
            "seed_ratio_limit" => self.seed_ratio_limit = parse_ratio(value)?,
            "seed_time_limit" => self.seed_time_limit = parse_duration(value)?,
            "seeding" => self.seeding = parse_bool(value)?,
            "listen_port" => self.listen_port = parse_port(value)?,
            "listen_interfaces" => self.listen_interfaces = value.trim().to_string(),
            "max_connections" => {
                self.max_connections = value.trim().parse::<u32>().map_err(|_| {
                    FwError::invalid(format!("`{value}` is not a number of connections"))
                })?;
            }
            "dht" => self.dht = parse_bool(value)?,
            "lsd" => self.lsd = parse_bool(value)?,
            "upnp" => self.upnp = parse_bool(value)?,
            "natpmp" => self.natpmp = parse_bool(value)?,
            "vpn_required" => self.vpn_required = parse_bool(value)?,
            "i2p.enabled" => self.i2p.enabled = parse_bool(value)?,
            "i2p.router" => self.i2p.router = crate::router::RouterKind::parse(value)?,
            "i2p.reseed" => self.i2p.reseed = parse_bool(value)?,
            "i2p.share" => self.i2p.share = parse_share(value)?,
            "i2p.host" => {
                if value.trim().is_empty() {
                    return Err(FwError::invalid("the I2P host cannot be empty"));
                }
                self.i2p.host = value.trim().to_string();
            }
            "i2p.port" => self.i2p.port = parse_port(value)?,
            "i2p.allow_mixed" => self.i2p.allow_mixed = parse_bool(value)?,
            "i2p.default_network" => {
                self.i2p.default_network = crate::network::NetworkMode::parse(value)?;
            }
            "search.web" => self.search.web = parse_bool(value)?,
            "search.engines" => self.search.engines = parse_engines(value)?,
            "icebridge.enabled" => self.icebridge.enabled = Some(parse_bool(value)?),
            "icebridge.share_seeding" => {
                self.icebridge.share_seeding = Some(parse_bool(value)?);
            }
            "reports" => self.reports = parse_bool(value)?,
            "update_check" => self.update_check = parse_bool(value)?,
            _ => return Err(unknown_key(key)),
        }
        Ok(())
    }

    /// Puts one key back to its default.
    ///
    /// # Errors
    /// [`ErrorCode::NotFound`] for an unknown key.
    ///
    /// ```
    /// let mut s = frostwire::settings::Settings::default();
    /// s.set("dht", "off").unwrap();
    /// s.reset_key("dht").unwrap();
    /// assert!(s.dht);
    /// ```
    pub fn reset_key(&mut self, key: &str) -> Result<()> {
        let defaults = Settings::default();
        let value = defaults.get(key)?;
        let text = match value {
            serde_json::Value::String(s) => s,
            other => other.to_string(),
        };
        if key == "listen_interfaces" {
            self.listen_interfaces = String::new();
            return Ok(());
        }
        if key == "icebridge.enabled" {
            self.icebridge.enabled = None;
            return Ok(());
        }
        if key == "icebridge.share_seeding" {
            self.icebridge.share_seeding = None;
            return Ok(());
        }
        self.set(key, &text)
    }
}

/// Makes a path absolute against the current directory (without touching the file system).
///
/// ```
/// let p = frostwire::settings::absolute(std::path::PathBuf::from("downloads"));
/// assert!(p.is_absolute());
/// ```
#[must_use]
pub fn absolute(path: PathBuf) -> PathBuf {
    if path.is_absolute() {
        return path;
    }
    std::path::absolute(&path).unwrap_or(path)
}
