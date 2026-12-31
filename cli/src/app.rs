// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Runs a parsed command: the work, the JSON data and the text people read.
//!
//! [`run`] is the whole program after argument parsing; `main` only parses and prints. Every
//! command returns a [`Done`]: its envelope name (`settings.get`), its JSON data and its human
//! text. The report types here are the `data` of the JSON envelopes (`fw schema` prints them).
//!
//! ```
//! use clap::Parser;
//! let cli = frostwire::cli::Cli::try_parse_from(["fw", "magnet", "make", "c12fe1c06bba254a9dc9f519b335aa7c1367a88a"]).unwrap();
//! let done = frostwire::app::run(&cli).unwrap();
//! assert_eq!(done.command, "magnet.make");
//! assert!(done.data["magnet"].as_str().unwrap().starts_with("magnet:?xt=urn:btih:c12f"));
//! ```

/// Preservation command and publisher verification.
pub mod preserve;
use crate::cli::{
    Cli, Command, CreateArgs, DownloadArgs, I2pCommand, IcebridgeCommand, IpFilterCommand,
    LibraryCommand, LibraryListArgs, MagnetCommand, SearchArgs, SettingsCommand, VideoArgs,
    WatchArgs,
};
use crate::client;
use crate::create::{CreateOptions, Created, Format, TorrentSummary};
use crate::engine::{AddResult, EngineStatus, RemoveResult};
use crate::error::{ErrorCode, FwError, Result};
use crate::files::FilesReport;
use crate::i2p::ProbeResult;
use crate::input::{DownloadSource, classify};
use crate::magnet::{Magnet, parse_info_hash};
use crate::output::{CLEAR_LINE, Style, Terminal, fit, single_line};
use crate::paths::Home;
use crate::protocol::{AddSource, Request};
use crate::router::{Phase, RouterKind, RouterStatus};
use crate::seeding::SeedOptions;
use crate::settings::{KEYS, Settings};
use crate::transfer::{Transfer, TransferState};
use crate::units::{format_bytes, format_duration, format_rate};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::fmt::Write as _;
use std::io::{IsTerminal, Write};
use std::time::{Duration, Instant};

/// The largest `.torrent` fetched from a URL, in bytes.
pub const MAX_TORRENT_DOWNLOAD: u64 = 16 * 1024 * 1024;

/// A finished command.
#[derive(Debug, Clone, PartialEq)]
pub struct Done {
    /// The envelope's `command` (`transfers`, `settings.get`).
    pub command: &'static str,
    /// The envelope's `data`.
    pub data: serde_json::Value,
    /// What people read (without a trailing newline; empty prints nothing).
    pub human: String,
}

/// `fw start`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct StartReport {
    /// Whether an engine was already running (nothing was started).
    pub already_running: bool,
    /// Whether it ran in the foreground (and has stopped now).
    pub foreground: bool,
    /// The engine's process id.
    pub pid: u32,
    /// The engine's loopback command port.
    pub port: u16,
    /// The engine's version.
    pub version: String,
    /// The home directory.
    pub home: String,
    /// The engine's log file.
    pub log_file: String,
    /// Said once, the first time the engine starts: what fw reports and how to turn it off.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub notice: Option<String>,
}

/// `fw stop`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct StopReport {
    /// Whether an engine was running.
    pub was_running: bool,
    /// Its process id, when it was running.
    pub pid: Option<u32>,
}

/// `fw status`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct StatusReport {
    /// Whether the engine runs.
    pub running: bool,
    /// The home directory.
    pub home: String,
    /// The engine's status, when it runs.
    pub engine: Option<EngineStatus>,
    /// A newer version of fw, when the daily check found one.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub update: Option<crate::update::UpdateNotice>,
}

/// `fw download`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct DownloadReport {
    /// `false` when the transfer already existed.
    pub added: bool,
    /// Whether the command waited for the end (`--wait`).
    pub waited: bool,
    /// The transfer (its final state with `--wait`).
    pub transfer: Transfer,
}

/// `fw transfers`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct TransfersReport {
    /// The transfers.
    pub transfers: Vec<Transfer>,
}

/// One setting in `fw settings list`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct SettingEntry {
    /// The key.
    pub key: String,
    /// The value.
    pub value: serde_json::Value,
    /// The kind of value.
    pub kind: String,
    /// What it does.
    pub description: String,
}

/// `fw settings list`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct SettingsList {
    /// The settings file.
    pub file: String,
    /// Every setting.
    pub settings: Vec<SettingEntry>,
}

/// `fw settings get`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct SettingValue {
    /// The key.
    pub key: String,
    /// The value.
    pub value: serde_json::Value,
}

/// `fw settings set` and `fw settings reset`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct SettingsChange {
    /// The changed keys and their new values.
    pub changed: Vec<SettingValue>,
    /// Whether the running engine applied them.
    pub applied_to_engine: bool,
}

/// `fw settings path`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct PathReport {
    /// The path.
    pub path: String,
}

/// `fw i2p status|start|stop`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct I2pReport {
    /// Whether BitTorrent uses I2P.
    pub enabled: bool,
    /// Which router is used.
    pub router: RouterKind,
    /// The built-in router's status (absent with an external router).
    pub builtin: Option<RouterStatus>,
    /// The SAM bridge host.
    pub host: String,
    /// The SAM bridge port (0 while the built-in router does not run).
    pub port: u16,
    /// What the router probe found.
    pub probe: ProbeResult,
    /// What to do about it.
    pub advice: String,
    /// Whether the engine runs (and applied the change).
    pub engine_running: bool,
}

/// `fw magnet parse|make|of`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct MagnetReport {
    /// The magnet link.
    pub magnet: String,
    /// What it holds.
    pub parsed: Magnet,
}

/// `fw create-torrent`.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct CreateReport {
    /// The `.torrent` written and what it holds.
    pub created: Created,
    /// The seeding transfer, with `--seed`.
    pub seeding: Option<Transfer>,
}

/// `fw version`.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct VersionReport {
    /// `fw`'s version.
    pub fw: String,
    /// The version as one growing number, as its crash reports carry it.
    pub build: u64,
    /// Whether this is a published build; only those report crashes.
    pub release_build: bool,
    /// The linked native libtorrent engine.
    pub libtorrent: String,
    /// FrostWire's Rust wrapper for libtorrent.
    pub frostwire_rlibtorrent: String,
    /// The Mainline DHT driver used by IceBridge.
    pub frostwire_dht: String,
    /// The FrostWire IceBridge mesh and search library.
    pub icebridge_rs: String,
    /// The built-in I2P router.
    pub frostwire_i2p: String,
    /// The operating system.
    pub os: String,
    /// The CPU architecture.
    pub arch: String,
}

fn done<T: Serialize>(command: &'static str, data: &T, human: String) -> Result<Done> {
    Ok(Done {
        command,
        data: serde_json::to_value(data)
            .map_err(|e| FwError::internal(format!("encoding the result: {e}")))?,
        human,
    })
}

/// The envelope name of a command (also used for parse failures).
#[must_use]
pub fn command_name(cmd: &Command) -> &'static str {
    match cmd {
        Command::Start { .. } => "start",
        Command::Stop => "stop",
        Command::Status => "status",
        Command::Download(_) => "download",
        Command::Preserve(_) => "preserve",
        Command::Seeds { .. } => "seeds",
        Command::Stats => "stats",
        Command::Budget => "budget",
        Command::Transfers => "transfers",
        Command::Show { .. } => "show",
        Command::Pause { .. } => "pause",
        Command::Resume { .. } => "resume",
        Command::Remove { .. } => "rmtransfer",
        Command::Move { .. } => "move",
        Command::Network { .. } => "network",
        Command::PauseAll => "pause-all",
        Command::ResumeAll => "resume-all",
        Command::Recheck { .. } => "recheck",
        Command::Announce { .. } => "announce",
        Command::Peers { .. } => "peers",
        Command::Get { .. } => "get",
        Command::Trackers { .. } => "trackers",
        Command::Limit { .. } => "limit",
        Command::Files { .. } => "files",
        Command::Priority { .. } => "priority",
        Command::Sequential { .. } => "sequential",
        Command::Watch(_) => "watch",
        Command::Search(_) => "search",
        Command::Video(v) if v.info => "video.info",
        Command::Video(_) => "video",
        Command::CreateTorrent(_) => "create-torrent",
        Command::TorrentInfo { .. } => "torrent-info",
        Command::Magnet(MagnetCommand::Parse { .. }) => "magnet.parse",
        Command::Magnet(MagnetCommand::Make { .. }) => "magnet.make",
        Command::Magnet(MagnetCommand::Of { .. }) => "magnet.of",
        Command::Settings(SettingsCommand::List) => "settings.list",
        Command::Settings(SettingsCommand::Get { .. }) => "settings.get",
        Command::Settings(SettingsCommand::Set { .. }) => "settings.set",
        Command::Settings(SettingsCommand::Reset { .. }) => "settings.reset",
        Command::Settings(SettingsCommand::Path) => "settings.path",
        Command::Vpn => "vpn",
        Command::I2p(I2pCommand::Status) => "i2p.status",
        Command::I2p(I2pCommand::Start { .. }) => "i2p.start",
        Command::I2p(I2pCommand::Stop) => "i2p.stop",
        Command::Logs { .. } => "logs",
        Command::Library(LibraryCommand::List(_)) => "library.list",
        Command::Library(LibraryCommand::Search { .. }) => "library.search",
        Command::Library(LibraryCommand::Open { .. }) => "library.open",
        Command::Library(LibraryCommand::Delete { .. }) => "library.delete",
        Command::IpFilter(IpFilterCommand::List { .. }) => "ipfilter.list",
        Command::IpFilter(IpFilterCommand::Add { .. }) => "ipfilter.add",
        Command::IpFilter(IpFilterCommand::Import { .. }) => "ipfilter.import",
        Command::IpFilter(IpFilterCommand::Clear) => "ipfilter.clear",
        Command::IpFilter(IpFilterCommand::Check { .. }) => "ipfilter.check",
        Command::Icebridge(IcebridgeCommand::Identity { .. }) => "icebridge.identity",
        Command::Icebridge(IcebridgeCommand::Start { .. }) => "icebridge.start",
        Command::Icebridge(IcebridgeCommand::Status) => "icebridge.status",
        Command::Icebridge(IcebridgeCommand::Stop) => "icebridge.stop",
        Command::Icebridge(IcebridgeCommand::Share { .. }) => "icebridge.share",
        Command::Icebridge(IcebridgeCommand::Unshare { .. }) => "icebridge.unshare",
        Command::Update { .. } => "update",
        Command::Licenses => "licenses",
        Command::Skill => "skill",
        Command::Schema { .. } => "schema",
        Command::Version => "version",
        Command::Daemon => "daemon",
    }
}

/// Runs a command.
///
/// # Errors
/// The command's [`FwError`].
pub fn run(cli: &Cli) -> Result<Done> {
    let home = Home::resolve(cli.home.as_deref())?;
    if matches!(cli.command, Command::Start { .. })
        && crate::setup::fresh(&home)
        && (cli.json || !crate::setup::interactive(&home, Style::for_stream(cli.color, true))?)
    {
        crate::setup::save_new(&home, &crate::setup::unattended())?;
    }
    crate::reports::begin(
        &home,
        match cli.command {
            Command::Daemon | Command::Start { foreground: true } => "engine",
            _ => "command",
        },
    );
    // Commands may wait as long as the person lets them: named for reports, never a stall.
    let _busy = crate::reports::busy(
        format!("command.{}", command_name(&cli.command)),
        Duration::MAX,
    );
    if matches!(
        cli.command,
        Command::Search(_) | Command::Download(_) | Command::Video(_) | Command::Get { .. }
    ) {
        crate::update::check_in_background(&home, false);
    }
    if needs_policy_engine(&cli.command) {
        let _: crate::engine::accounting::Report = client::request_as(&home, &Request::Accounting)
            .map_err(|e| {
                e.with_hint(
                    "use fw stop and fw start to run the updated engine before changing sharing",
                )
            })?;
    }
    dispatch(&home, cli)
}

/// What to tell a person after a command, once a day: that a newer fw exists. Nothing in
/// `--json` mode, off a terminal, and for commands that say it themselves.
#[must_use]
pub fn update_reminder(cli: &Cli) -> Option<String> {
    if cli.json
        || !std::io::stderr().is_terminal()
        || matches!(
            cli.command,
            Command::Status | Command::Update { .. } | Command::Daemon
        )
    {
        return None;
    }
    let home = Home::resolve(cli.home.as_deref()).ok()?;
    crate::update::remind(&home, crate::logs::now_secs()).map(|n| n.to_string())
}

fn needs_policy_engine(c: &Command) -> bool {
    match c {
        Command::Download(a) => {
            a.publish || a.no_publish || a.seed_bytes.is_some() || a.keep_if_seeds_below.is_some()
        }
        Command::Limit {
            publish,
            no_publish,
            seed_bytes,
            keep_if_seeds_below,
            ..
        } => *publish || *no_publish || seed_bytes.is_some() || keep_if_seeds_below.is_some(),
        Command::Preserve(_) | Command::Resume { .. } | Command::Seeds { .. } => true,
        _ => false,
    }
}

fn dispatch(home: &Home, cli: &Cli) -> Result<Done> {
    let style = Style::for_stream(cli.color, false);
    let progress = !cli.json;
    match &cli.command {
        Command::Start { foreground } => start(home, *foreground),
        Command::Stop => stop(home),
        Command::Status => status(home, style),
        Command::Download(a) => download(home, a, style, progress),
        Command::Preserve(_) | Command::Seeds { .. } | Command::Stats | Command::Budget => {
            contribution(home, cli, style)
        }
        Command::Transfers => {
            let transfers: Vec<Transfer> = client::request_as(home, &Request::List)?;
            let human = render_transfers(&transfers, style);
            done("transfers", &TransfersReport { transfers }, human)
        }
        Command::Show { id } => {
            let t: Transfer = client::request_as(home, &Request::Get { id: id.clone() })?;
            let human = render_transfer_detail(&t, style);
            done("show", &t, human)
        }
        Command::Remove {
            id,
            delete_files,
            delete_torrent,
        } => remove(home, id, *delete_files, *delete_torrent, style),
        Command::Watch(a) => watch(home, a, cli.json, style),
        Command::Files { .. } | Command::Priority { .. } | Command::Sequential { .. } => {
            file_action(home, &cli.command, style)
        }
        Command::Move { id, dir, timeout } => move_transfer(home, id, dir, *timeout, style),
        Command::Network { id, mode } => set_network(home, id, *mode, style),
        Command::Pause { .. }
        | Command::Resume { .. }
        | Command::PauseAll
        | Command::ResumeAll
        | Command::Recheck { .. }
        | Command::Announce { .. }
        | Command::Limit { .. } => transfer_action(home, &cli.command, style),
        Command::Peers { .. } | Command::Trackers { .. } => swarm(home, &cli.command, style),
        Command::Search(a) => search(a, home, style),
        Command::Get {
            url,
            dir,
            name,
            overwrite,
            timeout,
        } => {
            let options = crate::fetch::FetchOptions {
                sort_torrents: dir.is_none(),
                dir: library_dir(home, dir.as_deref())?,
                name: name.clone(),
                overwrite: *overwrite,
                timeout: Duration::from_secs(*timeout),
            };
            get(url, &options, progress, style)
        }
        Command::Video(a) => video(home, a, style, progress),
        Command::CreateTorrent(a) => create_torrent(home, a, style),
        Command::TorrentInfo { file } => {
            let s = crate::create::read_torrent(file)?;
            let human = render_summary(&s, style);
            done("torrent-info", &s, human)
        }
        Command::Magnet(m) => magnet(home, m, style),
        Command::Settings(s) => settings(home, s, style),
        Command::Vpn => vpn(style),
        Command::I2p(c) => i2p(home, c, style),
        Command::IpFilter(c) => ipfilter(home, c, style),
        Command::Library(c) => library(home, c, style),
        Command::Logs {
            lines,
            grep,
            follow,
            clear,
        } => logs(home, *lines, grep.as_deref(), *follow, *clear, cli.json),
        Command::Icebridge(IcebridgeCommand::Identity { create, file, bits }) => {
            identity(home, *create, file.as_deref(), *bits, style)
        }
        Command::Icebridge(cmd) => mesh_command(home, cmd),
        Command::Update { check } => {
            let report = crate::update::run(*check)?;
            done("update", &report, report.to_string())
        }
        Command::Licenses => licenses(),
        Command::Skill => {
            let report = crate::skill::report();
            let human = report.markdown.trim_end_matches('\n').to_owned();
            done("skill", &report, human)
        }
        Command::Schema { command } => schema(command.as_deref()),
        Command::Version => version(),
        Command::Daemon => {
            crate::daemon::run(home)?;
            done(
                "daemon",
                &serde_json::json!({"stopped": true}),
                String::new(),
            )
        }
    }
}

fn licenses() -> Result<Done> {
    let report = crate::licenses::report();
    let human = report.text.trim_end_matches('\n').to_owned();
    done("licenses", &report, human)
}

fn get(
    url: &str,
    options: &crate::fetch::FetchOptions,
    progress: bool,
    style: Style,
) -> Result<Done> {
    let tty = progress && std::io::stderr().is_terminal();
    let mut last = Instant::now();
    let started = Instant::now();
    let mut stderr = std::io::stderr();
    let mut show = |got: u64, total: Option<u64>| {
        if !tty || last.elapsed() < Duration::from_millis(250) {
            return;
        }
        last = Instant::now();
        let rate = got / started.elapsed().as_secs().max(1);
        let _ = match total {
            Some(t) if t > 0 => write!(
                stderr,
                "\r{CLEAR_LINE}{:>3}.{}%  {} of {}  {}",
                got.saturating_mul(100) / t,
                got.saturating_mul(1000) / t % 10,
                format_bytes(got),
                format_bytes(t),
                format_rate(rate)
            ),
            _ => write!(
                stderr,
                "\r{CLEAR_LINE}{}  {}",
                format_bytes(got),
                format_rate(rate)
            ),
        };
        let _ = stderr.flush();
    };
    let r = crate::fetch::get(url, options, &mut show);
    if tty {
        let _ = writeln!(std::io::stderr());
    }
    let r = r?;
    let human = format!(
        "{} {} ({}{})",
        style.green("saved:"),
        r.path.display(),
        format_bytes(r.size_bytes),
        if r.resumed_bytes > 0 {
            format!(", resumed after {}", format_bytes(r.resumed_bytes))
        } else {
            String::new()
        }
    );
    done("get", &r, human)
}

/// `peers` and `trackers`.
fn swarm(home: &Home, command: &Command, style: Style) -> Result<Done> {
    match command {
        Command::Peers { id } => {
            let r: crate::peers::PeersReport =
                client::request_as(home, &Request::Peers { id: id.clone() })?;
            let mut human = format!("{} peers of {}", r.peers.len(), style.bold(&r.name));
            for p in &r.peers {
                let _ = write!(
                    human,
                    "\n  {:<24} {:>5.1}%{} ↓{:>10} ↑{:>10}  {}  {}  [{}]",
                    p.address,
                    f64::from(p.progress) * 100.0,
                    if p.seed { " seed" } else { "     " },
                    format_rate(p.download_rate),
                    format_rate(p.upload_rate),
                    if p.client.is_empty() { "?" } else { &p.client },
                    p.transport,
                    p.sources.join(", ")
                );
            }
            done("peers", &r, human)
        }
        Command::Trackers { id, add, remove } => {
            let r: crate::peers::TrackersReport = client::request_as(
                home,
                &Request::Trackers {
                    id: id.clone(),
                    add: add.clone(),
                    remove: remove.clone(),
                },
            )?;
            let human = render_trackers(&r, style);
            done("trackers", &r, human)
        }
        _ => Err(FwError::internal("not a swarm command")),
    }
}

/// The trackers and web seeds of a transfer, for people.
#[must_use]
pub fn render_trackers(r: &crate::peers::TrackersReport, style: Style) -> String {
    let mut human = format!("{} trackers of {}", r.trackers.len(), style.bold(&r.name));
    for t in &r.trackers {
        let state = if t.working {
            style.green("working")
        } else if t.updating {
            "announcing".to_string()
        } else if t.fails > 0 {
            style.red(&format!("failed {}x", t.fails))
        } else {
            "not contacted".to_string()
        };
        let _ = write!(
            human,
            "\n  tier {}  {}  {state}",
            t.tier,
            style.cyan(&single_line(&t.url))
        );
        if t.fallback {
            human.push_str("  (added by fw: it has no I2P tracker)");
        }
        if t.seeds >= 0 || t.peers >= 0 {
            let _ = write!(human, "  seeds {} peers {}", t.seeds.max(0), t.peers.max(0));
        }
        if !t.message.is_empty() {
            let _ = write!(human, "  ({})", t.message);
        }
    }
    for w in &r.web_seeds {
        let _ = write!(human, "\n  web seed  {}", style.cyan(&single_line(w)));
    }
    human
}

/// `files`, `priority` and `sequential`.
fn file_action(home: &Home, command: &Command, style: Style) -> Result<Done> {
    match command {
        Command::Files { id } => {
            let r: FilesReport = client::request_as(home, &Request::Files { id: id.clone() })?;
            let human = render_files(&r, style);
            done("files", &r, human)
        }
        Command::Priority {
            id,
            priority,
            files,
        } => {
            let r: FilesReport = client::request_as(
                home,
                &Request::Prioritize {
                    id: id.clone(),
                    priority: *priority,
                    files: files.clone(),
                },
            )?;
            let human = render_files(&r, style);
            done("priority", &r, human)
        }
        Command::Sequential { id, mode } => {
            let r: FilesReport = client::request_as(
                home,
                &Request::Sequential {
                    id: id.clone(),
                    on: *mode,
                },
            )?;
            let human = format!(
                "{} sequential download {} for {}",
                style.green("ok:"),
                if r.sequential { "on" } else { "off" },
                r.name
            );
            done("sequential", &r, human)
        }
        _ => Err(FwError::internal("not a file action")),
    }
}

fn resume(home: &Home, command: &Command, style: Style) -> Result<Done> {
    let one = |request: Request| -> Result<Transfer> { client::request_as(home, &request) };
    match command {
        Command::Resume {
            id,
            seed_ratio,
            seed_time,
            unlimited,
        } => {
            if *unlimited || seed_ratio.is_some() || seed_time.is_some() {
                let seeding = SeedOptions {
                    defaults: *unlimited,
                    no_seed: Some(false),
                    ratio: if *unlimited {
                        Some(crate::seeding::Choice::Set(
                            crate::seeding::Ratio::UNLIMITED,
                        ))
                    } else {
                        *seed_ratio
                    },
                    time: if *unlimited {
                        Some(crate::seeding::Choice::Set(0))
                    } else {
                        *seed_time
                    },
                    bytes: unlimited.then_some(0),
                    ..SeedOptions::default()
                };
                one(Request::Limit {
                    id: id.clone(),
                    download: None,
                    upload: None,
                    seeding,
                })?;
            }
            let t = one(Request::Resume { id: id.clone() })?;
            let human = format!("{} {}", style.green("resumed"), describe(&t, style));
            done("resume", &t, human)
        }
        _ => Err(FwError::internal("not a resume command")),
    }
}

/// `pause`, `resume`, `pause-all`, `resume-all`, `recheck`, `announce` and `limit`.
fn transfer_action(home: &Home, command: &Command, style: Style) -> Result<Done> {
    let one = |request: Request| -> Result<Transfer> { client::request_as(home, &request) };
    match command {
        Command::Pause { id } => {
            let t = one(Request::Pause { id: id.clone() })?;
            let human = format!("{} {}", style.yellow("paused"), describe(&t, style));
            done("pause", &t, human)
        }
        Command::Resume { .. } => resume(home, command, style),
        Command::PauseAll | Command::ResumeAll => {
            let all = matches!(command, Command::PauseAll);
            let request = if all {
                Request::PauseAll
            } else {
                Request::ResumeAll
            };
            let transfers: Vec<Transfer> = client::request_as(home, &request)?;
            let human = render_transfers(&transfers, style);
            let name = if all { "pause-all" } else { "resume-all" };
            done(name, &TransfersReport { transfers }, human)
        }
        Command::Recheck { id } => {
            let t = one(Request::Recheck { id: id.clone() })?;
            let human = format!("{} {}", style.green("rechecking"), describe(&t, style));
            done("recheck", &t, human)
        }
        Command::Announce { id } => {
            let t = one(Request::Announce { id: id.clone() })?;
            let human = format!("{} {}", style.green("announced"), describe(&t, style));
            done("announce", &t, human)
        }
        Command::Limit {
            id,
            down,
            up,
            seed_ratio,
            seed_time,
            no_seed,
            seed,
            seed_defaults,
            seed_bytes,
            publish,
            no_publish,
            keep_if_seeds_below,
        } => {
            let t = one(Request::Limit {
                id: id.clone(),
                download: *down,
                upload: *up,
                seeding: SeedOptions {
                    ratio: *seed_ratio,
                    time: *seed_time,
                    no_seed: if *no_seed {
                        Some(true)
                    } else {
                        seed.then_some(false)
                    },
                    defaults: *seed_defaults,
                    bytes: *seed_bytes,
                    publish: (*publish || *no_publish).then_some(*publish),
                    min_seeds: *keep_if_seeds_below,
                    ..SeedOptions::default()
                },
            })?;
            let shown = |n: u64| {
                if n == 0 {
                    "unlimited".to_string()
                } else {
                    format_rate(n)
                }
            };
            let human = format!(
                "{} {} limits: down {}, up {}, seeding {}",
                style.green("ok:"),
                describe(&t, style),
                shown(t.download_limit),
                shown(t.upload_limit),
                seed_limits(&t.sharing)
            );
            done("limit", &t, human)
        }
        _ => Err(FwError::internal("not a transfer action")),
    }
}

fn set_network(
    home: &Home,
    id: &str,
    mode: crate::network::NetworkMode,
    style: Style,
) -> Result<Done> {
    let t: Transfer = client::request_as(
        home,
        &Request::Network {
            id: id.to_string(),
            mode,
        },
    )?;
    let human = format!(
        "{} {} {} now uses {} ({})",
        style.green("ok:"),
        style.cyan(t.short_id()),
        t.name,
        network_label(t.network),
        t.state.label()
    );
    done("network", &t, human)
}

/// The human answer of the `fw ipfilter` commands that change or list the ranges.
fn render_ipfilter(name: &str, report: &crate::ipfilter::IpFilterReport, style: Style) -> String {
    let mut human = match name {
        "ipfilter.list" => {
            let mut h = format!("{} blocked ranges", report.total);
            for r in &report.ranges {
                let _ = write!(h, "\n  {:<39} {:<39} {}", r.first, r.last, r.description);
            }
            if report.total > report.ranges.len() {
                let _ = write!(h, "\n  ... and {} more", report.total - report.ranges.len());
            }
            h
        }
        "ipfilter.clear" => format!("{} the IP filter is empty", style.green("ok:")),
        _ => format!(
            "{} added {} ranges ({} blocked in all{})",
            style.green("ok:"),
            report.added,
            report.total,
            if report.skipped > 0 {
                format!(", {} lines skipped", report.skipped)
            } else {
                String::new()
            }
        ),
    };
    if name != "ipfilter.list" && !report.applied {
        human.push_str("\nthe engine is not running: it applies the filter when it starts");
    }
    human
}

fn library_dir(home: &Home, dir: Option<&std::path::Path>) -> Result<std::path::PathBuf> {
    Ok(match dir {
        Some(d) => crate::settings::absolute(d.to_path_buf()),
        None => Settings::load(home)?.save_dir,
    })
}

fn library_listing(
    home: &Home,
    a: &LibraryListArgs,
    query: Option<&str>,
) -> Result<crate::library::LibraryReport> {
    let dir = library_dir(home, a.dir.as_deref())?;
    let mut files: Vec<_> = crate::library::scan(&dir)
        .into_iter()
        .filter(|f| a.r#type.is_none_or(|k| f.kind == k))
        .filter(|f| query.is_none_or(|q| crate::library::matches(f, q)))
        .collect();
    crate::library::sort(&mut files, a.sort);
    Ok(crate::library::LibraryReport {
        dir,
        total: files.len(),
        total_bytes: files.iter().map(|f| f.size_bytes).sum(),
        files: files.into_iter().skip(a.offset).take(a.limit).collect(),
    })
}

fn library(home: &Home, c: &LibraryCommand, style: Style) -> Result<Done> {
    let (name, r) = match c {
        LibraryCommand::List(a) => ("library.list", library_listing(home, a, None)?),
        LibraryCommand::Search { words, list } => (
            "library.search",
            library_listing(home, list, Some(&words.join(" ")))?,
        ),
        LibraryCommand::Open { path } => {
            let opened = crate::library::open(&crate::settings::absolute(path.clone()))?;
            return done(
                "library.open",
                &opened,
                format!("opened {}", opened.path.display()),
            );
        }
        LibraryCommand::Delete { paths, dir } => {
            let dir = library_dir(home, dir.as_deref())?;
            // Check every path before deleting any.
            let targets = paths
                .iter()
                .map(|p| crate::library::inside(&dir, &crate::settings::absolute(p.clone())))
                .collect::<Result<Vec<_>>>()?;
            let mut deleted = Vec::new();
            for t in targets {
                std::fs::remove_file(&t)
                    .map_err(|e| FwError::io(&format!("deleting {}", t.display()), &e))?;
                deleted.push(t);
            }
            let human = format!("{} deleted {} files", style.green("ok:"), deleted.len());
            let r = crate::library::Deleted { dir, deleted };
            return done("library.delete", &r, human);
        }
    };
    let mut human = format!(
        "{} files, {} in {}",
        r.total,
        format_bytes(r.total_bytes),
        r.dir.display()
    );
    for f in &r.files {
        let _ = write!(
            human,
            "\n  {:>10}  {:<9}  {}",
            format_bytes(f.size_bytes),
            serde_json::to_value(f.kind)
                .ok()
                .and_then(|v| v.as_str().map(str::to_string))
                .unwrap_or_default(),
            style.cyan(&f.relative)
        );
    }
    if r.total > r.files.len() {
        let _ = write!(human, "\n  ({} shown)", r.files.len());
    }
    done(name, &r, human)
}

fn logs(
    home: &Home,
    lines: usize,
    grep: Option<&str>,
    follow: bool,
    clear: bool,
    json: bool,
) -> Result<Done> {
    if clear {
        crate::logs::clear(home)?;
        let mut r = crate::logs::report(home, None, 0)?;
        r.cleared = true;
        return done("logs", &r, format!("emptied {}", r.file.display()));
    }
    let r = crate::logs::report(home, grep, lines)?;
    if !follow {
        let human = if r.lines.is_empty() {
            format!("nothing in {}", r.file.display())
        } else {
            r.lines.join("\n")
        };
        return done("logs", &r, human);
    }
    if json {
        return Err(
            FwError::invalid("--follow prints lines as they come; it has no --json")
                .with_hint("use fw --json watch for machine-readable events"),
        );
    }
    for l in &r.lines {
        println!("{l}");
    }
    follow_log(&r.file, grep)
}

/// Prints the log's new lines as they come, until interrupted.
fn follow_log(file: &std::path::Path, grep: Option<&str>) -> Result<Done> {
    use std::io::{Read, Seek, SeekFrom};
    let mut seen = std::fs::metadata(file).map_or(0, |m| m.len());
    let needle = grep.map(str::to_lowercase);
    let mut partial = String::new();
    loop {
        std::thread::sleep(Duration::from_millis(500));
        let len = std::fs::metadata(file).map_or(0, |m| m.len());
        if len < seen {
            seen = 0; // emptied or rotated
        }
        if len == seen {
            continue;
        }
        let Ok(mut f) = std::fs::File::open(file) else {
            continue;
        };
        if f.seek(SeekFrom::Start(seen)).is_err() {
            continue;
        }
        let mut bytes = Vec::new();
        let _ = f.take(crate::logs::MAX_READ_BYTES).read_to_end(&mut bytes);
        seen += bytes.len() as u64;
        partial.push_str(&String::from_utf8_lossy(&bytes));
        while let Some((line, rest)) = partial.split_once('\n') {
            let shown: String = line
                .chars()
                .map(|c| if c.is_control() && c != '\t' { ' ' } else { c })
                .collect();
            if needle
                .as_deref()
                .is_none_or(|n| shown.to_lowercase().contains(n))
            {
                println!("{shown}");
            }
            partial = rest.to_string();
        }
    }
}

/// Asks the running engine to apply `ip_filter.txt` again; `false` when it is not running.
fn reload_ip_filter(home: &Home) -> Result<bool> {
    match client::request(home, &Request::ReloadIpFilter) {
        Ok(_) => Ok(true),
        Err(e) if e.code == ErrorCode::DaemonNotRunning => Ok(false),
        Err(e) => Err(e),
    }
}

/// Reads a block list from a file or an http(s) URL.
fn read_block_list(source: &str) -> Result<Vec<u8>> {
    let limit = crate::ipfilter::MAX_LIST_BYTES;
    let lower = source.get(..8).unwrap_or(source).to_ascii_lowercase();
    if lower.starts_with("http://") || lower.starts_with("https://") {
        return crate::search::fetch_bytes(source, Duration::from_secs(300), limit);
    }
    let path = crate::settings::absolute(std::path::PathBuf::from(source));
    let len = std::fs::metadata(&path)
        .map_err(|e| FwError::io(&format!("reading {}", path.display()), &e))?
        .len();
    if len > limit {
        return Err(FwError::invalid(format!(
            "{} is larger than {} MiB",
            path.display(),
            limit / 1024 / 1024
        )));
    }
    std::fs::read(&path).map_err(|e| FwError::io(&format!("reading {}", path.display()), &e))
}

fn ipfilter(home: &Home, c: &IpFilterCommand, style: Style) -> Result<Done> {
    use crate::ipfilter::{IpCheck, IpFilterReport, parse_line};
    let mut ranges = crate::ipfilter::load(home)?;
    let (name, mut report) = match c {
        IpFilterCommand::List { limit } => {
            let report = IpFilterReport {
                total: ranges.len(),
                ranges: ranges.iter().take(*limit).cloned().collect(),
                ..IpFilterReport::default()
            };
            ("ipfilter.list", report)
        }
        IpFilterCommand::Check { address } => {
            let address = crate::ipfilter::parse_address(address)
                .ok_or_else(|| FwError::invalid(format!("`{address}` is not an IP address")))?;
            let range = crate::ipfilter::blocking(&ranges, address).cloned();
            let check = IpCheck {
                address,
                blocked: range.is_some(),
                range,
            };
            let human = match &check.range {
                Some(r) => format!(
                    "{} {address} is blocked by {}-{}{}",
                    style.red("blocked:"),
                    r.first,
                    r.last,
                    if r.description.is_empty() {
                        String::new()
                    } else {
                        format!(" ({})", r.description)
                    }
                ),
                None => format!("{} {address} is not blocked", style.green("ok:")),
            };
            return done("ipfilter.check", &check, human);
        }
        IpFilterCommand::Clear => {
            crate::ipfilter::save(home, &[])?;
            ("ipfilter.clear", IpFilterReport::default())
        }
        IpFilterCommand::Add {
            ranges: texts,
            description,
        } => {
            let mut added = Vec::new();
            for t in texts {
                let mut r = parse_line(t).filter(|_| !t.contains('\t')).ok_or_else(|| {
                    FwError::invalid(format!("`{t}` is not an address, a range or a CIDR block"))
                        .with_hint(
                            "examples: 1.2.3.4, 1.2.3.0-1.2.3.255, 10.0.0.0/8, 2001:db8::/32",
                        )
                })?;
                if !description.is_empty() {
                    r = crate::ipfilter::IpRange::new(r.first, r.last, description).unwrap_or(r);
                }
                added.push(r);
            }
            let before = ranges.len();
            ranges.extend(added.iter().cloned());
            let total = crate::ipfilter::save(home, &ranges)?;
            let report = IpFilterReport {
                total,
                added: total.saturating_sub(before),
                ranges: added,
                ..IpFilterReport::default()
            };
            ("ipfilter.add", report)
        }
        IpFilterCommand::Import { source, replace } => {
            let parsed = crate::ipfilter::parse_list(&read_block_list(source)?)?;
            if parsed.ranges.is_empty() {
                return Err(FwError::invalid(format!(
                    "{source} has no ranges fw can read ({} lines skipped)",
                    parsed.skipped
                ))
                .with_hint("fw reads eMule .dat, P2P (name:first-last), CIDR and plain ranges"));
            }
            if *replace {
                ranges.clear();
            }
            let before = ranges.len();
            ranges.extend(parsed.ranges);
            let total = crate::ipfilter::save(home, &ranges)?;
            let report = IpFilterReport {
                total,
                added: total.saturating_sub(before),
                skipped: parsed.skipped,
                ..IpFilterReport::default()
            };
            ("ipfilter.import", report)
        }
    };
    if name != "ipfilter.list" {
        report.applied = reload_ip_filter(home)?;
    }
    let human = render_ipfilter(name, &report, style);
    done(name, &report, human)
}

/// The words people read for a network mode.
fn network_label(mode: crate::network::NetworkMode) -> &'static str {
    match mode {
        crate::network::NetworkMode::Mixed => "clearnet and I2P (mixed)",
        crate::network::NetworkMode::I2pOnly => "I2P only",
        crate::network::NetworkMode::ClearnetOnly => "clearnet only",
    }
}

fn move_transfer(
    home: &Home,
    id: &str,
    dir: &std::path::Path,
    timeout: u64,
    style: Style,
) -> Result<Done> {
    let dir = crate::settings::absolute(dir.to_path_buf());
    let reply = client::send(
        &client::daemon_info(home)?,
        &Request::Move {
            id: id.to_string(),
            dir,
            timeout_secs: timeout,
        },
        Duration::from_secs(timeout.saturating_add(30)),
    )?;
    let r: crate::engine::MoveResult = serde_json::from_value(reply)
        .map_err(|e| FwError::internal(format!("unexpected reply from the engine: {e}")))?;
    let human = if r.moved {
        format!(
            "{} moved {} {}\n  from {}\n  to   {}",
            style.green("ok:"),
            style.cyan(r.id.get(..8).unwrap_or(&r.id)),
            r.name,
            r.from.display(),
            r.to.display()
        )
    } else {
        format!("{} is already in {}", r.name, r.to.display())
    };
    done("move", &r, human)
}

fn remove(
    home: &Home,
    id: &str,
    delete_files: bool,
    delete_torrent: bool,
    style: Style,
) -> Result<Done> {
    let r: RemoveResult = client::request_as(
        home,
        &Request::Remove {
            id: id.to_string(),
            delete_files,
            delete_torrent,
        },
    )?;
    let mut human = format!(
        "removed {} {}{}",
        style.cyan(r.id.get(..8).unwrap_or(&r.id)),
        r.name,
        if r.files_deleted {
            " (files deleted)"
        } else {
            " (files kept)"
        }
    );
    if let Some(path) = &r.torrent_deleted {
        let _ = write!(human, "\ndeleted {}", path.display());
    } else if delete_torrent {
        human.push_str("\nno .torrent file deleted: there was none, or it moved or changed");
    }
    done("rmtransfer", &r, human)
}

fn vpn(style: Style) -> Result<Done> {
    let r = crate::vpn::detect();
    let human = if r.active {
        let via = if r.interfaces.is_empty() {
            String::new()
        } else {
            format!(" through {}", r.interfaces.join(", "))
        };
        format!(
            "{} VPN is connected{via} (found by {})",
            style.green("yes:"),
            r.method
        )
    } else {
        format!(
            "{} no VPN found. Turn on VPN-Drop protection with `fw settings set vpn_required on` to keep BitTorrent off without one.",
            style.yellow("no:")
        )
    };
    done("vpn", &r, human)
}

fn identity(
    home: &Home,
    create: bool,
    file: Option<&std::path::Path>,
    bits: u32,
    style: Style,
) -> Result<Done> {
    let path = file.map_or_else(|| home.identity_file(), std::path::Path::to_path_buf);
    let s = if create && !path.exists() {
        if path == home.identity_file() {
            // Making an identity is not choosing about the node.
            home.ensure()?;
            crate::paths::write_atomic(&crate::icebridge::recorded_file(home), b"", true)?;
        }
        crate::icebridge::create(&path, bits)?
    } else {
        crate::icebridge::read(&path)?
    };
    let human = format!(
        "{}IceBridge identity {}\n  node id     {}\n  public key  {}\n  proof       {} bits{}",
        if s.created { "created " } else { "" },
        style.dim(&s.file.display().to_string()),
        style.cyan(&s.node_id),
        s.public_key,
        s.pow_bits,
        if s.valid {
            String::new()
        } else {
            style.red(" (below the 20 FrostWire requires)")
        }
    );
    done("icebridge.identity", &s, human)
}

fn schema(command: Option<&str>) -> Result<Done> {
    let command = if command == Some("upgrade") {
        Some("update")
    } else {
        command
    };
    let all = crate::schema::schemas();
    let value = match command {
        None => serde_json::to_value(&all).unwrap_or_default(),
        Some(name) => all.get(name).cloned().ok_or_else(|| {
            FwError::new(ErrorCode::NotFound, format!("no command `{name}`")).with_hint(format!(
                "known: {}",
                all.keys().cloned().collect::<Vec<_>>().join(", ")
            ))
        })?,
    };
    let human = serde_json::to_string_pretty(&value).unwrap_or_default();
    done("schema", &value, human)
}

fn version() -> Result<Done> {
    let v = VersionReport {
        fw: env!("CARGO_PKG_VERSION").into(),
        build: crate::reports::build_number(env!("CARGO_PKG_VERSION")),
        release_build: crate::reports::is_release_build(),
        libtorrent: rlibtorrent::libtorrent_version(),
        frostwire_rlibtorrent: env!("FW_RLIBTORRENT_VERSION").into(),
        frostwire_dht: env!("FW_DHT_VERSION").into(),
        icebridge_rs: env!("FW_ICEBRIDGE_VERSION").into(),
        frostwire_i2p: env!("FW_I2P_VERSION").into(),
        os: std::env::consts::OS.into(),
        arch: std::env::consts::ARCH.into(),
    };
    let human = format!(
        "fw {} (libtorrent {}, {} {})\n  frostwire-rlibtorrent {}\n  frostwire-dht {}\n  icebridge-rs {} (FrostWire IceBridge)\n  frostwire-i2p {}\n{}",
        v.fw,
        v.libtorrent,
        v.os,
        v.arch,
        v.frostwire_rlibtorrent,
        v.frostwire_dht,
        v.icebridge_rs,
        v.frostwire_i2p,
        crate::output::SUPPORT
    );
    done("version", &v, human)
}

/// What the person must be told before the engine sends anything, one line each.
fn notices(home: &Home) -> Option<String> {
    let notices: Vec<String> = [
        crate::reports::tell(home).map(Into::into),
        crate::icebridge::tell(home),
    ]
    .into_iter()
    .flatten()
    .collect();
    (!notices.is_empty()).then(|| notices.join("\n"))
}

fn start(home: &Home, foreground: bool) -> Result<Done> {
    let log_file = home.log_file().display().to_string();
    if let Some(info) = client::running(home, client::START_TIMEOUT)? {
        let r = StartReport {
            already_running: true,
            foreground: false,
            pid: info.pid,
            port: info.port,
            version: info.version,
            home: home.root().display().to_string(),
            log_file,
            // An engine can be running that never said it.
            notice: crate::icebridge::tell(home),
        };
        let mut human = format!("the FrostWire engine is already running (pid {})", r.pid);
        if let Some(notice) = &r.notice {
            human = format!("{human}\n{notice}");
        }
        return done("start", &r, human);
    }
    if foreground {
        if let Some(notice) = notices(home) {
            crate::daemon_log!("{notice}");
        }
        crate::daemon::run(home)?;
        let r = StartReport {
            already_running: false,
            foreground: true,
            pid: std::process::id(),
            port: 0,
            version: env!("CARGO_PKG_VERSION").into(),
            home: home.root().display().to_string(),
            log_file,
            notice: None,
        };
        return done("start", &r, "the FrostWire engine stopped".into());
    }
    let exe = std::env::current_exe().map_err(|e| FwError::io("finding the fw program", &e))?;
    let info = client::spawn(home, &exe)?;
    let r = StartReport {
        already_running: false,
        foreground: false,
        pid: info.pid,
        port: info.port,
        version: info.version,
        home: home.root().display().to_string(),
        log_file,
        notice: notices(home),
    };
    let mut human = format!(
        "{} the FrostWire engine is running (pid {}). Try `fw search <words>` or `fw download <magnet>`.",
        Style::for_stream(crate::output::ColorChoice::Auto, false).green("started:"),
        r.pid
    );
    if let Some(notice) = &r.notice {
        let _ = write!(human, "\n{notice}");
    }
    let _ = write!(human, "\n{}", crate::output::SUPPORT);
    done("start", &r, human)
}

fn stop(home: &Home) -> Result<Done> {
    match client::stop(home) {
        Ok(info) => done(
            "stop",
            &StopReport {
                was_running: true,
                pid: Some(info.pid),
            },
            "the FrostWire engine stopped; transfers resume at the next `fw start`".into(),
        ),
        Err(e) if e.code == ErrorCode::DaemonNotRunning => done(
            "stop",
            &StopReport {
                was_running: false,
                pid: None,
            },
            "the FrostWire engine was not running".into(),
        ),
        Err(e) => Err(e),
    }
}

fn status(home: &Home, style: Style) -> Result<Done> {
    let engine: Option<EngineStatus> = match client::request_as(home, &Request::Status) {
        Ok(s) => Some(s),
        Err(e) if e.code == ErrorCode::DaemonNotRunning => None,
        Err(e) => return Err(e),
    };
    let r = StatusReport {
        running: engine.is_some(),
        home: home.root().display().to_string(),
        engine,
        update: crate::update::known(home),
    };
    let mut human = match &r.engine {
        None => format!(
            "{} the FrostWire engine is not running. Start it with `fw start`.",
            style.yellow("stopped:")
        ),
        Some(s) => {
            let mut h = format!(
                "{} FrostWire engine {} (pid {}, up {})\n",
                style.green("running:"),
                s.version,
                s.pid,
                format_duration(Some(s.uptime_seconds))
            );
            let _ = writeln!(
                h,
                "  transfers  {}   down {}   up {}",
                s.transfers,
                format_rate(s.download_rate),
                format_rate(s.upload_rate)
            );
            let _ = writeln!(
                h,
                "  port       {}   DHT {}",
                s.listen_port,
                if s.dht_running {
                    format!("on ({} nodes)", s.dht_nodes)
                } else {
                    "off".into()
                }
            );
            let _ = writeln!(h, "  saving to  {}", s.save_dir);
            let _ = write!(
                h,
                "  I2P        {}   VPN-Drop protection {}",
                if s.i2p_enabled { "on" } else { "off" },
                match (s.vpn_required, s.vpn_blocked) {
                    (false, _) => "off".to_string(),
                    (true, false) => "on".to_string(),
                    (true, true) => style.red("on: no VPN, BitTorrent held back"),
                }
            );
            h
        }
    };
    if let Some(update) = &r.update {
        let _ = write!(human, "\n{} {update}", style.yellow("update:"));
    }
    done("status", &r, human)
}

fn add_source(home: &Home, source: &DownloadSource) -> Result<AddSource> {
    Ok(match source {
        DownloadSource::Magnet(m) => AddSource::Magnet(m.clone()),
        DownloadSource::File(p) => AddSource::TorrentFile(p.clone()),
        DownloadSource::Url(url) => {
            let bytes =
                crate::search::fetch_bytes(url, Duration::from_secs(60), MAX_TORRENT_DOWNLOAD)?;
            rlibtorrent::TorrentInfo::from_bytes(&bytes).map_err(|e| {
                FwError::invalid(format!("{url} did not return a .torrent file: {e}"))
                    .with_hint("to download a plain file over HTTP use `fw get <url>`")
            })?;
            std::fs::create_dir_all(home.incoming_dir())
                .map_err(|e| FwError::io("creating the incoming folder", &e))?;
            let name = format!(
                "{}.torrent",
                crate::daemon::new_token()?.get(..12).unwrap_or("download")
            );
            let path = home.incoming_dir().join(name);
            crate::paths::write_atomic(&path, &bytes, true)?;
            AddSource::TorrentFile(path)
        }
    })
}

/// Refuses a link to a .torrent before it is fetched, which shows the website this computer's
/// address: for an I2P-only download, and while VPN-Drop protection has no VPN.
fn may_fetch_torrent(home: &Home, network: Option<crate::network::NetworkMode>) -> Result<()> {
    let network = match network {
        Some(mode) => mode,
        None => Settings::load(home)?.i2p.default_network,
    };
    if network == crate::network::NetworkMode::I2pOnly {
        return Err(
            FwError::invalid("I2P-only downloads cannot fetch a .torrent URL over HTTP")
                .with_hint("use a local .torrent file or a magnet with an I2P tracker"),
        );
    }
    let engine: EngineStatus = client::request_as(home, &Request::Status)?;
    if engine.vpn_blocked {
        return Err(FwError::vpn_required());
    }
    Ok(())
}

fn preview_sharing(home: &Home, options: &SeedOptions) -> Result<()> {
    let settings = Settings::load(home)?;
    let mut own = crate::seeding::Overrides::default();
    own.apply(options);
    let policy = crate::seeding::Policy::resolve(&settings, own, false, false);
    let bytes = own.bytes.unwrap_or(settings.seed_bytes_limit);
    let s = crate::seeding::Sharing {
        ratio_limit: policy.ratio.value(),
        time_limit_seconds: (policy.time_secs != 0).then_some(policy.time_secs),
        no_seed: policy.no_seed,
        byte_limit: (bytes != 0).then_some(bytes),
        min_seeds: own.min_seeds,
        automatic_listing: options
            .publish
            .or(settings.icebridge.share_seeding)
            .unwrap_or(true),
        ..Default::default()
    };
    writeln!(
        Terminal::new(std::io::stderr()),
        "For a new download: {} · automatic listings {}. Pieces may upload during download.",
        seed_limits(&s),
        listing_label(&s)
    )
    .map_err(|e| FwError::io("showing sharing choices", &e))
}

fn download(home: &Home, a: &DownloadArgs, style: Style, progress: bool) -> Result<Done> {
    let source = classify(&a.source)?;
    for p in &a.peers {
        crate::input::parse_peer(p)?;
    }
    client::daemon_info(home)?;
    if matches!(source, DownloadSource::Url(_)) {
        may_fetch_torrent(home, a.network)?;
    }
    let seeding = SeedOptions {
        ratio: a.seed_ratio,
        time: a.seed_time,
        no_seed: a.no_seed.then_some(true),
        bytes: a.seed_bytes,
        publish: (a.publish || a.no_publish).then_some(a.publish),
        min_seeds: a.keep_if_seeds_below,
        ..SeedOptions::default()
    };
    if progress && std::io::stderr().is_terminal() {
        preview_sharing(home, &seeding)?;
    }
    let add = add_source(home, &source)?;
    let result: Result<AddResult> = client::request_as(
        home,
        &Request::Add {
            source: add.clone(),
            save_dir: a.dir.clone().map(crate::settings::absolute),
            peers: a.peers.clone(),
            paused: a.paused,
            only: a.only.clone(),
            sequential: a.sequential,
            network: a.network,
            seeding,
            published: false,
        },
    );
    // An engine that did not answer in time may still read the fetched file.
    let answered = !matches!(&result, Err(e) if e.code == ErrorCode::Timeout);
    if let (DownloadSource::Url(_), AddSource::TorrentFile(fetched)) = (&source, &add)
        && answered
    {
        let _ = std::fs::remove_file(fetched);
    }
    let result = result?;
    let mut transfer = result.transfer;
    if a.wait {
        transfer = wait_for(
            home,
            &transfer.id,
            a.timeout.map(Duration::from_secs),
            progress,
        )?;
    }
    let human = if a.wait {
        format!(
            "{} {} -> {}",
            style.green("done:"),
            describe(&transfer, style),
            transfer.save_path
        )
    } else if result.added {
        format!(
            "{} {}\n  follow it with `fw transfers`, or wait for it with `fw download --wait`",
            style.green("added:"),
            describe(&transfer, style)
        )
    } else {
        format!(
            "{} {}",
            style.yellow("already there:"),
            describe(&transfer, style)
        )
    };
    let human = format!("{human}\n  {}", sharing_summary(&transfer));
    done(
        "download",
        &DownloadReport {
            added: result.added,
            waited: a.wait,
            transfer,
        },
        human,
    )
}

fn wait_for(home: &Home, id: &str, timeout: Option<Duration>, progress: bool) -> Result<Transfer> {
    let started = Instant::now();
    let tty = progress && std::io::stderr().is_terminal();
    let mut stderr = Terminal::new(std::io::stderr());
    loop {
        let t: Transfer = client::request_as(home, &Request::Get { id: id.to_string() })?;
        if tty {
            let _ = write!(
                stderr,
                "\r{CLEAR_LINE}{} {:>5.1}%  {}  {} peers  eta {}",
                fit(&t.name, 40),
                t.progress * 100.0,
                format_rate(t.download_rate),
                t.peers,
                format_duration(t.eta_seconds)
            );
            let _ = stderr.flush();
        }
        if t.is_complete() {
            // Finished is not "on disk" yet: the engine flushes the write cache first. It is not
            // finished after all when that fails, and the next look says why.
            let settle = Request::Settle { id: id.to_string() };
            match client::request_as::<Transfer>(home, &settle) {
                Ok(settled) if settled.is_complete() => {
                    if tty {
                        let _ = writeln!(stderr);
                    }
                    return Ok(settled);
                }
                Ok(_) => {}
                // A slow disk is still writing.
                Err(e) if e.code == ErrorCode::Timeout => {}
                Err(e) => return Err(e),
            }
        }
        if t.sharing.budget_blocked && !t.is_complete() {
            return Err(FwError::new(
                ErrorCode::Conflict,
                "BitTorrent is on hold for an upload budget",
            )
            .with_hint("see fw budget and retry after the allowance resets"));
        }
        if t.state == TransferState::Error {
            if tty {
                let _ = writeln!(stderr);
            }
            return Err(FwError::new(
                ErrorCode::Engine,
                format!(
                    "the transfer stopped with an error: {}",
                    t.error.unwrap_or_default()
                ),
            ));
        }
        if timeout.is_some_and(|limit| started.elapsed() > limit) {
            if tty {
                let _ = writeln!(stderr);
            }
            return Err(FwError::new(
                ErrorCode::Timeout,
                format!(
                    "{} is not finished yet ({:.1}%)",
                    t.name,
                    t.progress * 100.0
                ),
            )
            .with_hint("it keeps downloading in the background; see `fw transfers`"));
        }
        std::thread::sleep(Duration::from_millis(500));
    }
}

/// The word for a transfer's state: `stopped` when a seeding limit paused it.
fn state_word(t: &Transfer) -> &'static str {
    if t.stop_reason.is_some() {
        "stopped"
    } else {
        t.state.label()
    }
}

/// The seeding limits of a transfer, as one phrase.
fn seed_limits(s: &crate::seeding::Sharing) -> String {
    if s.no_seed {
        return "off (stops once complete)".into();
    }
    let ratio = s
        .ratio_limit
        .map_or_else(|| "unlimited".into(), |r| r.to_string());
    let time = s
        .time_limit_seconds
        .map_or_else(|| "unlimited".into(), |t| format_duration(Some(t)));
    let mut limits = format!("ratio {ratio}, time {time}");
    if let Some(n) = s.byte_limit {
        let _ = write!(limits, ", upload {}", format_bytes(n));
    }
    if let Some(n) = s.min_seeds {
        let _ = write!(limits, ", target {n} other seeds");
    }
    if let Some(n) = s.deadline {
        let _ = write!(limits, ", until {}", crate::logs::utc_timestamp(n));
    }
    limits
}

fn listing_label(s: &crate::seeding::Sharing) -> &'static str {
    if s.automatic_listing {
        "on for eligible public seeds"
    } else {
        "off"
    }
}

fn sharing_summary(t: &Transfer) -> String {
    let s = &t.sharing;
    let listing = listing_label(s);
    let state = t
        .stop_reason
        .map_or_else(|| seed_limits(s), |r| r.label().to_string());
    format!(
        "Seeding: {state} | uploaded {} | automatic listings: {listing}",
        format_bytes(s.uploaded_bytes)
    )
}

fn contribution(home: &Home, cli: &Cli, style: Style) -> Result<Done> {
    let progress = !cli.json;
    match &cli.command {
        Command::Preserve(a) => preserve::preserve(home, a, style, progress),
        Command::Seeds {
            active,
            stopped,
            unlimited,
        } => seeds(home, *active, *stopped, *unlimited, style),
        Command::Stats | Command::Budget => {
            let r: crate::engine::accounting::Report =
                client::request_as(home, &Request::Accounting)?;
            done(command_name(&cli.command), &r, r.human())
        }
        _ => Err(FwError::internal("not a contribution command")),
    }
}

fn seeds(home: &Home, active: bool, stopped: bool, unlimited: bool, style: Style) -> Result<Done> {
    let mut transfers: Vec<Transfer> = client::request_as(home, &Request::List)?;
    transfers.retain(|t| {
        let paused =
            t.state == TransferState::Paused && (t.progress >= 1.0 || t.stop_reason.is_some());
        let running = t.state == TransferState::Seeding;
        let s = &t.sharing;
        let bounded = s.no_seed
            || s.ratio_limit.is_some()
            || s.time_limit_seconds.is_some()
            || s.byte_limit.is_some()
            || s.deadline.is_some();
        (running || paused || t.state == TransferState::Finished)
            && (!active || running)
            && (!stopped || paused)
            && (!unlimited || !bounded)
    });
    let mut out = String::from("ID      RATIO   SEEDED     STATUS / NAME");
    for t in &transfers {
        let s = &t.sharing;
        let ratio = s.ratio.map_or_else(|| "-".into(), |r| format!("{r:.2}"));
        let state = t.stop_reason.map_or_else(|| t.state.label(), |r| r.label());
        let _ = write!(
            out,
            "\n{}  {ratio:>5}   {:<9}  {state}  {}\n        {}",
            style.cyan(t.short_id()),
            format_duration(Some(s.seeding_seconds)),
            t.name,
            seed_limits(s)
        );
    }
    if transfers.is_empty() {
        out = "No matching seeds.".into();
    }
    done("seeds", &TransfersReport { transfers }, out)
}

fn describe(t: &Transfer, style: Style) -> String {
    format!(
        "{} {} ({}, {:.1}% of {})",
        style.cyan(t.short_id()),
        t.name,
        state_word(t),
        t.progress * 100.0,
        if t.total_bytes == 0 {
            "unknown size".to_string()
        } else {
            format_bytes(t.total_bytes)
        }
    )
}

/// The `fw transfers` table.
#[must_use]
pub fn render_transfers(transfers: &[Transfer], style: Style) -> String {
    if transfers.is_empty() {
        return "no transfers. Add one with `fw download <magnet|torrent|url>`".into();
    }
    let mut out = style.bold(&format!(
        "{:<8}  {:<36}  {:<11}  {:>6}  {:>10}  {:>11}  {:>11}  {:>5}  {:>6}",
        "ID", "NAME", "STATE", "DONE", "SIZE", "DOWN", "UP", "PEERS", "ETA"
    ));
    for t in transfers {
        let state = match t.state {
            TransferState::Seeding | TransferState::Finished => {
                style.green(&fit(t.state.label(), 11))
            }
            TransferState::Paused | TransferState::Queued => style.yellow(&fit(state_word(t), 11)),
            TransferState::Error => style.red(&fit(t.state.label(), 11)),
            _ => fit(t.state.label(), 11),
        };
        let _ = write!(
            out,
            "\n{}  {}  {}  {:>5.1}%  {:>10}  {:>11}  {:>11}  {:>5}  {:>6}",
            style.cyan(&fit(t.short_id(), 8)),
            fit(&t.name, 36),
            state,
            t.progress * 100.0,
            if t.total_bytes == 0 {
                "?".to_string()
            } else {
                format_bytes(t.total_bytes)
            },
            format_rate(t.download_rate),
            format_rate(t.upload_rate),
            t.peers,
            format_duration(t.eta_seconds)
        );
    }
    out
}

fn render_transfer_detail(t: &Transfer, style: Style) -> String {
    let mut h = format!("{}\n", style.bold(&t.name));
    let _ = writeln!(h, "  id        {}", style.cyan(&t.id));
    let why = t
        .stop_reason
        .map_or_else(String::new, |r| format!(" (stopped: {})", r.label()));
    let _ = writeln!(h, "  state     {}{why}", t.state.label());
    let _ = writeln!(
        h,
        "  progress  {:.1}% ({} of {})",
        t.progress * 100.0,
        format_bytes(t.done_bytes),
        format_bytes(t.total_bytes)
    );
    let _ = writeln!(
        h,
        "  speed     down {}  up {}",
        format_rate(t.download_rate),
        format_rate(t.upload_rate)
    );
    let _ = writeln!(h, "  peers     {} ({} seeds)", t.peers, t.seeds);
    let _ = writeln!(h, "  eta       {}", format_duration(t.eta_seconds));
    let _ = writeln!(h, "  saving to {}", t.save_path);
    let _ = writeln!(h, "  network   {}", network_label(t.network));
    if t.download_limit > 0 || t.upload_limit > 0 {
        let shown = |n: u64| {
            if n == 0 {
                "unlimited".to_string()
            } else {
                format_rate(n)
            }
        };
        let _ = writeln!(
            h,
            "  limits    down {}  up {}",
            shown(t.download_limit),
            shown(t.upload_limit)
        );
    }
    let shared = &t.sharing;
    let _ = writeln!(
        h,
        "  sharing   uploaded {}{}, seeded {}{}",
        format_bytes(shared.uploaded_bytes),
        shared
            .ratio
            .map_or_else(String::new, |r| format!(" (ratio {r:.2})")),
        format_duration(Some(shared.seeding_seconds)),
        if shared.published {
            ", published by you"
        } else {
            ""
        }
    );
    let _ = writeln!(h, "  seeding   {}", seed_limits(shared));
    let _ = writeln!(h, "  automatic listings   {}", listing_label(shared));
    if let Some(e) = &t.error {
        let _ = writeln!(h, "  error     {}", style.red(e));
    }
    let _ = write!(h, "  magnet    {}", t.magnet);
    h
}

fn unix_now() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map_or(0, |d| d.as_secs())
}

/// `fw watch`: prints events as they happen (one envelope per line with --json), then
/// returns the summary.
fn watch(home: &Home, a: &WatchArgs, json: bool, style: Style) -> Result<Done> {
    use crate::watch::{EventKind, WatchReport, Watcher};
    let only = match &a.id {
        Some(id) => {
            Some(client::request_as::<Transfer>(home, &Request::Get { id: id.clone() })?.id)
        }
        None => None,
    };
    let started = Instant::now();
    let interval = Duration::from_secs_f64(a.interval);
    let mut watcher = Watcher::default();
    let mut count = 0u64;
    let reason = loop {
        let mut transfers: Vec<Transfer> = client::request_as(home, &Request::List)?;
        if let Some(id) = &only {
            transfers.retain(|t| &t.id == id);
        }
        let mut out = std::io::stdout().lock();
        let mut end = None;
        for e in watcher.look(&transfers, unix_now()) {
            count += 1;
            if json {
                let data = serde_json::to_value(&e)
                    .map_err(|err| FwError::internal(format!("encoding an event: {err}")))?;
                let event = crate::output::success_json("watch.event", data);
                let _ = writeln!(out, "{}", crate::output::json_line(&event));
            } else {
                let mut text = format!(
                    "{:<8}  {}  {}",
                    e.event.label(),
                    style.dim(e.transfer.short_id()),
                    describe(&e.transfer, style)
                );
                if let Some(prev) = e.previous_state {
                    let _ = write!(text, " (was {})", prev.label());
                }
                if let Some(reason) = e.transfer.stop_reason {
                    let _ = write!(text, " ({})", reason.label());
                }
                if let Some(error) = &e.transfer.error {
                    let _ = write!(text, " ({})", style.red(error));
                }
                let _ = writeln!(Terminal::new(&mut out), "{text}");
            }
            if only.is_some() && e.event == EventKind::Removed {
                end = Some("removed");
            }
        }
        let _ = out.flush();
        drop(out);
        if end.is_none()
            && a.until_complete
            && let Some(t) = transfers.first()
        {
            if t.is_complete() {
                // Finished is not "on disk" yet: the engine flushes the write cache first.
                // Failed or removed meanwhile: the next look has the event for it.
                let settle = Request::Settle { id: t.id.clone() };
                match client::request_as::<Transfer>(home, &settle) {
                    Ok(settled) if settled.is_complete() => end = Some("complete"),
                    Ok(_) => {}
                    Err(e) if matches!(e.code, ErrorCode::NotFound | ErrorCode::Timeout) => {}
                    Err(e) => return Err(e),
                }
            } else if t.state == TransferState::Error {
                end = Some("error");
            }
        }
        if let Some(why) = end {
            break why;
        }
        if a.timeout
            .is_some_and(|t| started.elapsed() >= Duration::from_secs(t))
        {
            break "timeout";
        }
        std::thread::sleep(interval);
    };
    let report = WatchReport {
        events: count,
        reason: reason.to_string(),
    };
    let human = style.dim(&format!("{count} events; stopped: {reason}"));
    done("watch", &report, human)
}

/// `fw files`: one line per file, number first (what `fw priority` takes).
#[must_use]
pub fn render_files(r: &FilesReport, style: Style) -> String {
    let mut out = String::new();
    if !r.metadata {
        let _ = write!(
            out,
            "{} the file list of {} is not known yet (its metadata has not arrived)",
            style.yellow("waiting:"),
            r.name
        );
        if !r.pending_only.is_empty() {
            let _ = write!(out, "\n  --only {} applies then", r.pending_only.join(" "));
        }
        return out;
    }
    let _ = writeln!(
        out,
        "{}",
        style.bold(&format!(
            "{:>5}  {:<6}  {:>5}  {:>10}  PATH",
            "#", "PRIO", "DONE", "SIZE"
        ))
    );
    for f in &r.files {
        let prio = match f.priority {
            crate::files::Priority::Skip => style.dim(f.priority.name()),
            _ => f.priority.name().to_string(),
        };
        let _ = writeln!(
            out,
            "{:>5}  {:<6}  {:>4.0}%  {:>10}  {}",
            f.index,
            prio,
            f.progress * 100.0,
            format_bytes(f.size_bytes),
            single_line(&f.path)
        );
    }
    let _ = write!(
        out,
        "{} files{}",
        r.files.len(),
        if r.sequential {
            ", sequential download"
        } else {
            ""
        }
    );
    out
}

fn render_summary(s: &TorrentSummary, style: Style) -> String {
    let mut h = format!("{}\n", style.bold(&single_line(&s.name)));
    let _ = writeln!(h, "  id        {}", style.cyan(&s.id));
    if let Some(v2) = &s.info_hash_v2 {
        let _ = writeln!(h, "  v2 hash   {v2}");
    }
    let _ = writeln!(
        h,
        "  size      {} in {} file(s), {} pieces of {}",
        format_bytes(s.total_bytes),
        s.files,
        s.pieces,
        format_bytes(u64::from(s.piece_size))
    );
    let _ = writeln!(h, "  trackers  {}", s.trackers.len());
    let _ = write!(h, "  magnet    {}", s.magnet);
    h
}

fn mesh_command(home: &Home, cmd: &IcebridgeCommand) -> Result<Done> {
    use crate::mesh::Action;
    let (name, action) = match cmd {
        IcebridgeCommand::Start {
            local,
            port,
            peer,
            bootstrap,
        } => (
            "icebridge.start",
            Action::Start {
                local: *local,
                bootstrap: *bootstrap,
                port: *port,
                peers: peer.clone(),
            },
        ),
        IcebridgeCommand::Stop => ("icebridge.stop", Action::Stop),
        IcebridgeCommand::Status => ("icebridge.status", Action::Status),
        IcebridgeCommand::Share { file } => (
            "icebridge.share",
            Action::Share(
                std::fs::canonicalize(file).map_err(|e| FwError::io("finding torrent", &e))?,
            ),
        ),
        IcebridgeCommand::Unshare { hash } => ("icebridge.unshare", Action::Unshare(hash.clone())),
        IcebridgeCommand::Identity { .. } => return Err(FwError::invalid("use identity")),
    };
    let mut r: crate::mesh::Report = match client::request_as(home, &Request::Icebridge { action })
    {
        // Turning it off needs no engine.
        Err(e) if e.code == ErrorCode::DaemonNotRunning && name == "icebridge.stop" => {
            crate::icebridge::turn_off(home)?;
            crate::mesh::Report::default()
        }
        r => r?,
    };
    let mut human = mesh_status(&r);
    if name == "icebridge.start" {
        r.notice = crate::icebridge::tell(home);
        if let Some(notice) = &r.notice {
            let _ = write!(human, "\n{notice}");
        }
    }
    done(name, &r, human)
}

fn mesh_status(r: &crate::mesh::Report) -> String {
    if !r.running {
        return match r.waiting {
            Some(why) if r.enabled => format!("IceBridge is not running: {}", why.label()),
            _ => "IceBridge stopped".into(),
        };
    }
    let mut out = format!(
        "IceBridge UDP {} · {} peer{} · {} shared, {} of them seeding",
        r.port,
        r.peers,
        if r.peers == 1 { "" } else { "s" },
        r.shared.len(),
        r.seeding.len()
    );
    if let Some(d) = &r.dht {
        let nodes = d
            .routing_nodes
            .map_or_else(|| "unknown".into(), |n| n.to_string());
        let _ = write!(
            out,
            "\nDHT UDP {} · {} · {nodes} routing nodes · candidates queued {} · rounds completed {}",
            d.port, d.phase, d.candidates, d.rounds
        );
        if let Some(error) = &d.last_error {
            let _ = write!(out, "\nDHT error: {error}");
        }
    } else if r.local {
        out.push_str("\nLocal only · DHT disabled");
    } else {
        out.push_str("\nDHT diagnostics unavailable · restart the engine to update");
    }
    let _ = write!(
        out,
        "\nIceBridge packets · {} in · {} out · {} rejected HELLOs",
        r.packets_in, r.packets_out, r.hello_rejected
    );
    for hash in &r.shared {
        let _ = write!(out, "\n{hash}");
    }
    out
}

fn ask_mesh(home: &Home, query: &str, a: &SearchArgs) -> Result<Vec<crate::search::SearchResult>> {
    let action = crate::mesh::Action::Search {
        query: query.to_string(),
        limit: a.limit,
        seconds: a.timeout.min(3),
    };
    client::request_as(home, &Request::Icebridge { action })
}

/// The web engines' report with the mesh's answer added.
fn with_mesh(
    query: String,
    web: Result<crate::search::SearchReport>,
    reply: Result<Vec<crate::search::SearchResult>>,
    mesh_only: bool,
    limit: usize,
) -> Result<crate::search::SearchReport> {
    use crate::search::{EngineReport, SearchReport};
    let mut r = match web {
        Ok(r) => r,
        Err(e) if reply.is_ok() => SearchReport {
            query,
            results: vec![],
            engines: vec![EngineReport {
                engine: "web".into(),
                results: 0,
                error: Some(e.message),
            }],
        },
        Err(e) => return Err(e),
    };
    let (rows, error) = match reply {
        Ok(rows) => (rows, None),
        Err(e) if !mesh_only => (vec![], Some(e.message)),
        Err(e) => return Err(e),
    };
    r.engines.push(EngineReport {
        engine: "icebridge".into(),
        results: rows.len(),
        error,
    });
    r.results.extend(rows);
    r.results = crate::search::merge(r.results, limit);
    Ok(r)
}

/// Why nothing is searched when there is no web engine and the mesh cannot answer.
fn web_off(home: &Home) -> Result<FwError> {
    let (why, fix) = if Settings::load(home)?.search.web {
        (
            "none of the engines in `search.engines` is known",
            "fw settings set search.engines all",
        )
    } else {
        (
            "web search is off (`search.web`)",
            "fw settings set search.web on",
        )
    };
    Ok(FwError::new(ErrorCode::Conflict, why).with_hint(format!(
        "turn it on with `{fix}`, or name engines with --engine"
    )))
}

fn search(a: &SearchArgs, home: &Home, style: Style) -> Result<Done> {
    // Without --engine, a node started by hand is asked as any engine is; the default node
    // is asked too, but says nothing while it cannot answer.
    let on = a.engine.is_empty() && Settings::load(home)?.icebridge.enabled != Some(false);
    let by_hand = on && crate::mesh::enabled(home);
    let by_default = on && !by_hand;
    let mesh = by_hand || a.engine.iter().any(|n| n.eq_ignore_ascii_case("icebridge"));
    let engines = if a.engine.is_empty() {
        let engines = Settings::load(home)?.search.enabled_engines();
        if engines.is_empty() && !mesh && !by_default {
            return Err(web_off(home)?);
        }
        engines
    } else {
        a.engine
            .iter()
            .filter(|n| !n.eq_ignore_ascii_case("icebridge"))
            .map(|n| {
                crate::search::Engine::from_name(n).ok_or_else(|| {
                    FwError::invalid(format!("there is no search engine `{n}`")).with_hint(format!(
                        "known engines: icebridge, {}",
                        crate::search::Engine::ALL
                            .iter()
                            .map(|e| e.name())
                            .collect::<Vec<_>>()
                            .join(", ")
                    ))
                })
            })
            .collect::<Result<Vec<_>>>()?
    };
    let query = a.query.join(" ");
    // The mesh is asked while the web engines answer, so it adds no time of its own.
    let (web, reply) = std::thread::scope(|scope| {
        let asked = (mesh || by_default).then(|| scope.spawn(|| ask_mesh(home, &query, a)));
        let web = crate::search::search(
            &query,
            &engines,
            a.limit,
            Duration::from_secs(a.timeout.max(1)),
        );
        let reply = asked.map(|t| {
            t.join()
                .unwrap_or_else(|_| Err(FwError::internal("the IceBridge search failed")))
        });
        (web, reply)
    });
    let r = match reply {
        Some(reply) if mesh || reply.is_ok() => {
            with_mesh(query, web, reply, engines.is_empty(), a.limit)?
        }
        // The default node has nothing to say yet: search as without it.
        _ if engines.is_empty() => return Err(web_off(home)?),
        _ => web?,
    };
    let human = render_search(&r, style);
    done("search", &r, human)
}

/// The human answer of `fw search`: a torrents table, then a videos table.
fn render_search(r: &crate::search::SearchReport, style: Style) -> String {
    use crate::search::ResultKind;
    if r.results.is_empty() {
        let mut human = format!("no results for `{}`", r.query);
        engine_notes(&mut human, r, style);
        return human;
    }
    let mut human = String::new();
    let torrents: Vec<_> = r
        .results
        .iter()
        .filter(|x| x.kind == ResultKind::Torrent)
        .collect();
    let videos: Vec<_> = r
        .results
        .iter()
        .filter(|x| x.kind == ResultKind::Video)
        .collect();
    if !torrents.is_empty() {
        human.push_str(&style.bold(&format!(
            "{:>3}  {:>6}  {:>10}  {:<50}  {:<11}  {}",
            "#", "SEEDS", "SIZE", "NAME", "ENGINE", "INFO HASH"
        )));
        for (i, x) in torrents.iter().enumerate() {
            let _ = write!(
                human,
                "\n{:>3}  {:>6}  {:>10}  {}  {:<11}  {}",
                i + 1,
                x.seeds,
                format_bytes(x.size_bytes),
                fit(&x.name, 50),
                x.engine,
                style.cyan(&x.info_hash)
            );
        }
    }
    if !videos.is_empty() {
        if !human.is_empty() {
            human.push_str("\n\n");
        }
        human.push_str(&style.bold(&format!(
            "{:>3}  {:>13}  {:>8}  {:<50}  {:<11}  {}",
            "#", "VIEWS", "LENGTH", "NAME", "ENGINE", "URL"
        )));
        for (i, x) in videos.iter().enumerate() {
            let _ = write!(
                human,
                "\n{:>3}  {:>13}  {:>8}  {}  {:<11}  {}",
                i + 1,
                x.views.map_or_else(|| "-".to_string(), |v| v.to_string()),
                format_duration(x.duration_seconds),
                fit(&x.name, 50),
                x.engine,
                style.cyan(x.url.as_deref().unwrap_or_default())
            );
        }
    }
    engine_notes(&mut human, r, style);
    if !torrents.is_empty() {
        human.push_str(
            "\ndownload a torrent with `fw download <info hash>` (or its magnet in --json output)",
        );
    }
    if !videos.is_empty() {
        human.push_str("\ndownload a video with `fw video <url>` (--audio for the sound only)");
    }
    human
}

fn engine_notes(human: &mut String, r: &crate::search::SearchReport, style: Style) {
    for e in r.engines.iter().filter(|e| e.error.is_some()) {
        let _ = write!(
            human,
            "\n{} {} failed: {}",
            style.yellow("note:"),
            e.engine,
            e.error.clone().unwrap_or_default()
        );
    }
}

fn video(home: &Home, a: &VideoArgs, style: Style, progress: bool) -> Result<Done> {
    if a.info {
        let i = crate::video::info(&a.url)?;
        let mut human = format!(
            "{}\n  extractor {}  duration {}\n",
            style.bold(&i.title),
            i.extractor,
            format_duration(i.duration_seconds)
        );
        for f in &i.formats {
            let _ = writeln!(
                human,
                "  {:<12} {:<5} {:>9}  v:{:<12} a:{:<12} {}",
                f.format_id,
                f.ext,
                match (f.width, f.height) {
                    (Some(w), Some(h)) => format!("{w}x{h}"),
                    (_, Some(h)) => format!("{h}p"),
                    _ => "-".into(),
                },
                f.vcodec,
                f.acodec,
                f.filesize.map_or_default(format_bytes)
            );
        }
        let human = human.trim_end().to_string();
        return done("video.info", &i, human);
    }
    let dir = match &a.dir {
        Some(d) => crate::settings::absolute(d.clone()),
        None => Settings::load(home)?.save_dir,
    };
    let mut stderr = std::io::stderr();
    let sink: Option<&mut dyn Write> = if progress { Some(&mut stderr) } else { None };
    let d = crate::video::download(&a.url, &dir, a.audio, sink)?;
    let human = format!(
        "{} {} ({}) -> {}",
        style.green("saved:"),
        d.title,
        format_bytes(d.bytes),
        single_line(&d.file.to_string_lossy())
    );
    done("video", &d, human)
}

fn create_torrent(home: &Home, a: &CreateArgs, style: Style) -> Result<Done> {
    if a.seed {
        client::daemon_info(home)?;
    }
    let opts = CreateOptions {
        output: a.output.clone(),
        trackers: a.trackers.clone(),
        default_trackers: !a.no_default_trackers,
        web_seeds: a.web_seeds.clone(),
        comment: a.comment.clone(),
        private: a.private,
        piece_size: a.piece_size.unwrap_or(0),
        format: if a.v1_only {
            Format::V1
        } else if a.v2_only {
            Format::V2
        } else {
            Format::Hybrid
        },
    };
    let created = crate::create::create(&a.path, &opts)?;
    let seeding = if a.seed {
        let content = crate::settings::absolute(a.path.clone());
        let parent = content.parent().map(std::path::Path::to_path_buf);
        let r: AddResult = client::request_as(
            home,
            &Request::Add {
                source: AddSource::TorrentFile(created.torrent_file.clone()),
                save_dir: parent,
                peers: vec![],
                paused: false,
                only: vec![],
                sequential: false,
                network: None,
                seeding: SeedOptions::default(),
                published: true,
            },
        )?;
        Some(r.transfer)
    } else {
        None
    };
    let mut human = format!(
        "{} {}\n{}",
        style.green("created:"),
        created.torrent_file.display(),
        render_summary(&created.info, style)
    );
    if seeding.is_some() {
        human.push_str("\n  seeding it now (see `fw transfers`)");
    }
    done("create-torrent", &CreateReport { created, seeding }, human)
}

fn magnet(home: &Home, m: &MagnetCommand, style: Style) -> Result<Done> {
    let (command, uri) = match m {
        MagnetCommand::Parse { uri } => ("magnet.parse", uri.trim().to_string()),
        MagnetCommand::Make {
            hash,
            name,
            trackers,
            default_trackers,
        } => {
            let h = parse_info_hash(hash).ok_or_else(|| {
                FwError::invalid(format!("`{hash}` is not an info hash"))
                    .with_hint("use 40 or 64 hex digits, or 32 base32 characters")
            })?;
            let mut all = trackers.clone();
            if *default_trackers {
                for t in crate::create::DEFAULT_TRACKERS {
                    if !all.iter().any(|x| x == t) {
                        all.push(t.to_string());
                    }
                }
            }
            let m = Magnet {
                info_hash_v1: (h.len() == 40).then(|| h.clone()),
                info_hash_v2: (h.len() == 64).then(|| h.clone()),
                name: name.clone(),
                trackers: all,
                ..Magnet::default()
            };
            ("magnet.make", m.to_uri())
        }
        MagnetCommand::Of { id } => {
            let t: Transfer = client::request_as(home, &Request::Get { id: id.clone() })?;
            ("magnet.of", t.magnet)
        }
    };
    let mut parsed = Magnet::parse(&uri)?;
    parsed.name = parsed.name.as_deref().map(single_line);
    let mut human = uri.clone();
    if command == "magnet.parse" {
        human = format!(
            "{}\n  id        {}\n  trackers  {}\n  peers     {}{}",
            style.bold(parsed.name.as_deref().unwrap_or("(no name)")),
            style.cyan(parsed.id()),
            parsed.trackers.len(),
            parsed.peers.len(),
            parsed
                .info_hash_v2
                .as_ref()
                .map_or_default(|v| format!("\n  v2 hash   {v}"))
        );
    }
    done(
        command,
        &MagnetReport {
            magnet: uri,
            parsed,
        },
        human,
    )
}

/// Tells the running engine to re-read the settings; `false` when it is not running.
fn apply(home: &Home) -> Result<bool> {
    match client::request(home, &Request::ReloadSettings) {
        Ok(_) => Ok(true),
        Err(e) if e.code == ErrorCode::DaemonNotRunning => Ok(false),
        Err(e) => Err(e),
    }
}

fn show_value(v: &serde_json::Value) -> String {
    match v {
        serde_json::Value::String(s) if s.is_empty() => "(empty)".into(),
        serde_json::Value::String(s) => single_line(s),
        other => other.to_string(),
    }
}

fn settings_list(home: &Home, s: &Settings, style: Style) -> Result<Done> {
    let mut entries = Vec::new();
    let mut human = String::new();
    for k in KEYS {
        let value = s.get(k.name)?;
        let _ = writeln!(
            human,
            "{}  {:<26}  {}",
            style.cyan(&fit(k.name, 18)),
            show_value(&value),
            style.dim(k.description)
        );
        entries.push(SettingEntry {
            key: k.name.into(),
            value,
            kind: k.kind.into(),
            description: k.description.into(),
        });
    }
    done(
        "settings.list",
        &SettingsList {
            file: home.settings_file().display().to_string(),
            settings: entries,
        },
        human.trim_end().to_string(),
    )
}

fn settings_reset(
    home: &Home,
    mut s: Settings,
    key: Option<&str>,
    all: bool,
    style: Style,
) -> Result<Done> {
    let keys: Vec<&str> = if all {
        KEYS.iter().map(|k| k.name).collect()
    } else {
        vec![key.unwrap_or_default()]
    };
    if all {
        s = crate::setup::unattended();
    } else {
        let defaults = crate::setup::unattended();
        match key {
            Some("seed_ratio_limit") => s.seed_ratio_limit = defaults.seed_ratio_limit,
            Some("seed_time_limit") => s.seed_time_limit = defaults.seed_time_limit,
            Some("icebridge.share_seeding") => s.icebridge.share_seeding = Some(false),
            _ => s.reset_key(key.unwrap_or_default())?,
        }
    }
    s.save(home)?;
    let applied = apply(home)?;
    let changed = keys
        .iter()
        .map(|k| {
            Ok(SettingValue {
                key: (*k).to_string(),
                value: s.get(k)?,
            })
        })
        .collect::<Result<Vec<_>>>()?;
    let human = changed
        .iter()
        .map(|c| format!("{} = {}", style.cyan(&c.key), show_value(&c.value)))
        .collect::<Vec<_>>()
        .join("\n");
    done(
        "settings.reset",
        &SettingsChange {
            changed,
            applied_to_engine: applied,
        },
        human,
    )
}

fn settings(home: &Home, c: &SettingsCommand, style: Style) -> Result<Done> {
    let mut s = crate::setup::current(home)?;
    match c {
        SettingsCommand::List => settings_list(home, &s, style),
        SettingsCommand::Get { key } => {
            let value = s.get(key)?;
            let human = show_value(&value);
            done(
                "settings.get",
                &SettingValue {
                    key: key.clone(),
                    value,
                },
                human,
            )
        }
        SettingsCommand::Set { key, value } => {
            if matches!(
                key.as_str(),
                "upload_budget_daily" | "upload_budget_monthly" | "seed_bytes_limit"
            ) && home.daemon_file().exists()
            {
                let _: crate::engine::accounting::Report =
                    client::request_as(home, &Request::Accounting)?;
            }
            s.set(key, value)?;
            s.save(home)?;
            if !s.reports {
                crate::reports::discard(home);
            } else if key == "reports" {
                // Whoever turns them on knows.
                let _ = crate::reports::tell(home);
            }
            let applied = apply(home)?;
            let new = s.get(key)?;
            let human = format!(
                "{} = {}{}",
                style.cyan(key),
                show_value(&new),
                if applied {
                    " (applied to the running engine)"
                } else {
                    ""
                }
            );
            done(
                "settings.set",
                &SettingsChange {
                    changed: vec![SettingValue {
                        key: key.clone(),
                        value: new,
                    }],
                    applied_to_engine: applied,
                },
                human,
            )
        }
        SettingsCommand::Reset { key, all } => settings_reset(home, s, key.as_deref(), *all, style),
        SettingsCommand::Path => {
            let path = home.settings_file().display().to_string();
            done("settings.path", &PathReport { path: path.clone() }, path)
        }
    }
}

fn i2p_report(home: &Home, s: &Settings, engine_running: bool) -> I2pReport {
    if s.i2p.router == RouterKind::External {
        let probe = crate::i2p::probe(&s.i2p.host, s.i2p.port, Duration::from_secs(3));
        return I2pReport {
            enabled: s.i2p.enabled,
            router: s.i2p.router,
            builtin: None,
            host: s.i2p.host.clone(),
            port: s.i2p.port,
            advice: probe.outcome.advice().to_string(),
            probe,
            engine_running,
        };
    }
    let status = if engine_running {
        client::request_as::<RouterStatus>(home, &Request::Router).unwrap_or_default()
    } else {
        RouterStatus::default()
    };
    let probe = status.sam_address.map_or_else(
        || ProbeResult {
            outcome: crate::i2p::Outcome::Closed,
            sam_version: String::new(),
        },
        |a| crate::i2p::probe(&a.ip().to_string(), a.port(), Duration::from_secs(3)),
    );
    I2pReport {
        enabled: s.i2p.enabled,
        router: s.i2p.router,
        host: "127.0.0.1".to_string(),
        port: status.sam_address.map_or(0, |a| a.port()),
        advice: if s.i2p.enabled {
            status.phase.advice().to_string()
        } else {
            "turn I2P on with `fw i2p start`".to_string()
        },
        builtin: Some(status),
        probe,
        engine_running,
    }
}

fn render_router(r: &I2pReport, status: &RouterStatus, style: Style) -> String {
    let phase = match status.phase {
        Phase::Off => style.dim("not running"),
        Phase::Starting => style.yellow("starting"),
        Phase::Ready => style.green("ready"),
        Phase::NoVpn => style.red("held back, no VPN"),
        Phase::Failed => style.red("failed"),
    };
    let mut h = format!("built-in router {phase}");
    if let Some(sam) = status.sam_address {
        let _ = write!(
            h,
            "\n  {} peers, {} routers known, tunnels {} in and {} out, SAM at {sam}",
            status.peers, status.known_routers, status.inbound_tunnels, status.outbound_tunnels
        );
        let reach = status.public_address.map_or_else(
            || "others reach it over links it opens".to_string(),
            |a| format!("others can dial it at {a}"),
        );
        let _ = write!(
            h,
            "\n  carries {} tunnels of other users ({} passed on); {reach}",
            status.transit_tunnels,
            crate::units::format_bytes(status.transit_bytes)
        );
        let tested = |reach: Option<crate::router::Reach>| {
            reach.map_or("not tested yet", crate::router::Reach::describe)
        };
        let _ = write!(
            h,
            "\n  {} links over UDP; its UDP port: {}",
            status.ssu2_links,
            tested(status.udp)
        );
        if let Some(ipv6) = status.ipv6 {
            let _ = write!(h, "; IPv6: {}", ipv6.describe());
        }
    }
    if let (Some(e), true) = (&status.last_error, status.phase != Phase::Ready) {
        let _ = write!(h, "\n  last error: {e}");
    }
    let _ = write!(h, "\n  {}", r.advice);
    h
}

fn render_i2p(r: &I2pReport, style: Style) -> String {
    let on = if r.enabled {
        style.green("on")
    } else {
        style.dim("off")
    };
    if let Some(status) = &r.builtin {
        return format!("I2P {on}  {}", render_router(r, status, style));
    }
    format!(
        "I2P {on}  router {}:{} {}\n  {}",
        r.host,
        r.port,
        if r.probe.ok() {
            style.green(&format!("answers (SAM {})", r.probe.sam_version))
        } else {
            style.yellow("does not answer")
        },
        r.advice
    )
}

/// Refuses an external router that does not answer.
fn check_external(s: &Settings) -> Result<()> {
    let probe = crate::i2p::probe(&s.i2p.host, s.i2p.port, Duration::from_secs(3));
    if probe.ok() {
        return Ok(());
    }
    Err(FwError::new(
        ErrorCode::I2pUnavailable,
        format!("no I2P router answers on {}:{}", s.i2p.host, s.i2p.port),
    )
    .with_hint(format!(
        "{} (or turn it on anyway with --force, or use fw's own router with --builtin)",
        probe.outcome.advice()
    )))
}

fn i2p(home: &Home, c: &I2pCommand, style: Style) -> Result<Done> {
    let mut s = crate::setup::current(home)?;
    let (command, running) = match c {
        I2pCommand::Status => ("i2p.status", client::ping(home).is_ok()),
        I2pCommand::Start {
            builtin,
            external,
            host,
            port,
            force,
        } => {
            if let Some(h) = host {
                s.set("i2p.host", h)?;
            }
            if let Some(p) = port {
                s.i2p.port = *p;
            }
            if *builtin {
                s.i2p.router = RouterKind::Builtin;
            } else if *external || host.is_some() || port.is_some() {
                s.i2p.router = RouterKind::External;
            }
            if s.i2p.router == RouterKind::External && !force {
                check_external(&s)?;
            }
            s.i2p.enabled = true;
            s.save(home)?;
            ("i2p.start", apply(home)?)
        }
        I2pCommand::Stop => {
            s.i2p.enabled = false;
            s.save(home)?;
            ("i2p.stop", apply(home)?)
        }
    };
    let r = i2p_report(home, &s, running);
    let human = render_i2p(&r, style);
    done(command, &r, human)
}
