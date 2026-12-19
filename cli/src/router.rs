// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! FrostWire's own I2P router (the `frostwire-i2p` crate), run inside the background engine.
//!
//! `fw i2p start` turns it on, and it lives as long as the engine does. [`Builtin::sync`] is
//! called about once a second: it starts or stops the router to match the settings, starts a
//! crashed one again, and says where its SAM bridge is once it can carry traffic. Only then is
//! libtorrent told about it, so no I2P session is opened against a router that has no tunnels.
//!
//! The router makes connections of its own to the internet, so VPN-Drop protection stops it
//! while no VPN is connected.
//!
//! Like every I2P router, it carries tunnels of other users within a share of bandwidth
//! (`i2p.share`), and accepts links from other routers. It asks the home router with UPnP to
//! forward its port only when `upnp` is on and VPN-Drop protection is off: a mapping on the home
//! router would publish the address that the VPN hides.
//!
//! ```
//! use frostwire::router::{Builtin, Phase, Want};
//!
//! # let dir = std::env::temp_dir().join(format!("fw-router-doc-{}", std::process::id()));
//! let router = Builtin::new(&dir);
//! assert_eq!(router.status().phase, Phase::Off);
//! // `reseed: false` keeps this example offline; such a router finds nobody to talk to.
//! let want = Want::On { reseed: false, share: 0, upnp: false };
//! assert_eq!(router.sync(want), None, "no tunnels yet");
//! assert_eq!(router.status().phase, Phase::Starting);
//! router.sync(Want::Off);
//! assert_eq!(router.status().phase, Phase::Off);
//! # std::fs::remove_dir_all(dir).unwrap();
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::net::{Ipv4Addr, SocketAddr};
use std::path::PathBuf;
use std::sync::{Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

/// How long a router that failed stays down before it is started again.
pub const RETRY_AFTER: Duration = Duration::from_secs(30);

/// Public BitTorrent trackers inside I2P, `name=destination` per line. A router finds names that
/// do not end in `.b32.i2p` only in its address book, and a new router's is empty.
///
/// ```
/// assert!(frostwire::router::TRACKERS.contains("tracker2.postman.i2p="));
/// ```
pub const TRACKERS: &str = include_str!("i2p_trackers.txt");

/// The address book `current` with the trackers of [`TRACKERS`] it does not name yet, or `None`
/// when it names them all. Lines that are there stay as they are, whatever they say.
///
/// ```
/// use frostwire::router::with_trackers;
/// let mine = "tracker2.postman.i2p=MyOwn\n";
/// let book = with_trackers(mine).unwrap();
/// assert!(book.starts_with(mine));
/// assert_eq!(book.matches("tracker2.postman.i2p=").count(), 1);
/// assert!(book.contains("\nopentracker.dg2.i2p="));
/// assert_eq!(with_trackers(&book), None);
/// ```
#[must_use]
pub fn with_trackers(current: &str) -> Option<String> {
    let name = |line: &str| {
        line.split_once('=')
            .map(|(n, _)| n.trim().to_ascii_lowercase())
    };
    let known: std::collections::HashSet<String> = current.lines().filter_map(name).collect();
    let missing: Vec<&str> = TRACKERS
        .lines()
        .filter(|l| !l.starts_with('#') && name(l).is_some_and(|n| !known.contains(&n)))
        .collect();
    if missing.is_empty() {
        return None;
    }
    let gap = if current.is_empty() || current.ends_with('\n') {
        ""
    } else {
        "\n"
    };
    Some(format!("{current}{gap}{}\n", missing.join("\n")))
}

/// Which router `fw` uses.
///
/// ```
/// use frostwire::router::RouterKind;
/// assert_eq!(RouterKind::default(), RouterKind::Builtin);
/// assert_eq!(RouterKind::parse("External").unwrap(), RouterKind::External);
/// assert!(RouterKind::parse("tor").is_err());
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum RouterKind {
    /// FrostWire's own router, inside the engine.
    #[default]
    Builtin,
    /// A router somebody else runs (i2pd, Java I2P), reached at `i2p.host` and `i2p.port`.
    External,
}

impl RouterKind {
    /// Reads what a person typed: `builtin` (or `built-in`) or `external`, any case.
    ///
    /// # Errors
    /// [`crate::error::ErrorCode::InvalidInput`] for anything else.
    ///
    /// ```
    /// use frostwire::router::RouterKind;
    /// assert_eq!(RouterKind::parse(" built-in ").unwrap(), RouterKind::Builtin);
    /// ```
    pub fn parse(text: &str) -> crate::error::Result<Self> {
        match text.trim().to_ascii_lowercase().as_str() {
            "builtin" | "built-in" => Ok(RouterKind::Builtin),
            "external" => Ok(RouterKind::External),
            _ => Err(
                crate::error::FwError::invalid(format!("`{text}` is not an I2P router"))
                    .with_hint("use builtin or external"),
            ),
        }
    }
}

/// What the engine wants from its router.
///
/// ```
/// assert_ne!(frostwire::router::Want::Off, frostwire::router::Want::NoVpn);
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Want {
    /// It is not used.
    Off,
    /// It is used, but VPN-Drop protection holds it back.
    NoVpn,
    /// It should run.
    On {
        /// Whether it may fetch its first routers over HTTPS.
        reseed: bool,
        /// Bytes per second, each way, for tunnels of others.
        share: u64,
        /// Whether it may ask the home router with UPnP to forward its port.
        upnp: bool,
    },
}

/// What the built-in router is doing.
///
/// ```
/// assert!(frostwire::router::Phase::Ready.advice().contains("ready"));
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Phase {
    /// It does not run.
    #[default]
    Off,
    /// It looks for other routers and builds tunnels.
    Starting,
    /// It can carry traffic, and BitTorrent uses it.
    Ready,
    /// VPN-Drop protection holds it back until a VPN is connected.
    NoVpn,
    /// It could not start, or crashed. The engine tries again after [`RETRY_AFTER`].
    Failed,
}

impl Phase {
    /// What to tell a person about it.
    ///
    /// ```
    /// assert!(frostwire::router::Phase::Off.advice().contains("fw start"));
    /// ```
    #[must_use]
    pub fn advice(self) -> &'static str {
        match self {
            Phase::Off => "the built-in router runs with the engine: start it with `fw start`",
            Phase::Starting => {
                "finding other routers and building tunnels; this can take a few minutes the first time. Look again with `fw i2p status`"
            }
            Phase::Ready => "the built-in router is ready",
            Phase::NoVpn => {
                "VPN-Drop protection is on and no VPN is connected: the router starts when one is"
            }
            Phase::Failed => "the built-in router failed; the engine tries again every 30 seconds",
        }
    }
}

/// The built-in router at one moment.
///
/// ```
/// let s = frostwire::router::RouterStatus::default();
/// assert!(s.sam_address.is_none() && s.peers == 0);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Default, Serialize, Deserialize, JsonSchema)]
pub struct RouterStatus {
    /// What it is doing.
    pub phase: Phase,
    /// Where its SAM bridge listens, on loopback, while it runs.
    pub sam_address: Option<SocketAddr>,
    /// Routers it is linked to.
    pub peers: usize,
    /// Routers it knows.
    pub known_routers: usize,
    /// Tunnels into it that are up.
    pub inbound_tunnels: usize,
    /// Tunnels out of it that are up.
    pub outbound_tunnels: usize,
    /// The last thing that went wrong, if anything did.
    pub last_error: Option<String>,
    /// Where other routers can dial it, once it knows; `None` behind a NAT it cannot open.
    pub public_address: Option<SocketAddr>,
    /// Tunnels of other I2P users that pass through it now.
    pub transit_tunnels: usize,
    /// Bytes of other users' traffic it has passed on since it started.
    pub transit_bytes: u64,
    /// Links over SSU2, I2P's transport over UDP; the other links are over TCP.
    #[serde(default)]
    pub ssu2_links: usize,
    /// Whether other routers reach its UDP port, as their last test found; `None` before one
    /// ended. They test again every 20 minutes.
    #[serde(default)]
    pub udp: Option<Reach>,
    /// The same for the computer's IPv6 address, if it has a public one. The router publishes that
    /// address only once others reach it.
    #[serde(default)]
    pub ipv6: Option<Reach>,
}

/// Whether other routers reach the router, as one of their tests found.
///
/// ```
/// use frostwire::router::Reach;
/// assert_eq!(Reach::from(i2p::Reachability::Firewalled), Reach::Firewalled);
/// assert_eq!(Reach::Firewalled.describe(), "firewalled, reached through introducers");
/// ```
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum Reach {
    /// They can dial it.
    Reachable,
    /// Only routers it sent something to first get through.
    Firewalled,
    /// A NAT gives each router it talks to another port: nobody can dial it.
    SymmetricNat,
    /// The test did not tell.
    Unknown,
}

impl From<i2p::Reachability> for Reach {
    fn from(reach: i2p::Reachability) -> Self {
        match reach {
            i2p::Reachability::Reachable => Self::Reachable,
            i2p::Reachability::Firewalled => Self::Firewalled,
            i2p::Reachability::SymmetricNat => Self::SymmetricNat,
            i2p::Reachability::Unknown => Self::Unknown,
        }
    }
}

impl Reach {
    /// A few words for people.
    #[must_use]
    pub const fn describe(self) -> &'static str {
        match self {
            Self::Reachable => "reachable",
            Self::Firewalled => "firewalled, reached through introducers",
            Self::SymmetricNat => "behind a symmetric NAT",
            Self::Unknown => "not known yet",
        }
    }
}

#[derive(Default)]
struct Inner {
    running: Option<i2p::Router>,
    /// What it was started for; another wish starts it again.
    started: Option<Want>,
    no_vpn: bool,
    was_ready: bool,
    /// Why it is down although it should run, and when it went down.
    failure: Option<(String, Instant)>,
}

/// The engine's own router: at most one, started and stopped by [`Builtin::sync`].
pub struct Builtin {
    dir: PathBuf,
    inner: Mutex<Inner>,
}

impl Builtin {
    /// A router that keeps its keys and the routers it knows in `dir`. Starts nothing.
    ///
    /// ```
    /// let r = frostwire::router::Builtin::new("/nowhere");
    /// assert!(r.status().last_error.is_none());
    /// ```
    #[must_use]
    pub fn new(dir: impl Into<PathBuf>) -> Self {
        Builtin {
            dir: dir.into(),
            inner: Mutex::default(),
        }
    }

    fn lock(&self) -> MutexGuard<'_, Inner> {
        self.inner.lock().unwrap_or_else(PoisonError::into_inner)
    }

    /// Makes the router match `want` and returns the address of its SAM bridge once it can
    /// carry traffic. A failure to start is logged and kept for [`Builtin::status`]; the next
    /// call after [`RETRY_AFTER`] tries again. Stopping takes up to a few seconds.
    pub fn sync(&self, want: Want) -> Option<SocketAddr> {
        let mut inner = self.lock();
        inner.no_vpn = want == Want::NoVpn;
        if inner.running.is_some() && inner.started != Some(want) {
            Self::stop(&mut inner);
        }
        let Want::On {
            reseed,
            share,
            upnp,
        } = want
        else {
            inner.failure = None;
            Self::stop(&mut inner);
            return None;
        };
        if let Some(router) = &inner.running {
            let status = router.status();
            if status.state == i2p::State::Stopped {
                let why = status.last_error.unwrap_or_else(|| "it stopped".into());
                crate::daemon_log!("the built-in I2P router failed: {why}");
                inner.failure = Some((why, Instant::now()));
                inner.was_ready = false;
                inner.running = None;
                return None;
            }
            // Once ready, stay so: tunnels come and go, and dropping libtorrent's I2P session
            // each time would cost more than waiting for the next tunnel.
            if status.tunnels_ready && !inner.was_ready {
                crate::daemon_log!("the built-in I2P router is ready");
                inner.was_ready = true;
            }
            return if inner.was_ready {
                router_address(&inner)
            } else {
                None
            };
        }
        if inner
            .failure
            .as_ref()
            .is_some_and(|(_, at)| at.elapsed() < RETRY_AFTER)
        {
            return None;
        }
        if let Err(e) = self.add_trackers() {
            crate::daemon_log!("the I2P address book was not updated: {e}");
        }
        let kib = u32::try_from(share / 1024).unwrap_or(u32::MAX);
        let config = i2p::Config::new(&self.dir)
            .sam(SocketAddr::from((Ipv4Addr::LOCALHOST, 0)))
            .reseed(reseed)
            .share(kib)
            .upnp(upnp);
        match i2p::Router::start(config) {
            Ok(router) => {
                crate::daemon_log!("the built-in I2P router is starting");
                inner.running = Some(router);
                inner.started = Some(want);
                inner.failure = None;
            }
            Err(e) => {
                crate::daemon_log!("the built-in I2P router cannot start: {e}");
                inner.failure = Some((e.to_string(), Instant::now()));
            }
        }
        None
    }

    /// Stops the router if it runs.
    fn stop(inner: &mut Inner) {
        inner.was_ready = false;
        inner.started = None;
        if let Some(router) = inner.running.take() {
            router.stop();
            crate::daemon_log!("the built-in I2P router stopped");
        }
    }

    /// Adds the well-known trackers to the router's address book, `hosts.txt`.
    fn add_trackers(&self) -> std::io::Result<()> {
        let path = self.dir.join("hosts.txt");
        let current = match std::fs::read_to_string(&path) {
            Ok(text) => text,
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => String::new(),
            Err(e) => return Err(e),
        };
        if let Some(book) = with_trackers(&current) {
            std::fs::create_dir_all(&self.dir)?;
            crate::paths::write_atomic(&path, book.as_bytes(), true)
                .map_err(std::io::Error::other)?;
        }
        Ok(())
    }

    /// What the router is doing now.
    #[must_use]
    pub fn status(&self) -> RouterStatus {
        let inner = self.lock();
        let Some(router) = &inner.running else {
            return RouterStatus {
                phase: match (&inner.failure, inner.no_vpn) {
                    (Some(_), _) => Phase::Failed,
                    (None, true) => Phase::NoVpn,
                    (None, false) => Phase::Off,
                },
                last_error: inner.failure.as_ref().map(|(why, _)| why.clone()),
                ..RouterStatus::default()
            };
        };
        let s = router.status();
        RouterStatus {
            phase: if inner.was_ready {
                Phase::Ready
            } else {
                Phase::Starting
            },
            sam_address: router.sam_address(),
            peers: s.peers,
            known_routers: s.known_routers,
            inbound_tunnels: s.inbound_tunnels,
            outbound_tunnels: s.outbound_tunnels,
            last_error: s.last_error,
            public_address: s.public_address,
            transit_tunnels: s.transit_tunnels,
            transit_bytes: s.transit_bytes,
            ssu2_links: s.ssu2_links,
            udp: s.udp_reachability.map(Reach::from),
            ipv6: s.ipv6_reachability.map(Reach::from),
        }
    }
}

fn router_address(inner: &Inner) -> Option<SocketAddr> {
    inner.running.as_ref().and_then(i2p::Router::sam_address)
}
