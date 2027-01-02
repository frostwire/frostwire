// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The daemon's IceBridge node, on by default ([`crate::icebridge::Situation`] says when it
//! runs). It lists the public torrents being seeded ([`crate::icebridge::shares_seeding`]) and
//! those shared by hand.
use crate::{
    error::{ErrorCode, FwError, Result},
    icebridge::{Situation, Waiting, config_file as config},
    magnet::hex,
    paths::{Home, write_atomic},
    search::{ResultKind, SearchResult},
};
use icebridge::{
    app::{
        directory::caps,
        driver::{Client, ServiceApp, lock},
        service::{Event, LocalIndex, LocalTorrent, Service, ServiceConfig},
    },
    identity_file::IdentityFile,
    registry::Role,
    runtime::Handle,
};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::{
    collections::{HashMap, HashSet},
    net::{Ipv4Addr, SocketAddr, ToSocketAddrs},
    path::PathBuf,
    sync::{Arc, Mutex, RwLock, Weak},
    time::{Duration, Instant},
};

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub enum Action {
    Start {
        local: bool,
        bootstrap: Option<SocketAddr>,
        port: u16,
        peers: Vec<SocketAddr>,
    },
    Stop,
    Status,
    Share(PathBuf),
    Unshare(String),
    Search {
        query: String,
        limit: usize,
        seconds: u64,
    },
}

#[derive(Default, Serialize, Deserialize, JsonSchema)]
pub struct Report {
    pub running: bool,
    pub local: bool,
    pub port: u16,
    pub peers: usize,
    /// The info hashes it lists, for searches: shared by hand or being seeded.
    pub shared: Vec<String>,
    /// Those it lists because they are being seeded. Peers can also browse these.
    #[serde(default)]
    pub seeding: Vec<String>,
    #[serde(default)]
    pub dht: Option<Discovery>,
    #[serde(default)]
    pub packets_in: u64,
    #[serde(default)]
    pub packets_out: u64,
    #[serde(default)]
    pub hello_rejected: u64,
    /// Whether the node is wanted (the `icebridge.enabled` setting; on unless chosen off).
    #[serde(default)]
    pub enabled: bool,
    /// Why it does not run, while it does not.
    #[serde(default)]
    pub waiting: Option<Waiting>,
    /// What the person must know about the node, said once.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notice: Option<String>,
}

#[derive(Clone, Default, Serialize, Deserialize, JsonSchema)]
pub struct Discovery {
    pub phase: String,
    pub port: u16,
    pub routing_nodes: Option<usize>,
    pub rounds: u64,
    pub candidates: u64,
    pub last_error: Option<String>,
}

#[derive(Clone, PartialEq, Serialize, Deserialize)]
struct Entry {
    hash: [u8; 20],
    name: String,
    size: i64,
    files: i32,
}

#[derive(Clone, Serialize, Deserialize)]
struct Options {
    #[serde(default)]
    bootstrap: Option<SocketAddr>,
    local: bool,
    port: u16,
    peers: Vec<SocketAddr>,
    entries: Vec<Entry>,
}

/// The most torrents one list holds.
const MAX_ENTRIES: usize = 1024;

struct Index {
    key: [u8; 32],
    /// Shared by hand.
    entries: RwLock<Vec<Entry>>,
    /// Being seeded.
    seeds: RwLock<Vec<Entry>>,
}

fn read(entries: &RwLock<Vec<Entry>>) -> std::sync::RwLockReadGuard<'_, Vec<Entry>> {
    entries
        .read()
        .unwrap_or_else(std::sync::PoisonError::into_inner)
}

impl Index {
    fn seeds(&self) -> Vec<Entry> {
        read(&self.seeds).clone()
    }

    /// Everything it lists, once each.
    fn all(&self) -> Vec<Entry> {
        let mut all = read(&self.entries).clone();
        let by_hand: HashSet<[u8; 20]> = all.iter().map(|e| e.hash).collect();
        let seeds = read(&self.seeds);
        all.extend(seeds.iter().filter(|e| !by_hand.contains(&e.hash)).cloned());
        all
    }

    fn row(&self, item: &Entry) -> LocalTorrent {
        LocalTorrent {
            info_hash: item.hash,
            name: item.name.clone(),
            size_bytes: item.size,
            file_count: item.files,
            publisher: self.key,
            publisher_node_id: None,
            matched_file: None,
        }
    }
}

impl LocalIndex for Index {
    fn search(&self, keywords: &str, limit: usize) -> Vec<LocalTorrent> {
        let query = keywords.to_lowercase();
        if query.trim().is_empty() {
            return vec![];
        }
        self.all()
            .iter()
            .filter(|item| {
                let name = item.name.to_lowercase();
                query.split_whitespace().all(|q| name.contains(q))
            })
            .take(limit)
            .map(|item| self.row(item))
            .collect()
    }
    fn list_all(&self) -> Vec<LocalTorrent> {
        read(&self.seeds).iter().map(|e| self.row(e)).collect()
    }
    // Never transmit raw metainfo, which may include passkeys or private tracker URLs.
    fn torrent_bytes(&self, _: &[u8; 20]) -> Option<Vec<u8>> {
        None
    }
}

/// The home's identity, made on first use.
fn identity(home: &Home) -> Result<IdentityFile> {
    let file = home.identity_file();
    if !file.exists() {
        write_atomic(&crate::icebridge::recorded_file(home), b"", true)?;
        crate::icebridge::create(&file, crate::icebridge::POW_BITS)?;
    }
    let id = IdentityFile::decode(
        &std::fs::read(&file).map_err(|e| FwError::io("reading IceBridge identity", &e))?,
    )
    .ok_or_else(|| FwError::invalid("invalid IceBridge identity"))?;
    if !crate::icebridge::summarize(&id, file).valid {
        return Err(FwError::invalid("IceBridge requires a 20-bit identity"));
    }
    Ok(id)
}

struct Node {
    options: Options,
    handle: Arc<Handle>,
    client: Client<Index>,
    discovery: Option<Arc<Mutex<Discovery>>>,
}
pub(crate) struct Mesh {
    home: Home,
    node: Mutex<Option<Node>>,
    /// Held while the node is started, stopped or replaced, which can take seconds; the value
    /// is when a failed start is tried again.
    lifecycle: Mutex<Option<Instant>>,
    waiting: Mutex<Option<Waiting>>,
    /// What the seeded torrents look like in the index, by id; `None` for those it cannot list.
    seeded: Mutex<HashMap<String, Option<Entry>>>,
}

/// How long after a failed start the node is tried again.
const RETRY: Duration = Duration::from_mins(1);

/// Whether a node was started by hand, which a search then always asks.
pub(crate) fn enabled(home: &Home) -> bool {
    config(home).is_file()
}

fn save(home: &Home, opts: &Options) -> Result<()> {
    write_atomic(&config(home), &serde_json::to_vec(opts)?, true)
}

/// The options of a node nobody asked for: public, unless a private DHT is named for tests.
fn default_options() -> Options {
    let bootstrap = crate::icebridge::test_bootstrap();
    Options {
        bootstrap,
        local: bootstrap.is_some(),
        port: 0,
        peers: vec![],
        entries: vec![],
    }
}

fn saved_options(home: &Home) -> Result<Options> {
    let bytes =
        std::fs::read(config(home)).map_err(|e| FwError::io("reading IceBridge settings", &e))?;
    Ok(serde_json::from_slice(&bytes)?)
}

fn lock_of<T>(m: &Mutex<T>) -> std::sync::MutexGuard<'_, T> {
    m.lock().unwrap_or_else(std::sync::PoisonError::into_inner)
}

fn entry(path: &std::path::Path) -> Result<Entry> {
    let meta = std::fs::metadata(path).map_err(|e| FwError::io("checking torrent", &e))?;
    if !meta.is_file() || meta.len() > 16 * 1024 * 1024 {
        return Err(FwError::invalid("expected a torrent file up to 16 MiB"));
    }
    let data = std::fs::read(path).map_err(|e| FwError::io("reading torrent", &e))?;
    entry_of(&rlibtorrent::TorrentInfo::from_bytes(&data)?)
}

fn entry_of(info: &rlibtorrent::TorrentInfo) -> Result<Entry> {
    if info.is_private() {
        return Err(FwError::invalid(
            "private torrents cannot be shared on IceBridge",
        ));
    }
    let hash = info
        .info_hash()
        .v1()
        .copied()
        .ok_or_else(|| FwError::invalid("IceBridge requires a v1 or hybrid torrent"))?;
    Ok(Entry {
        hash,
        name: info.name(),
        size: info.total_size(),
        files: info.num_files(),
    })
}

impl Mesh {
    /// The engine's side of the node. A node started by hand is back before the first command
    /// is served; the default one starts from [`Mesh::sync`].
    pub(crate) fn new(home: &Home, vpn_blocked: bool) -> Self {
        let mesh = Self {
            home: home.clone(),
            node: Mutex::new(None),
            lifecycle: Mutex::new(None),
            waiting: Mutex::new(None),
            seeded: Mutex::default(),
        };
        if enabled(home) {
            mesh.sync(vpn_blocked);
        }
        mesh
    }

    /// Starts or stops the node to match the settings and VPN-Drop protection.
    pub(crate) fn sync(&self, vpn_blocked: bool) {
        let mut retry = lock_of(&self.lifecycle);
        let Ok(settings) = crate::settings::Settings::load(&self.home) else {
            return;
        };
        let configured = enabled(&self.home);
        let options = if configured {
            saved_options(&self.home)
        } else {
            Ok(default_options())
        };
        let running_local = lock_of(&self.node).as_ref().map(|n| n.options.local);
        let waiting = Situation {
            setting: settings.icebridge.enabled,
            configured,
            may_default: crate::icebridge::may_default(),
            default_network: settings.i2p.default_network,
            told: crate::icebridge::told(&self.home),
            vpn_blocked,
            local: running_local.unwrap_or_else(|| options.as_ref().is_ok_and(|o| o.local)),
        }
        .waiting();
        if let Some(why) = waiting {
            // Dropped outside the lock: stopping waits for the node's threads.
            let node = lock_of(&self.node).take();
            drop(node);
            if why == Waiting::Off {
                if configured && let Err(e) = crate::icebridge::forget(&self.home) {
                    crate::daemon_log!("{}", e.message);
                }
                *retry = None;
            }
            *lock_of(&self.waiting) = Some(why);
            return;
        }
        if running_local.is_some() || retry.is_some_and(|at| Instant::now() < at) {
            return;
        }
        *lock_of(&self.waiting) = Some(Waiting::Starting);
        match options.and_then(|o| Node::start(&self.home, o)) {
            Ok(node) => {
                *lock_of(&self.node) = Some(node);
                *lock_of(&self.waiting) = None;
                *retry = None;
            }
            Err(e) => {
                crate::daemon_log!("IceBridge did not start: {}", e.message);
                *lock_of(&self.waiting) = Some(Waiting::Failed);
                *retry = Some(Instant::now() + RETRY);
            }
        }
    }

    fn report(&self) -> Result<Report> {
        let mut report = lock_of(&self.node)
            .as_ref()
            .map_or_else(Report::default, Node::report);
        report.enabled = crate::settings::Settings::load(&self.home)?
            .icebridge
            .enabled
            != Some(false);
        if !report.running {
            report.waiting = *lock_of(&self.waiting);
        }
        Ok(report)
    }

    /// `fw icebridge start`: the person's choice, which replaces a default node.
    fn start(&self, options: Options, vpn_blocked: bool) -> Result<()> {
        let mut retry = lock_of(&self.lifecycle);
        if enabled(&self.home) && lock_of(&self.node).is_some() {
            return Err(FwError::new(
                ErrorCode::Conflict,
                "IceBridge is already running",
            ));
        }
        if vpn_blocked && !options.local {
            return Err(FwError::vpn_required()
                .with_hint("connect your VPN; IceBridge would show your own address"));
        }
        let default = lock_of(&self.node).take();
        drop(default);
        let node = Node::start(&self.home, options)?;
        save(&self.home, &node.options)?;
        crate::icebridge::choose(&self.home, true)?;
        *lock_of(&self.node) = Some(node);
        *lock_of(&self.waiting) = None;
        *retry = None;
        Ok(())
    }

    fn stop(&self) -> Result<()> {
        let mut retry = lock_of(&self.lifecycle);
        crate::icebridge::turn_off(&self.home)?;
        let node = lock_of(&self.node).take();
        drop(node);
        *lock_of(&self.waiting) = Some(Waiting::Off);
        *retry = None;
        Ok(())
    }

    fn not_running(&self) -> FwError {
        let why = lock_of(&self.waiting).map_or("turned off", Waiting::label);
        FwError::new(
            ErrorCode::Conflict,
            format!("IceBridge is not running: {why}"),
        )
        .with_hint("run fw icebridge start first")
    }

    pub(crate) fn request(&self, action: Action, vpn_blocked: bool) -> Result<serde_json::Value> {
        match action {
            Action::Start {
                local,
                port,
                peers,
                bootstrap,
            } => self.start(
                Options {
                    bootstrap,
                    local,
                    port,
                    peers,
                    entries: vec![],
                },
                vpn_blocked,
            )?,
            Action::Status => {}
            Action::Stop => self.stop()?,
            Action::Search {
                query,
                limit,
                seconds,
            } => {
                let mut slot = lock_of(&self.node);
                let Some(node) = slot.as_mut() else {
                    drop(slot);
                    return Err(self.not_running());
                };
                return Ok(serde_json::to_value(node.search(&query, limit, seconds)?)?);
            }
            Action::Share(path) => self.share(&path)?,
            Action::Unshare(hash) => self.unshare(&hash)?,
        }
        Ok(serde_json::to_value(self.report()?)?)
    }

    fn share(&self, path: &std::path::Path) -> Result<()> {
        let item = entry(path)?;
        self.publish(|entries| {
            entries.retain(|i| i.hash != item.hash);
            if entries.len() >= MAX_ENTRIES {
                return Err(FwError::invalid("IceBridge index is full"));
            }
            entries.push(item);
            Ok(())
        })
    }

    fn unshare(&self, hash: &str) -> Result<()> {
        let is_seed = lock_of(&self.node).as_ref().is_some_and(|n| {
            n.listed(Index::seeds)
                .iter()
                .any(|h| h.eq_ignore_ascii_case(hash))
        });
        self.publish(|entries| {
            let before = entries.len();
            entries.retain(|i| !hex(&i.hash).eq_ignore_ascii_case(hash));
            if entries.len() == before {
                if is_seed {
                    return Err(FwError::invalid("it is listed because you seed it").with_hint(
                        "pause it, or list no seeds: fw settings set icebridge.share_seeding off",
                    ));
                }
                return Err(FwError::invalid("expected the full shared info hash"));
            }
            Ok(())
        })
    }

    /// Makes the running node list the public torrents among `seeding`, or none when the person
    /// does not share what they seed.
    pub(crate) fn list_seeds(
        &self,
        seeding: impl FnOnce(bool) -> Vec<(String, rlibtorrent::TorrentHandle)>,
    ) {
        if lock_of(&self.node).is_none() {
            return;
        }
        let seeds = self.entries_of(&seeding(crate::icebridge::shares_seeding(&self.home)));
        if let Some(node) = lock_of(&self.node).as_ref() {
            node.set_seeds(seeds);
        }
    }

    fn entries_of(&self, seeding: &[(String, rlibtorrent::TorrentHandle)]) -> Vec<Entry> {
        let mut seeded = lock_of(&self.seeded);
        seeded.retain(|id, _| seeding.iter().any(|(s, _)| s == id));
        for (id, handle) in seeding {
            if !seeded.contains_key(id)
                && let Ok(Some(info)) = handle.torrent_info()
            {
                seeded.insert(id.clone(), entry_of(&info).ok());
            }
        }
        let mut entries: Vec<Entry> = seeded.values().flatten().cloned().collect();
        entries.sort_unstable_by_key(|e| e.hash);
        entries.truncate(MAX_ENTRIES);
        entries
    }

    /// Changes what the running node shares, and keeps it. Sharing from the default node
    /// makes it the person's own.
    fn publish(&self, change: impl FnOnce(&mut Vec<Entry>) -> Result<()>) -> Result<()> {
        let _lifecycle = lock_of(&self.lifecycle);
        let mut slot = lock_of(&self.node);
        let Some(node) = slot.as_mut() else {
            drop(slot);
            return Err(self.not_running());
        };
        let mut opts = node.options.clone();
        change(&mut opts.entries)?;
        save(&self.home, &opts)?;
        lock(node.client.shared())
            .index()
            .entries
            .write()
            .map_err(|_| FwError::internal("index lock"))?
            .clone_from(&opts.entries);
        node.options = opts;
        announce(&node.handle, &node.client, &mut HashSet::new());
        Ok(())
    }
}

fn announce(handle: &Handle, client: &Client<Index>, known: &mut HashSet<[u8; 32]>) {
    let peers = handle.peers(64, false);
    for mut peer in peers {
        let key = peer.public;
        let relay = lock(client.shared())
            .directory()
            .get(&key)
            .is_some_and(|p| caps::has(p.capabilities, caps::RELAY));
        if relay && !peer.can_forward() {
            peer.role = Role::Both;
            let _ = handle.register(peer);
        }
        if known.insert(key) {
            let mut service = lock(client.shared());
            let names = service
                .index()
                .all()
                .into_iter()
                .map(|e| e.name)
                .collect::<Vec<_>>();
            service.announce(
                &key,
                caps::RELAY | caps::SEARCH | caps::INDEX,
                &names.iter().map(String::as_str).collect::<Vec<_>>(),
            );
            drop(service);
            handle.poll();
        }
    }
}

// Keep a bounded set of distinct, usable candidates per discovery pass.
// The runtime still has to authenticate each endpoint before it becomes a peer.
fn queue_candidates(
    peers: Vec<SocketAddr>,
    local: bool,
    seen: &mut HashSet<SocketAddr>,
    tx: &std::sync::mpsc::SyncSender<SocketAddr>,
) -> u64 {
    let mut queued = 0;
    for peer in peers {
        if queued >= 24 || seen.len() >= 64 {
            break;
        }
        if let std::net::IpAddr::V4(ip) = peer.ip()
            && local == ip.is_loopback()
            && peer.port() != 0
            && !ip.is_private()
            && !ip.is_link_local()
            && !ip.is_multicast()
            && !ip.is_unspecified()
            && !ip.is_broadcast()
            && !seen.contains(&peer)
            && tx.try_send(peer).is_ok()
        {
            seen.insert(peer);
            queued += 1;
        }
    }
    queued
}

// Resolve once, as Rendezvous::bootstrap does, but retain the names for diagnostics.
// A failed lookup must not prevent trying the other router.
fn public_bootstrap(
    dht: &icebridge::dht::Rendezvous,
    answers: &mut Vec<(&'static str, SocketAddr)>,
) -> std::io::Result<()> {
    let mut error = std::io::ErrorKind::InvalidInput;
    for router in [
        ("router.bittorrent.com", 6881),
        ("dht.libtorrent.org", 25401),
    ] {
        match router.to_socket_addrs() {
            Ok(addrs) => answers.extend(addrs.map(|addr| (router.0, addr))),
            Err(e) => error = e.kind(),
        }
    }
    if answers.is_empty() {
        return Err(error.into());
    }
    dht.bootstrap_endpoints(answers.iter().map(|&(_, addr)| addr).collect())
        .map_err(std::io::Error::other)
}

fn discover(
    weak: &Weak<Handle>,
    port: u16,
    bootstrap: Option<SocketAddr>,
    tx: &std::sync::mpsc::SyncSender<SocketAddr>,
    discovery: &Mutex<Discovery>,
) {
    use icebridge::dht::Rendezvous;
    use icebridge::rendezvous::{TOPIC_BOOTSTRAP, TOPIC_PEERS, TOPIC_RELAYS};
    let status = || {
        discovery
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
    };
    let local = bootstrap.is_some();
    let bind = if local {
        let settings = icebridge::dht::DhtSettings {
            restrict_routing_ips: false,
            restrict_search_ips: false,
            ignore_dark_internet: false,
            ..Default::default()
        };
        Rendezvous::bind_with((Ipv4Addr::LOCALHOST, 0).into(), settings)
    } else {
        Rendezvous::bind((Ipv4Addr::UNSPECIFIED, 0).into())
    };
    let dht = match bind {
        Ok(dht) => dht,
        Err(e) => {
            let mut state = status();
            state.phase = "failed".into();
            state.last_error = Some(format!("bind: {}", e.kind()));
            return;
        }
    };
    status().port = dht.local_addr().port();
    while weak.strong_count() > 0 {
        status().last_error = None;
        if dht.routing_nodes().unwrap_or_default() == 0 {
            status().phase = "bootstrapping".into();
            let mut answers = Vec::new();
            let error = if let Some(router) = bootstrap {
                dht.bootstrap_endpoints(vec![router])
                    .err()
                    .map(|e| e.to_string())
            } else {
                public_bootstrap(&dht, &mut answers)
                    .err()
                    .map(|e| e.kind().to_string())
            };
            let nodes = dht.routing_nodes();
            let mut state = status();
            state.routing_nodes = nodes;
            state.last_error = crate::icebridge::bootstrap_hint(nodes, &answers)
                .or_else(|| error.map(|e| format!("bootstrap: {e}")));
            if nodes == Some(0) && state.last_error.is_none() {
                state.last_error = Some("bootstrap returned no routing nodes".into());
            }
        }
        let mut seen = HashSet::new();
        // Crowded topics can take minutes to finish announcing. Try the small
        // bootstrap topic first, then use early results from the public topics.
        for (topic, announce) in [
            (TOPIC_BOOTSTRAP, false),
            (TOPIC_RELAYS, false),
            (TOPIC_PEERS, false),
            (TOPIC_PEERS, true),
            (TOPIC_RELAYS, true),
        ] {
            if weak.strong_count() == 0 {
                return;
            }
            status().phase = format!("{} {topic}", if announce { "announce" } else { "find" });
            let peers = if announce {
                match dht.announce(topic, port) {
                    Ok(peers) => peers,
                    Err(e) => {
                        status().last_error = Some(format!("announce {topic}: {e}"));
                        continue;
                    }
                }
            } else {
                dht.find(topic, Duration::from_secs(3))
            };
            let count = queue_candidates(peers, local, &mut seen, tx);
            let nodes = dht.routing_nodes();
            let mut state = status();
            state.candidates += count;
            state.routing_nodes = nodes;
        }
        status().rounds += 1;
        status().phase = "waiting".into();
        for _ in 0..if local { 2 } else { 120 } {
            if weak.strong_count() == 0 {
                return;
            }
            std::thread::sleep(Duration::from_secs(1));
        }
    }
}

impl Node {
    fn start(home: &Home, options: Options) -> Result<Self> {
        if options.bootstrap.is_some_and(|b| {
            !options.local || !b.is_ipv4() || !b.ip().is_loopback() || b.port() == 0
        }) || options.peers.len() > 64
            || options
                .peers
                .iter()
                .any(|a| !a.is_ipv4() || a.port() == 0 || (options.local && !a.ip().is_loopback()))
        {
            return Err(FwError::invalid("invalid IceBridge peer for this network"));
        }
        let id = identity(home)?;
        let index = Index {
            key: *id.identity().public(),
            entries: RwLock::new(options.entries.clone()),
            seeds: RwLock::default(),
        };
        let seed = getrandom::u64().map_err(|_| FwError::internal("no randomness"))?;
        let (app, client) = ServiceApp::new(Service::new(
            id.identity(),
            index,
            ServiceConfig {
                // The index decides what may be browsed.
                public_catalog: true,
                ..ServiceConfig::default()
            },
            seed,
        ));
        let bind = if options.local {
            Ipv4Addr::LOCALHOST
        } else {
            Ipv4Addr::UNSPECIFIED
        };
        let handle = Arc::new(
            icebridge::runtime::spawn(
                id.identity(),
                icebridge::node::Config::default(),
                (bind, options.port).into(),
                app,
            )
            .map_err(|e| FwError::io("starting IceBridge", &e))?,
        );
        let weak = Arc::downgrade(&handle);
        let (tx, rx) = std::sync::mpsc::sync_channel(64);
        let discovery = if !options.local || options.bootstrap.is_some() {
            let w = weak.clone();
            let port = handle.local_addr().port();
            let bootstrap = options.bootstrap;
            let state = Arc::new(Mutex::new(Discovery {
                phase: "binding".into(),
                ..Discovery::default()
            }));
            let worker = Arc::clone(&state);
            std::thread::spawn(move || discover(&w, port, bootstrap, &tx, &worker));
            Some(state)
        } else {
            None
        };
        let peers = options.peers.clone();
        let sender = client.clone();
        std::thread::spawn(move || {
            let mut known = HashSet::new();
            let mut candidates = HashSet::new();
            for tick in 0u64.. {
                let Some(h) = weak.upgrade() else { break };
                if tick % 120 == 0 {
                    known.clear();
                    candidates.clear();
                }
                // The runtime deliberately never adds loopback endpoints to its registry.
                // Record local endpoints only after a signed handshake.
                candidates.extend(rx.try_iter().take(64usize.saturating_sub(candidates.len())));
                for &addr in peers.iter().chain(&candidates) {
                    if let icebridge::node::ProbeState::Established(key) = h.probe(addr, false)
                        && addr.ip().is_loopback()
                        && h.lookup(key).is_none()
                    {
                        let _ = h.register(icebridge::registry::PeerRecord::new(
                            key,
                            addr.ip().to_string(),
                            addr.port(),
                            Role::Client,
                            0,
                            None,
                        ));
                    }
                }
                announce(&h, &sender, &mut known);
                drop(h);
                std::thread::sleep(Duration::from_millis(500));
            }
        });
        Ok(Self {
            options,
            handle,
            client,
            discovery,
        })
    }
    fn report(&self) -> Report {
        let status = self.handle.status();
        Report {
            dht: self.discovery.as_ref().map(|d| {
                d.lock()
                    .unwrap_or_else(std::sync::PoisonError::into_inner)
                    .clone()
            }),
            packets_in: status.metrics.packets_in,
            packets_out: status.metrics.packets_out,
            hello_rejected: status.metrics.hello_rejected,
            running: true,
            enabled: true,
            waiting: None,
            notice: None,
            local: self.options.local,
            port: self.handle.local_addr().port(),
            peers: status.registry_size,
            shared: self.listed(Index::all),
            seeding: self.listed(Index::seeds),
        }
    }

    /// The info hashes of a list of the index.
    fn listed(&self, list: impl Fn(&Index) -> Vec<Entry>) -> Vec<String> {
        let entries = list(lock(self.client.shared()).index());
        entries.iter().map(|e| hex(&e.hash)).collect()
    }

    /// Lists `seeds` as being seeded, and tells the peers when that is a change.
    fn set_seeds(&self, seeds: Vec<Entry>) {
        {
            let service = lock(self.client.shared());
            let mut listed = service
                .index()
                .seeds
                .write()
                .unwrap_or_else(std::sync::PoisonError::into_inner);
            if *listed == seeds {
                return;
            }
            *listed = seeds;
        }
        announce(&self.handle, &self.client, &mut HashSet::new());
    }
    fn search(&self, query: &str, limit: usize, seconds: u64) -> Result<Vec<SearchResult>> {
        let targets = self
            .handle
            .peers(8, false)
            .into_iter()
            .map(|p| p.public)
            .collect::<Vec<_>>();
        if targets.is_empty() {
            return Err(
                FwError::new(ErrorCode::Network, "IceBridge has no peers yet")
                    .with_hint("Run `fw icebridge status` to check DHT discovery and UDP traffic."),
            );
        }
        let timeout = Duration::from_secs(seconds.clamp(1, 10));
        let nonce = self
            .client
            .search(
                query,
                i32::try_from(limit.clamp(1, 100)).unwrap_or(100),
                4,
                &targets,
                timeout.as_secs() * 1000,
            )
            .ok_or_else(|| FwError::invalid("invalid IceBridge query"))?;
        self.handle.poll();
        let end = Instant::now() + timeout;
        let mut results = Vec::new();
        while let Some(left) = end.checked_duration_since(Instant::now()) {
            for event in self.client.wait_events(left) {
                if let Event::SearchResults { nonce: n, rows, .. } = event
                    && n == nonce
                {
                    for row in rows {
                        let hash = hex(&row.info_hash);
                        results.push(SearchResult {
                            engine: "icebridge".into(),
                            kind: ResultKind::Torrent,
                            name: row.name.chars().filter(|c| !c.is_control()).collect(),
                            size_bytes: u64::try_from(row.size_bytes).unwrap_or(0),
                            seeds: 0,
                            magnet: format!("magnet:?xt=urn:btih:{hash}"),
                            info_hash: hash,
                            url: None,
                            views: None,
                            duration_seconds: None,
                            details_url: None,
                            created_at: None,
                        });
                    }
                }
            }
        }
        Ok(crate::search::rank(query, results, limit))
    }
}
