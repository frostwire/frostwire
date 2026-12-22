// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Opt-in, daemon-owned IceBridge node. Only explicit public entries are indexed.
use crate::{
    error::{ErrorCode, FwError, Result},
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
    collections::HashSet,
    net::{Ipv4Addr, SocketAddr},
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
    pub shared: Vec<String>,
    #[serde(default)]
    pub dht: Option<Discovery>,
    #[serde(default)]
    pub packets_in: u64,
    #[serde(default)]
    pub packets_out: u64,
    #[serde(default)]
    pub hello_rejected: u64,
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

#[derive(Clone, Serialize, Deserialize)]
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

struct Index {
    key: [u8; 32],
    entries: RwLock<Vec<Entry>>,
}
impl LocalIndex for Index {
    fn search(&self, keywords: &str, limit: usize) -> Vec<LocalTorrent> {
        let query = keywords.to_lowercase();
        if query.trim().is_empty() {
            return vec![];
        }
        self.entries
            .read()
            .unwrap_or_else(std::sync::PoisonError::into_inner)
            .iter()
            .filter(|item| {
                let name = item.name.to_lowercase();
                query.split_whitespace().all(|q| name.contains(q))
            })
            .take(limit)
            .map(|item| LocalTorrent {
                info_hash: item.hash,
                name: item.name.clone(),
                size_bytes: item.size,
                file_count: item.files,
                publisher: self.key,
                publisher_node_id: None,
                matched_file: None,
            })
            .collect()
    }
    fn list_all(&self) -> Vec<LocalTorrent> {
        Vec::new()
    }
    // Never transmit raw metainfo, which may include passkeys or private tracker URLs.
    fn torrent_bytes(&self, _: &[u8; 20]) -> Option<Vec<u8>> {
        None
    }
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
}

fn config(home: &Home) -> PathBuf {
    home.root().join("icebridge.json")
}
pub(crate) fn enabled(home: &Home) -> bool {
    config(home).is_file()
}

fn save(home: &Home, opts: &Options) -> Result<()> {
    write_atomic(&config(home), &serde_json::to_vec(opts)?, true)
}

fn entry(path: &std::path::Path) -> Result<Entry> {
    let meta = std::fs::metadata(path).map_err(|e| FwError::io("checking torrent", &e))?;
    if !meta.is_file() || meta.len() > 16 * 1024 * 1024 {
        return Err(FwError::invalid("expected a torrent file up to 16 MiB"));
    }
    let data = std::fs::read(path).map_err(|e| FwError::io("reading torrent", &e))?;
    let info = rlibtorrent::TorrentInfo::from_bytes(&data)?;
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
    pub(crate) fn new(home: &Home) -> Self {
        let node = if enabled(home) {
            let restored = std::fs::read(config(home))
                .map_err(|e| FwError::io("reading IceBridge settings", &e))
                .and_then(|b| Ok(serde_json::from_slice(&b)?))
                .and_then(|o| Node::start(home, o));
            match restored {
                Ok(n) => Some(n),
                Err(e) => {
                    crate::daemon_log!("IceBridge restore failed: {}", e.message);
                    None
                }
            }
        } else {
            None
        };
        Self {
            home: home.clone(),
            node: Mutex::new(node),
        }
    }
    pub(crate) fn request(&self, action: Action) -> Result<serde_json::Value> {
        let mut slot = self
            .node
            .lock()
            .unwrap_or_else(std::sync::PoisonError::into_inner);
        match action {
            Action::Start {
                local,
                port,
                peers,
                bootstrap,
            } => {
                if slot.is_some() {
                    return Err(FwError::new(
                        ErrorCode::Conflict,
                        "IceBridge is already running",
                    ));
                }
                let n = Node::start(
                    &self.home,
                    Options {
                        bootstrap,
                        local,
                        port,
                        peers,
                        entries: vec![],
                    },
                )?;
                save(&self.home, &n.options)?;
                *slot = Some(n);
            }
            Action::Status => {}
            Action::Stop => {
                if enabled(&self.home) {
                    std::fs::remove_file(config(&self.home))
                        .map_err(|e| FwError::io("disabling IceBridge", &e))?;
                }
                *slot = None;
            }
            other => {
                let node = slot.as_mut().ok_or_else(|| {
                    FwError::new(ErrorCode::Conflict, "run fw icebridge start first")
                })?;
                if let Action::Search {
                    query,
                    limit,
                    seconds,
                } = other
                {
                    return Ok(serde_json::to_value(node.search(&query, limit, seconds)?)?);
                }
                let mut opts = node.options.clone();
                if let Action::Share(path) = other {
                    let item = entry(&path)?;
                    opts.entries.retain(|i| i.hash != item.hash);
                    if opts.entries.len() >= 1024 {
                        return Err(FwError::invalid("IceBridge index is full"));
                    }
                    opts.entries.push(item);
                } else if let Action::Unshare(hash) = other {
                    opts.entries
                        .retain(|i| !hex(&i.hash).eq_ignore_ascii_case(&hash));
                    if opts.entries.len() == node.options.entries.len() {
                        return Err(FwError::invalid("expected the full shared info hash"));
                    }
                }
                save(&self.home, &opts)?;
                lock(node.client.shared())
                    .index()
                    .entries
                    .write()
                    .map_err(|_| FwError::internal("index lock"))?
                    .clone_from(&opts.entries);
                node.options = opts;
                announce(&node.handle, &node.client, &mut HashSet::new());
            }
        }
        Ok(serde_json::to_value(
            slot.as_ref().map_or_else(Report::default, Node::report),
        )?)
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
                .entries
                .read()
                .unwrap_or_else(std::sync::PoisonError::into_inner)
                .iter()
                .map(|e| e.name.clone())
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
            let error = if let Some(router) = bootstrap {
                dht.bootstrap_endpoints(vec![router])
                    .err()
                    .map(|e| e.to_string())
            } else {
                dht.bootstrap(&["router.bittorrent.com:6881", "dht.libtorrent.org:25401"])
                    .err()
                    .map(|e| e.kind().to_string())
            };
            let nodes = dht.routing_nodes();
            let mut state = status();
            state.routing_nodes = nodes;
            state.last_error = error.map(|e| format!("bootstrap: {e}"));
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
        let file = home.identity_file();
        if !file.exists() {
            crate::icebridge::create(&file, crate::icebridge::POW_BITS)?;
        }
        let id = IdentityFile::decode(
            &std::fs::read(&file).map_err(|e| FwError::io("reading IceBridge identity", &e))?,
        )
        .ok_or_else(|| FwError::invalid("invalid IceBridge identity"))?;
        if !crate::icebridge::summarize(&id, file).valid {
            return Err(FwError::invalid("IceBridge requires a 20-bit identity"));
        }
        let index = Index {
            key: *id.identity().public(),
            entries: RwLock::new(options.entries.clone()),
        };
        let seed = getrandom::u64().map_err(|_| FwError::internal("no randomness"))?;
        let (app, client) = ServiceApp::new(Service::new(
            id.identity(),
            index,
            ServiceConfig::default(),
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
            local: self.options.local,
            port: self.handle.local_addr().port(),
            peers: status.registry_size,
            shared: self.options.entries.iter().map(|e| hex(&e.hash)).collect(),
        }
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
        Ok(crate::search::merge(results, limit))
    }
}
