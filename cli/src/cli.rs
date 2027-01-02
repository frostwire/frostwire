// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The command line: every command, flag and example `fw --help` shows.
//!
//! ```
//! use clap::Parser;
//! let cli = frostwire::cli::Cli::try_parse_from(["fw", "--json", "pause", "c12f"]).unwrap();
//! assert!(cli.json);
//! assert!(matches!(cli.command, frostwire::cli::Command::Pause { .. }));
//! ```

use crate::output::ColorChoice;
use clap::{Args, Parser, Subcommand};
use std::path::PathBuf;

const ABOUT: &str = "FrostWire for the command line and for AI agents";

const LONG_ABOUT: &str = "\
FrostWire for the command line and for AI agents: search, BitTorrent downloads, magnet links,
torrent creation, video and audio downloads, VPN detection and I2P.

A background engine (`fw start`) keeps transfers going between commands.
Add --json for machine-readable output on stdout
(schemas: `fw schema`); errors then carry a stable code and a nonzero exit status.";

const AFTER_HELP: &str = "\
Examples:
  fw skill                                   print the bundled Markdown guide for agents
  fw start                                   start the background engine
  fw search ubuntu 24.04                     search torrents and videos
  fw download 'magnet:?xt=urn:btih:...'      download a magnet link
  fw download c12fe1c06bba254a9dc9f519b...   download by info hash alone (found on the DHT)
  fw download ./file.torrent --wait          download and wait until it finishes
  fw transfers                               list transfers
  fw pause c12f                              pause by id (any 4+ character prefix)
  fw files c12f                              list a transfer's files
  fw --json watch                            one JSON line per transfer event
  fw download ./show.torrent --only '*.mkv'  download only some files
  fw video https://example.com/watch?v=ID    download a video
  fw create-torrent ./my-album               make a .torrent and a magnet link
  fw settings set download_limit 2M          limit downloads to 2 MiB/s
  fw --json status                           the engine's status, as JSON

Exit status: 0 ok, 1 internal, 2 usage, 3 engine not running, 4 not found, 5 invalid input,
6 network, 7 io, 8 conflict, 9 timeout, 10 VPN required, 11 I2P unavailable, 12 engine
error, 13 unsupported. Docs: https://github.com/frostwire/frostwire/tree/master/cli

Support development: https://www.frostwire.com/give";

/// `fw`: the parsed command line.
#[derive(Debug, Parser)]
#[command(
    name = "fw",
    version,
    before_help = "AI agents: run `fw skill` first for this version's full instructions and best practices.",
    about = ABOUT,
    long_about = LONG_ABOUT,
    after_help = AFTER_HELP,
    propagate_version = true
)]
pub struct Cli {
    /// Print one JSON document on stdout (for scripts and agents).
    #[arg(long, global = true, env = "FW_JSON", value_parser = clap::builder::BoolishValueParser::new(), num_args = 0, default_missing_value = "true", default_value = "false")]
    pub json: bool,

    /// When to use colors in human output.
    #[arg(long, global = true, value_enum, default_value_t = ColorChoice::Auto, value_name = "WHEN")]
    pub color: ColorChoice,

    /// The FrostWire home (settings, engine state). Default: $FW_HOME or the platform configuration folder under frostwire.
    #[arg(long, global = true, value_name = "DIR")]
    pub home: Option<PathBuf>,

    /// The command.
    #[command(subcommand)]
    pub command: Command,
}

/// Every command.
#[derive(Debug, Subcommand)]
pub enum Command {
    /// Start the background engine (it keeps transfers going).
    #[command(
        after_help = "Examples:\n  fw start\n  fw start --foreground   # run in this terminal (services, debugging)"
    )]
    Start {
        /// Run the engine in this process instead of in the background.
        #[arg(long)]
        foreground: bool,
    },
    /// Stop the background engine (transfers resume at the next `fw start`).
    #[command(after_help = "Example:\n  fw stop")]
    Stop,
    /// Show whether the engine runs, its speeds, port and transfers.
    #[command(
        after_help = "Examples:\n  fw status\n  fw --json status | jq .data.engine.listen_port"
    )]
    Status,
    /// Download a magnet link, an info hash, a .torrent URL or a .torrent file.
    #[command(
        after_help = "Examples:\n  fw download 'magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a'\n  fw download c12fe1c06bba254a9dc9f519b335aa7c1367a88a   # info hash alone, peers from the DHT\n  fw download https://example.com/file.torrent --dir ~/Downloads\n  fw download ./file.torrent --wait --timeout 3600\n  fw download ./show.torrent --only '*.mkv' --only 'Extras/*'\n  fw download 'magnet:?xt=urn:btih:...' --sequential   # play while it downloads\n  fw download ./album.torrent --network i2p   # needs an I2P tracker and fw i2p start"
    )]
    Download(DownloadArgs),
    /// Download and help preserve a torrent while other seeds are scarce.
    #[command(
        after_help = "Example: fw preserve ./model.torrent --min-seeds 5 --duration 30d --max-upload 100G"
    )]
    Preserve(crate::app::preserve::PreserveArgs),
    /// Show seeding progress, limits and reasons for stopping.
    #[command(after_help = "Examples: fw seeds --active, fw --json seeds --unlimited")]
    Seeds {
        /// Only actively seeding transfers.
        #[arg(long, conflicts_with = "stopped")]
        active: bool,
        /// Only completed, paused transfers.
        #[arg(long)]
        stopped: bool,
        /// Only transfers without seeding limits.
        #[arg(long)]
        unlimited: bool,
    },
    /// Show local lifetime BitTorrent contribution totals.
    #[command(after_help = "Example: fw --json stats")]
    Stats,
    /// Show today's and this month's upload budgets (UTC).
    #[command(after_help = "Example: fw settings set upload_budget_daily 10G")]
    Budget,
    /// List the transfers.
    #[command(
        visible_alias = "ls",
        after_help = "Examples:\n  fw transfers\n  fw --json transfers | jq '.data.transfers[] | {id, state, progress}'"
    )]
    Transfers,
    /// Show one transfer.
    #[command(after_help = "Example:\n  fw show c12f")]
    Show {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// Pause a transfer.
    #[command(after_help = "Example:\n  fw pause c12f")]
    Pause {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// Resume a paused transfer.
    #[command(after_help = "Example:\n  fw resume c12f")]
    Resume {
        /// Explicitly remove per-transfer seeding limits and resume.
        #[arg(long, conflicts_with_all=["seed_ratio","seed_time"])]
        unlimited: bool,
        /// Set a new total share ratio target.
        #[arg(long,value_parser=parse_ratio_choice)]
        seed_ratio: Option<crate::seeding::Choice<crate::seeding::Ratio>>,
        /// Set a new total seeding time.
        #[arg(long,value_parser=parse_time_choice)]
        seed_time: Option<crate::seeding::Choice<u64>>,
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// Pause every transfer.
    #[command(name = "pause-all", after_help = "Example:\n  fw pause-all")]
    PauseAll,
    /// Resume every paused or failed transfer (I2P only ones wait while I2P is off).
    #[command(name = "resume-all", after_help = "Example:\n  fw resume-all")]
    ResumeAll,
    /// Check a transfer's files against its pieces again (after they changed on disk).
    #[command(after_help = "Example:\n  fw recheck c12f")]
    Recheck {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// Announce a transfer to its trackers and the DHT now, to find peers sooner.
    #[command(after_help = "Example:\n  fw announce c12f")]
    Announce {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// The peers a transfer is connected to: address, client, progress, speeds, source.
    #[command(
        after_help = "Examples:\n  fw peers c12f\n  fw --json peers c12f | jq '.data.peers[].address'"
    )]
    Peers {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// A transfer's trackers and how their announces go; add or remove trackers.
    #[command(
        after_help = "Examples:\n  fw trackers c12f\n  fw trackers c12f --add udp://tracker.example:1337/announce\n  fw trackers c12f --remove http://dead.example/announce"
    )]
    Trackers {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// Add this tracker (http, https or udp); repeat for more.
        #[arg(long, value_name = "URL")]
        add: Vec<String>,
        /// Remove this tracker; repeat for more.
        #[arg(long, value_name = "URL")]
        remove: Vec<String>,
    },
    /// Set a transfer's own speed and seeding limits (kept across restarts).
    #[command(
        group(clap::ArgGroup::new("change").required(true).multiple(true).args(["down", "up", "seed_ratio", "seed_time", "no_seed", "seed", "seed_defaults","seed_bytes","publish","no_publish","keep_if_seeds_below"])),
        after_help = "Examples:\n  fw limit c12f --down 2M\n  fw limit c12f --up 100K --down unlimited\n  fw limit c12f --seed-ratio 2 --seed-time 7d\n  fw limit c12f --seed-ratio unlimited   # this one has no ratio limit\n  fw limit c12f --no-seed               # stop seeding once complete\n  fw limit c12f --seed-defaults         # follow the settings again\n\nThe global speed limits (fw settings set download_limit 5M) still apply on top. A seeding\nlimit of a transfer replaces the global one (seed_ratio_limit, seed_time_limit, seeding).\nRaising or removing the limit that stopped a transfer starts it again."
    )]
    Limit {
        /// Upload threshold including uploads while downloading (5G, unlimited).
        #[arg(long,value_parser=parse_bytes,conflicts_with="no_seed")]
        seed_bytes: Option<u64>,
        /// List this eligible seed on IceBridge.
        #[arg(long, conflicts_with = "no_publish")]
        publish: bool,
        /// Exclude this seed from automatic IceBridge listings.
        #[arg(long)]
        no_publish: bool,
        /// Keep seeding past the ratio if fewer other seeds are known (0 disables).
        #[arg(long, conflicts_with = "no_seed")]
        keep_if_seeds_below: Option<u32>,
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// Download limit (500K, 2M, unlimited).
        #[arg(long, value_parser = parse_rate, value_name = "RATE")]
        down: Option<u64>,
        /// Upload limit (500K, 2M, unlimited).
        #[arg(long, value_parser = parse_rate, value_name = "RATE")]
        up: Option<u64>,
        /// Stop seeding at this share ratio (1.5, unlimited, or default for the setting).
        #[arg(long, value_parser = parse_ratio_choice, value_name = "RATIO", conflicts_with = "no_seed")]
        seed_ratio: Option<crate::seeding::Choice<crate::seeding::Ratio>>,
        /// Stop after seeding this long (30m, 7d, unlimited, or default for the setting).
        #[arg(long, value_parser = parse_time_choice, value_name = "TIME", conflicts_with = "no_seed")]
        seed_time: Option<crate::seeding::Choice<u64>>,
        /// Do not seed it: stop once complete (pieces are still uploaded while downloading).
        #[arg(long, conflicts_with = "seed")]
        no_seed: bool,
        /// Seed it, even when the `seeding` setting is off.
        #[arg(long)]
        seed: bool,
        /// Forget its own seeding choices and follow the settings.
        #[arg(long)]
        seed_defaults: bool,
    },
    /// List a transfer's files with their progress and priority.
    #[command(
        after_help = "Examples:\n  fw files c12f\n  fw --json files c12f | jq '.data.files[] | select(.priority != \"skip\") | .path'"
    )]
    Files {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
    /// Set the priority of some files of a transfer (skip to not download them).
    #[command(
        after_help = "Examples:\n  fw priority c12f skip '*.nfo' 'Sample/*'\n  fw priority c12f high 0 3\n  fw priority c12f normal '*'\n\nPriorities: skip, low, normal, high. Files are numbers from `fw files` or patterns\n(case-insensitive; * matches anything, ? one character; a pattern matches a file's path or name)."
    )]
    Priority {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// skip, low, normal or high.
        #[arg(value_parser = parse_priority)]
        priority: crate::files::Priority,
        /// File numbers (from `fw files`) or patterns.
        #[arg(required = true, num_args = 1..)]
        files: Vec<String>,
    },
    /// Download a transfer's pieces in order (to play it while it downloads), or not.
    #[command(after_help = "Examples:\n  fw sequential c12f on\n  fw sequential c12f off")]
    Sequential {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// on or off.
        #[arg(value_parser = parse_on_off, action = clap::ArgAction::Set)]
        mode: bool,
    },
    /// Print an event each time a transfer is added, gets its metadata, changes state or is
    /// removed (one JSON envelope per line with --json).
    #[command(
        after_help = "Examples:\n  fw watch\n  fw --json watch | jq -c 'select(.command == \"watch.event\") | .data | {event, id}'\n  fw watch c12f --until-complete --timeout 3600\n\nWith --json each event is a `watch.event` envelope on its own line, and a final `watch`\nenvelope says why it ended. The first events (`present`) are the transfers already there."
    )]
    Watch(WatchArgs),
    /// Choose the networks a transfer uses: mixed, i2p (only) or clearnet (only).
    #[command(
        after_help = "Examples:\n  fw network c12f i2p        # I2P peers and trackers only\n  fw network c12f clearnet   # no I2P peers\n  fw network c12f mixed      # both, as by default\n\nAn I2P only transfer is paused while I2P is off (fw i2p start), never run in the clear.\nNew transfers use the i2p.default_network setting unless fw download --network says."
    )]
    Network {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// mixed, i2p or clearnet.
        #[arg(value_parser = parse_network)]
        mode: crate::network::NetworkMode,
    },
    /// Move a transfer's files to another folder; it keeps going from there.
    #[command(
        after_help = "Examples:\n  fw move c12f --dir ~/Movies\n  fw move c12f --save-dir /Volumes/big/torrents --timeout 7200\n\nFiles already in the folder with the same names are never replaced: move them away\nfirst. The new folder is kept across restarts."
    )]
    Move {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// The folder to move into (created when missing).
        #[arg(long, short = 'd', visible_alias = "save-dir", value_name = "DIR")]
        dir: PathBuf,
        /// The most seconds to wait for the move (it goes on in the engine after that).
        #[arg(long, default_value_t = 3600, value_name = "SECONDS")]
        timeout: u64,
    },
    /// Stop a transfer and take it off the list (keeps its files unless asked).
    #[command(
        name = "rmtransfer",
        visible_aliases = ["remove", "rm"],
        after_help = "Examples:\n  fw rmtransfer c12f\n  fw rmtransfer c12f --delete-files\n  fw rmtransfer c12f --delete-files --delete-torrent   # leave nothing behind"
    )]
    Remove {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
        /// Also delete the downloaded files.
        #[arg(long)]
        delete_files: bool,
        /// Also delete the .torrent file it was added from or, for a magnet link or URL, the copy
        /// saved in Downloads/Torrents (only while that file is still this transfer's torrent).
        #[arg(long)]
        delete_torrent: bool,
    },
    /// Search for torrents and videos.
    #[command(
        after_help = "Examples:\n  fw search ubuntu 24.04\n  fw search --engine torrentscsv --limit 5 big buck bunny\n  fw search -e youtube sintel                # videos only (download with fw video)\n  fw --json search sintel | jq -r '.data.results[0].magnet'\n  fw settings set search.engines apibay,nyaa   # the engines asked by default\n  fw settings set search.web off              # no web search engines"
    )]
    Search(SearchArgs),
    /// Download one file over HTTP(S), resuming an interrupted one (not BitTorrent).
    #[command(
        visible_alias = "fetch",
        after_help = "Examples:\n  fw get https://example.com/files/ubuntu.iso\n  fw get https://example.com/dl?id=7 --name report.pdf --dir ~/Documents\n\nThe file goes to <name>.<code>.part first; run the same fw get again to resume it. If the link\nor the file on the server is another one, it starts over.\nFor .torrent URLs and magnets use fw download."
    )]
    Get {
        /// The http:// or https:// URL.
        url: String,
        /// Save in this folder (default: the `save_dir` setting).
        #[arg(long, short = 'd', visible_alias = "save-dir", value_name = "DIR")]
        dir: Option<PathBuf>,
        /// Save as this file name (default: the server's, or the URL's).
        #[arg(long, short = 'o', value_name = "NAME")]
        name: Option<String>,
        /// Replace a file of that name.
        #[arg(long)]
        overwrite: bool,
        /// Give up after this many seconds.
        #[arg(long, default_value_t = 3600)]
        timeout: u64,
    },
    /// Download the video (or audio) of a web page with Telluride.
    #[command(
        after_help = "Examples:\n  fw video https://example.com/watch?v=ID\n  fw video --audio https://example.com/song\n  fw video --info https://example.com/watch?v=ID"
    )]
    Video(VideoArgs),
    /// Create a .torrent (and a magnet link) from a file or a folder.
    #[command(
        after_help = "Examples:\n  fw create-torrent ./my-album\n  fw create-torrent movie.mp4 -o movie.torrent --tracker udp://tracker.example:1337/announce\n  fw create-torrent ./site --private --no-default-trackers --seed"
    )]
    CreateTorrent(CreateArgs),
    /// Show what a .torrent file holds.
    #[command(after_help = "Example:\n  fw torrent-info file.torrent")]
    TorrentInfo {
        /// The .torrent file.
        file: PathBuf,
    },
    /// Read and build magnet links.
    #[command(subcommand)]
    Magnet(MagnetCommand),
    /// Read and change settings (save folder, speed limits, ports, ...).
    #[command(subcommand)]
    Settings(SettingsCommand),
    /// Tell whether the traffic goes through a VPN.
    #[command(after_help = "Example:\n  fw vpn")]
    Vpn,
    /// Use I2P, with fw's own router or another one (i2pd, Java I2P).
    #[command(subcommand)]
    I2p(I2pCommand),
    /// The files you have: list by media type, search, open and delete them.
    #[command(subcommand)]
    Library(LibraryCommand),
    /// Show the engine's log (daemon.log): the last lines, matching ones, or as it grows.
    #[command(
        after_help = "Examples:\n  fw logs\n  fw logs -n 200 --grep vpn\n  fw logs --follow\n  fw logs --clear"
    )]
    Logs {
        /// How many lines.
        #[arg(long, short = 'n', default_value_t = 50)]
        lines: usize,
        /// Only lines containing this text (any case).
        #[arg(long, short = 'g', value_name = "TEXT")]
        grep: Option<String>,
        /// Keep printing new lines as the engine writes them (Ctrl-C to stop).
        #[arg(long, short = 'f', conflicts_with = "clear")]
        follow: bool,
        /// Empty the log.
        #[arg(long)]
        clear: bool,
    },
    /// Block address ranges: BitTorrent never talks to them.
    #[command(subcommand, name = "ipfilter")]
    IpFilter(IpFilterCommand),
    /// IceBridge, FrostWire's peer-to-peer service mesh.
    #[command(subcommand)]
    Icebridge(IcebridgeCommand),
    /// Print the offline Markdown guide for agents, including commands and options.
    #[command(after_help = "Examples:\n  fw skill\n  fw skill > SKILL.md\n  fw --json skill")]
    Skill,
    /// Check GitHub and install a newer stable fw release if available.
    #[command(
        visible_alias = "upgrade",
        after_help = "Examples:\n  fw update --check\n  fw update\n  fw upgrade"
    )]
    Update {
        /// Only compare versions. Skip download and installation.
        #[arg(long)]
        check: bool,
    },
    /// Print the JSON Schema of a command's --json output.
    #[command(
        after_help = "Examples:\n  fw schema            # every command\n  fw schema transfers"
    )]
    Schema {
        /// The command (`transfers`, `settings.get`, ...); every command when absent.
        command: Option<String>,
    },
    /// Print the licenses of the software inside fw.
    #[command(after_help = "Examples:\n  fw licenses | less\n  fw --json licenses")]
    Licenses,
    /// Print fw, libtorrent, Rust wrapper, DHT, IceBridge and I2P versions.
    Version,
    /// Run the engine (what `fw start` launches in the background).
    #[command(hide = true)]
    Daemon,
}

/// `fw download`.
#[derive(Debug, Args)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent command line switches"
)]
pub struct DownloadArgs {
    /// Upload threshold including uploads while downloading (5G, unlimited).
    #[arg(long,value_parser=parse_bytes,conflicts_with="no_seed")]
    pub seed_bytes: Option<u64>,
    /// List this eligible seed on IceBridge.
    #[arg(long, conflicts_with_all=["no_publish","no_seed"])]
    pub publish: bool,
    /// Exclude this seed from automatic IceBridge listings.
    #[arg(long)]
    pub no_publish: bool,
    /// Keep seeding past the ratio if fewer other seeds are known (0 disables).
    #[arg(long, conflicts_with = "no_seed")]
    pub keep_if_seeds_below: Option<u32>,
    /// A magnet link, an http(s) URL of a .torrent, a .torrent file, or a bare info hash
    /// (40 or 64 hex digits, or 32 base32 characters). A bare hash carries no trackers:
    /// its file list and peers come from the DHT, so rare torrents can take a while.
    pub source: String,
    /// Save into this folder instead of the `save_dir` setting.
    #[arg(long, short = 'd', visible_alias = "save-dir", value_name = "DIR")]
    pub dir: Option<PathBuf>,
    /// Connect to this peer right away (host:port); repeat for more.
    #[arg(long = "peer", value_name = "HOST:PORT")]
    pub peers: Vec<String>,
    /// Add it paused.
    #[arg(long, conflicts_with = "wait")]
    pub paused: bool,
    /// Wait until the download finishes, showing progress.
    #[arg(long, short = 'w')]
    pub wait: bool,
    /// With --wait: give up after this many seconds (exit status 9).
    #[arg(long, value_name = "SECONDS", requires = "wait")]
    pub timeout: Option<u64>,
    /// Download only the files matching this pattern (`*.mkv`, `Season 1/*`); repeat for more.
    /// For a magnet it applies when the file list arrives.
    #[arg(long, value_name = "PATTERN")]
    pub only: Vec<String>,
    /// Download pieces in order, to play the file while it downloads.
    #[arg(long)]
    pub sequential: bool,
    /// The networks it may use: mixed, i2p (only) or clearnet (only). Default: the
    /// `i2p.default_network` setting (mixed). I2P only requires a local torrent or magnet, not an HTTP URL.
    #[arg(long, value_parser = parse_network, value_name = "NETWORK")]
    pub network: Option<crate::network::NetworkMode>,
    /// Stop seeding at this share ratio, uploaded over wanted size (1.5, unlimited).
    /// Default: the `seed_ratio_limit` setting.
    #[arg(long, value_parser = parse_ratio_choice, value_name = "RATIO", conflicts_with = "no_seed")]
    pub seed_ratio: Option<crate::seeding::Choice<crate::seeding::Ratio>>,
    /// Stop after seeding this long (30m, 12h, 7d, unlimited). Default: the
    /// `seed_time_limit` setting.
    #[arg(long, value_parser = parse_time_choice, value_name = "TIME", conflicts_with = "no_seed")]
    pub seed_time: Option<crate::seeding::Choice<u64>>,
    /// Do not seed: stop as soon as the download is complete. Pieces are still uploaded to
    /// peers while it downloads, as BitTorrent does.
    #[arg(long)]
    pub no_seed: bool,
}

/// `fw watch`.
#[derive(Debug, Args)]
pub struct WatchArgs {
    /// Only this transfer (an id, or a unique prefix of 4+ characters).
    pub id: Option<String>,
    /// Stop after this many seconds.
    #[arg(long, value_name = "SECONDS")]
    pub timeout: Option<u64>,
    /// Stop once the transfer finishes or its state is error (needs an id).
    #[arg(long, requires = "id")]
    pub until_complete: bool,
    /// Wait until paused, stopped, removed or failed.
    #[arg(long, requires="id", conflicts_with_all=["until_complete","until_ratio"])]
    pub until_stopped: bool,
    /// Observe a positive ratio target without changing the transfer.
    #[arg(long, requires="id", conflicts_with="until_complete", value_parser=parse_target)]
    pub until_ratio: Option<crate::seeding::Ratio>,
    /// Include seeding lifecycle events.
    #[arg(long)]
    pub seeding_events: bool,
    /// Seconds between looks at the engine.
    #[arg(long, default_value_t = 1.0, value_name = "SECONDS", value_parser = parse_interval)]
    pub interval: f64,
}

fn parse_target(text: &str) -> Result<crate::seeding::Ratio, String> {
    let r = crate::units::parse_ratio(text).map_err(|e| e.message)?;
    if r.milli() == 0 {
        return Err("choose a positive ratio".into());
    }
    Ok(r)
}

fn parse_interval(text: &str) -> Result<f64, String> {
    match text.trim().parse::<f64>() {
        Ok(v) if (0.1..=3600.0).contains(&v) => Ok(v),
        _ => Err(format!(
            "`{text}` is not a number of seconds from 0.1 to 3600"
        )),
    }
}

fn parse_priority(text: &str) -> Result<crate::files::Priority, String> {
    crate::files::Priority::from_name(text)
        .ok_or_else(|| format!("`{text}` is not a priority (skip, low, normal or high)"))
}

fn parse_bytes(text: &str) -> Result<u64, String> {
    crate::settings::parse_budget(text).map_err(|e| e.message)
}

fn parse_rate(text: &str) -> Result<u64, String> {
    crate::units::parse_size(text).map_err(|e| e.message)
}

fn parse_ratio_choice(text: &str) -> Result<crate::seeding::Choice<crate::seeding::Ratio>, String> {
    use crate::seeding::Choice;
    if text.trim().eq_ignore_ascii_case("default") {
        return Ok(Choice::Default);
    }
    crate::units::parse_ratio(text)
        .map(Choice::Set)
        .map_err(|e| e.message)
}

fn parse_time_choice(text: &str) -> Result<crate::seeding::Choice<u64>, String> {
    use crate::seeding::Choice;
    if text.trim().eq_ignore_ascii_case("default") {
        return Ok(Choice::Default);
    }
    crate::units::parse_duration(text)
        .map(Choice::Set)
        .map_err(|e| e.message)
}

fn parse_network(text: &str) -> Result<crate::network::NetworkMode, String> {
    crate::network::NetworkMode::parse(text).map_err(|e| e.message)
}

fn parse_on_off(text: &str) -> Result<bool, String> {
    crate::units::parse_bool(text).map_err(|e| e.message)
}

/// `fw search`.
#[derive(Debug, Args)]
pub struct SearchArgs {
    /// What to search for.
    #[arg(required = true, num_args = 1..)]
    pub query: Vec<String>,
    /// Use only these engines (comma separated): apibay, torrentscsv, knaben, nyaa, archive,
    /// bitsearch, therarbg, torrentdownload, yts, linuxtracker, youtube, icebridge. Without it, the `search.engines` setting decides (all of them by default),
    /// and `fw settings set search.web off` turns web search off.
    #[arg(long, short = 'e', value_delimiter = ',', value_name = "NAMES")]
    pub engine: Vec<String>,
    /// The most results to show of each kind (torrents, then videos).
    #[arg(long, short = 'n', default_value_t = 20)]
    pub limit: usize,
    /// Seconds to wait for each engine.
    #[arg(long, default_value_t = 15, value_name = "SECONDS")]
    pub timeout: u64,
}

/// `fw video`.
#[derive(Debug, Args)]
pub struct VideoArgs {
    /// The page URL.
    pub url: String,
    /// Save only the best audio (as it is, never transcoded).
    #[arg(long, short = 'a')]
    pub audio: bool,
    /// Only show what is on the page; download nothing.
    #[arg(long, short = 'i', conflicts_with = "audio")]
    pub info: bool,
    /// Save into this folder instead of the `save_dir` setting.
    #[arg(long, short = 'd', visible_alias = "save-dir", value_name = "DIR")]
    pub dir: Option<PathBuf>,
}

/// `fw create-torrent`.
#[derive(Debug, Args)]
#[expect(
    clippy::struct_excessive_bools,
    reason = "independent command-line flags"
)]
pub struct CreateArgs {
    /// The file or folder to share.
    pub path: PathBuf,
    /// Where to write the .torrent (default: ~/Downloads/Torrents/NAME.torrent).
    #[arg(long, short = 'o', value_name = "FILE")]
    pub output: Option<PathBuf>,
    /// A tracker URL; repeat for more (added before FrostWire's default trackers).
    #[arg(long = "tracker", short = 't', value_name = "URL")]
    pub trackers: Vec<String>,
    /// Do not add FrostWire's default trackers.
    #[arg(long)]
    pub no_default_trackers: bool,
    /// A web seed URL (BEP 19); repeat for more.
    #[arg(long = "web-seed", value_name = "URL")]
    pub web_seeds: Vec<String>,
    /// A comment.
    #[arg(long)]
    pub comment: Option<String>,
    /// A private torrent (no DHT, PEX or LSD; no default trackers).
    #[arg(long)]
    pub private: bool,
    /// Piece size in bytes (a power of two, 16384 or more); libtorrent chooses by default.
    #[arg(long, value_name = "BYTES")]
    pub piece_size: Option<u32>,
    /// Only v1 (SHA-1) metadata, for old clients.
    #[arg(long, conflicts_with = "v2_only")]
    pub v1_only: bool,
    /// Only v2 (BEP 52) metadata.
    #[arg(long)]
    pub v2_only: bool,
    /// Start seeding it right away (needs the engine).
    #[arg(long)]
    pub seed: bool,
}

/// `fw magnet ...`.
#[derive(Debug, Subcommand)]
pub enum MagnetCommand {
    /// Show what a magnet link holds.
    #[command(after_help = "Example:\n  fw magnet parse 'magnet:?xt=urn:btih:...&dn=name'")]
    Parse {
        /// The magnet link.
        uri: String,
    },
    /// Build a magnet link from an info hash.
    #[command(
        after_help = "Example:\n  fw magnet make c12fe1c06bba254a9dc9f519b335aa7c1367a88a --name 'My file' --default-trackers"
    )]
    Make {
        /// The info hash (40 or 64 hex digits, or 32 base32 characters).
        hash: String,
        /// The display name.
        #[arg(long)]
        name: Option<String>,
        /// A tracker URL; repeat for more.
        #[arg(long = "tracker", short = 't', value_name = "URL")]
        trackers: Vec<String>,
        /// Add FrostWire's default trackers.
        #[arg(long)]
        default_trackers: bool,
    },
    /// Print the magnet link of a transfer.
    #[command(after_help = "Example:\n  fw magnet of c12f")]
    Of {
        /// The transfer id, or a unique prefix of 4+ characters.
        id: String,
    },
}

/// `fw settings ...`.
#[derive(Debug, Subcommand)]
pub enum SettingsCommand {
    /// List every setting with its value.
    #[command(visible_alias = "ls")]
    List,
    /// Show one setting.
    #[command(after_help = "Example:\n  fw settings get save_dir")]
    Get {
        /// The setting (see `fw settings list`).
        key: String,
    },
    /// Change a setting (applied to the running engine at once).
    #[command(
        after_help = "Examples:\n  fw settings set save_dir ~/Downloads/FrostWire\n  fw settings set download_limit 2M\n  fw settings set upload_limit unlimited\n  fw settings set listen_port 6881\n  fw settings set vpn_required on"
    )]
    Set {
        /// The setting (see `fw settings list`).
        key: String,
        /// The new value.
        value: String,
    },
    /// Put a setting (or every setting) back to its default.
    #[command(
        after_help = "Examples:\n  fw settings reset download_limit\n  fw settings reset --all"
    )]
    Reset {
        /// The setting.
        #[arg(required_unless_present = "all")]
        key: Option<String>,
        /// Reset every setting.
        #[arg(long, conflicts_with = "key")]
        all: bool,
    },
    /// Print where the settings file is.
    Path,
}

/// `fw library ...`.
#[derive(Debug, Subcommand)]
pub enum LibraryCommand {
    /// List the files in the save folder (or --dir).
    #[command(
        after_help = "Examples:\n  fw library list\n  fw library list --type video --sort size -n 10\n  fw --json library list --type audio | jq -r '.data.files[].path'"
    )]
    List(LibraryListArgs),
    /// Find files whose path has every word (local search).
    #[command(
        after_help = "Examples:\n  fw library search big buck bunny\n  fw library search --type audio live"
    )]
    Search {
        /// The words.
        #[arg(required = true)]
        words: Vec<String>,
        /// The listing options.
        #[command(flatten)]
        list: LibraryListArgs,
    },
    /// Open a song, video, picture, document or torrent with its usual program (`FW_OPENER` when
    /// set). Programs, web pages, archives and files of unknown types are refused.
    #[command(after_help = "Example:\n  fw library open ~/Downloads/FrostWire/album/one.mp3")]
    Open {
        /// The file.
        path: PathBuf,
    },
    /// Delete files from the library (only regular files inside it).
    #[command(after_help = "Example:\n  fw library delete ~/Downloads/FrostWire/old.iso")]
    Delete {
        /// The files.
        #[arg(required = true)]
        paths: Vec<PathBuf>,
        /// The library folder (default: the `save_dir` setting).
        #[arg(long, short = 'd', value_name = "DIR")]
        dir: Option<PathBuf>,
    },
}

/// What `fw library list` and `search` show.
#[derive(Debug, Args)]
pub struct LibraryListArgs {
    /// Only this media type: audio, video, images, documents, programs, torrents, other.
    #[arg(long, short = 't', value_parser = parse_kind, value_name = "TYPE")]
    pub r#type: Option<crate::library::MediaKind>,
    /// Order: name, size (biggest first) or date (newest first).
    #[arg(long, short = 's', value_enum, default_value_t = crate::library::SortBy::Name)]
    pub sort: crate::library::SortBy,
    /// Show at most this many files.
    #[arg(long, short = 'n', default_value_t = 100)]
    pub limit: usize,
    /// Skip this many first.
    #[arg(long, default_value_t = 0)]
    pub offset: usize,
    /// The library folder (default: the `save_dir` setting).
    #[arg(long, short = 'd', value_name = "DIR")]
    pub dir: Option<PathBuf>,
}

fn parse_kind(text: &str) -> Result<crate::library::MediaKind, String> {
    crate::library::MediaKind::parse(text).ok_or_else(|| {
        format!("`{text}` is not a media type: audio, video, images, documents, programs, torrents or other")
    })
}

/// `fw ipfilter ...`.
#[derive(Debug, Subcommand)]
pub enum IpFilterCommand {
    /// Show the blocked ranges.
    #[command(
        after_help = "Examples:\n  fw ipfilter list\n  fw --json ipfilter list --limit 0 | jq .data.total"
    )]
    List {
        /// Show at most this many ranges (0: only the count).
        #[arg(long, short = 'n', default_value_t = 100)]
        limit: usize,
    },
    /// Block ranges: first-last, a CIDR block or one address.
    #[command(
        after_help = "Examples:\n  fw ipfilter add 1.2.3.4\n  fw ipfilter add 10.0.0.0/8 192.168.1.10-192.168.1.20 --description 'lab'\n  fw ipfilter add 2001:db8::/32"
    )]
    Add {
        /// The ranges.
        #[arg(required = true)]
        ranges: Vec<String>,
        /// What they are.
        #[arg(long, short = 'm', default_value = "")]
        description: String,
    },
    /// Read a block list (eMule .dat, P2P, CIDR; gzip too) from a file or an http(s) URL.
    #[command(
        after_help = "Examples:\n  fw ipfilter import ~/Downloads/level1.dat\n  fw ipfilter import https://example.com/blocklist.p2p.gz --replace"
    )]
    Import {
        /// The file or URL.
        source: String,
        /// Replace the ranges kept now instead of adding to them.
        #[arg(long)]
        replace: bool,
    },
    /// Remove every blocked range.
    #[command(after_help = "Example:\n  fw ipfilter clear")]
    Clear,
    /// Tell whether an address is blocked, and by which range.
    #[command(after_help = "Example:\n  fw ipfilter check 1.2.3.4")]
    Check {
        /// The address.
        address: String,
    },
}

/// `fw i2p ...`.
#[derive(Debug, Subcommand)]
pub enum I2pCommand {
    /// Show whether I2P is on and whether the router answers.
    Status,
    /// Use I2P for BitTorrent, with fw's own router (experimental) or one you already run.
    #[command(
        after_help = "Examples:\n  fw i2p start              # fw's own router, inside the engine\n  fw i2p start --external   # i2pd or Java I2P on this computer, with SAM on\n  fw i2p start --host 127.0.0.1 --port 7656\n\nfw remembers the router you chose. Its own router needs a minute or more the first time:\nfw i2p status shows when it is ready. Nobody has reviewed it for anonymity yet: do not rely\non it where that matters."
    )]
    Start {
        /// Use fw's own router (the default until you choose another).
        #[arg(long, conflicts_with_all = ["external", "host", "port", "force"])]
        builtin: bool,
        /// Use a router that already runs, at i2p.host and i2p.port.
        #[arg(long)]
        external: bool,
        /// The external router's SAM bridge host (saved as i2p.host; implies --external).
        #[arg(long)]
        host: Option<String>,
        /// The external router's SAM bridge port (saved as i2p.port; implies --external).
        #[arg(long)]
        port: Option<u16>,
        /// Turn I2P on even when the external router does not answer yet.
        #[arg(long)]
        force: bool,
    },
    /// Stop using I2P.
    Stop,
}

/// `fw icebridge ...`.
#[derive(Debug, Subcommand)]
pub enum IcebridgeCommand {
    /// Run the node, with these options (it already runs by default).
    Start {
        /// Bind only to loopback and skip public discovery.
        #[arg(long)]
        local: bool,
        /// Bootstrap a private loopback DHT instead of supplying IceBridge peers.
        #[arg(long, requires = "local")]
        bootstrap: Option<std::net::SocketAddr>,
        /// UDP listening port, random when zero.
        #[arg(long, default_value_t = 0)]
        port: u16,
        /// Explicit IceBridge peer (IPv4:port). Repeatable.
        #[arg(long)]
        peer: Vec<std::net::SocketAddr>,
    },
    /// Turn the node off, also after restarts, and clear its published index.
    Stop,
    /// Show port, peer count and explicitly shared hashes.
    Status,
    /// Publish a public torrent's name, size and hash to IceBridge search.
    Share {
        /// Local .torrent path, v1 or hybrid. Seed the files separately.
        file: PathBuf,
    },
    /// Withdraw a previously shared torrent.
    Unshare {
        /// Full v1 info hash.
        hash: String,
    },
    /// Show (or create) this machine's IceBridge identity.
    #[command(
        after_help = "Examples:\n  fw icebridge identity\n  fw icebridge identity --create\n  fw icebridge identity --file ~/.frostwire5/libtorrent/identity.dat"
    )]
    Identity {
        /// Mine and save a new identity when there is none.
        #[arg(long)]
        create: bool,
        /// Read this identity file instead of the one in the FrostWire home.
        #[arg(long, value_name = "FILE")]
        file: Option<PathBuf>,
        /// Proof-of-work bits for --create (FrostWire requires 20).
        #[arg(long, default_value_t = crate::icebridge::POW_BITS, hide = true)]
        bits: u32,
    },
}
