// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! # FrostWire for the command line (`fw`)
//!
//! A headless FrostWire built for people and for AI agents: torrent search, BitTorrent
//! downloads (magnet links, `.torrent` files and URLs), transfer management, torrent creation,
//! video and audio downloads from web pages, VPN detection and I2P, installed as the `fw`
//! command (`cargo install frostwire`).
//!
//! ## How it fits together
//!
//! ```text
//!  fw download/transfers/pause/...  --(one JSON line, 127.0.0.1, secret token)-->  fw daemon
//!                                                                                    |
//!  fw search, video, create-torrent, magnet, vpn, settings   (run in the command)    | Engine
//!                                                                                    v
//!                                                             libtorrent session (rlibtorrent)
//! ```
//!
//! * [`daemon`] / [`engine`]: the background process `fw start` launches; it owns the
//!   libtorrent session, so transfers keep going between commands and across restarts.
//! * [`client`] / [`protocol`]: how commands reach it.
//! * [`app`]: every command; [`cli`]: the command line; [`output`]: JSON envelopes and colors.
//! * [`search`], [`video`] (Telluride), [`create`], [`magnet`], [`input`], [`vpn`], [`mod@i2p`],
//!   [`router`] (the built-in I2P router), [`network`], [`ipfilter`], [`icebridge`], [`settings`]: the features, usable as a library too.
//!
//! Crashes and freezes are reported anonymously unless turned off: [`reports`].
//!
//! ## For agents
//!
//! Run `fw skill` for the offline guide and command reference for this build.
//! Every command takes `--json` and prints one document: `{"schema_version":1,"ok":true,
//! "command":"...","data":{...}}` or `{"ok":false,...,"error":{"code":"...","message":"...",
//! "hint":"..."}}` with a nonzero exit status per [`error::ErrorCode`]. `fw schema` prints
//! the JSON Schema of each command.
//!
//! ```
//! use frostwire::magnet::Magnet;
//! let m = Magnet::parse("magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Sintel").unwrap();
//! assert_eq!(m.name.as_deref(), Some("Sintel"));
//! ```

pub mod app;
pub mod cli;
pub mod client;
pub mod create;
pub mod daemon;
#[cfg(windows)]
mod detach;
pub mod engine;
pub mod error;
pub mod fetch;
pub mod files;
mod home_lock;
pub mod i2p;
pub mod i2p_tracker;
pub mod icebridge;
pub mod input;
pub mod ipfilter;
pub mod library;
mod licenses;
pub mod logs;
pub mod magnet;
mod mesh;
pub mod network;
pub mod output;
pub mod paths;
pub mod peers;
pub mod protocol;
pub mod reports;
pub mod router;
pub mod schema;
pub mod search;
pub mod seeding;
pub mod settings;
pub mod setup;
mod skill;
pub mod transfer;
pub mod units;
pub mod update;
pub mod video;
pub mod vpn;
pub mod watch;

use clap::Parser;
use std::io::Write;

fn wants_json(args: &[std::ffi::OsString]) -> bool {
    args.iter().any(|a| a == "--json")
        || std::env::var("FW_JSON").is_ok_and(|v| {
            matches!(
                v.trim().to_ascii_lowercase().as_str(),
                "1" | "true" | "yes" | "y" | "on"
            )
        })
}

/// Runs `fw` with these arguments and returns the process exit status: parses, runs the
/// command, prints the JSON document or the human text.
///
/// ```
/// let code = frostwire::main_with_args(["fw", "--json", "magnet", "parse", "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a"]);
/// assert_eq!(code, 0);
/// ```
pub fn main_with_args<I, T>(args: I) -> u8
where
    I: IntoIterator<Item = T>,
    T: Into<std::ffi::OsString> + Clone,
{
    let args: Vec<std::ffi::OsString> = args.into_iter().map(Into::into).collect();
    let json_requested = wants_json(&args);
    if args.len() == 1
        && !json_requested
        && let Some(code) = setup::welcome()
    {
        early_notice(&args, json_requested);
        return code;
    }
    let cli = match cli::Cli::try_parse_from(&args) {
        Ok(cli) => cli,
        Err(e) => {
            use clap::error::ErrorKind;
            if matches!(
                e.kind(),
                ErrorKind::DisplayHelp
                    | ErrorKind::DisplayVersion
                    | ErrorKind::DisplayHelpOnMissingArgumentOrSubcommand
            ) && !(json_requested
                && e.kind() == ErrorKind::DisplayHelpOnMissingArgumentOrSubcommand)
            {
                let _ = e.print();
                early_notice(&args, json_requested);
                return if e.kind() == ErrorKind::DisplayHelpOnMissingArgumentOrSubcommand {
                    2
                } else {
                    0
                };
            }
            if json_requested {
                let err = error::FwError::new(error::ErrorCode::Usage, e.kind().to_string())
                    .with_hint(first_line(&e.to_string()));
                print_json(&output::failure_json("fw", &err));
            } else {
                let style = output::Style::for_stream(output::ColorChoice::Auto, true);
                let text = e.to_string();
                let _ = writeln!(
                    output::Terminal::new(std::io::stderr()),
                    "{}{}",
                    style.red("error:"),
                    text.trim_end().trim_start_matches("error:")
                );
            }
            early_notice(&args, json_requested);
            return error::ErrorCode::Usage.exit_code();
        }
    };
    let name = app::command_name(&cli.command);
    let outcome = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| app::run(&cli)))
        .map_or_else(
            |_| {
                let hint =
                    "please tell us what you did at https://github.com/frostwire/frostwire/issues";
                Err(error::FwError::internal("fw crashed (a bug)").with_hint(
                    reports::finish(true)
                        .map_or_else(|| hint.to_string(), |note| format!("{note}\n{hint}")),
                ))
            },
            |outcome| {
                // A thread of the command may have crashed without ending it.
                let _ = reports::finish(false);
                outcome
            },
        );
    let code = match outcome {
        Ok(done) => {
            if cli.json {
                print_json(&output::success_json(done.command, done.data));
            } else if !done.human.is_empty() {
                let mut out = output::Terminal::new(std::io::stdout().lock());
                let _ = writeln!(out, "{}", done.human);
            }
            0
        }
        Err(err) => {
            if cli.json {
                print_json(&output::failure_json(name, &err));
            } else {
                let style = output::Style::for_stream(cli.color, true);
                let mut e = output::Terminal::new(std::io::stderr().lock());
                let _ = writeln!(
                    e,
                    "{} {}",
                    style.red("error:"),
                    output::single_line(&err.message)
                );
                if let Some(h) = &err.hint {
                    let _ = writeln!(e, "{} {h}", style.dim("hint:"));
                }
            }
            err.code.exit_code()
        }
    };
    print_notice(app::update_reminder(&cli));
    code
}

fn print_notice(notice: Option<String>) {
    if let Some(text) = notice {
        let _ = std::io::stdout().flush();
        let _ = writeln!(output::Terminal::new(std::io::stderr()), "\n{text}");
    }
}

// Clap returns help and version before constructing Cli, including for subcommands.
fn early_notice(args: &[std::ffi::OsString], json: bool) {
    if json {
        return;
    }
    let mut home = None;
    let mut color = output::ColorChoice::Auto;
    let mut iter = args.iter().skip(1);
    while let Some(arg) = iter.next() {
        let text = arg.to_str().unwrap_or_default();
        match text {
            "--" => break,
            "--home" => home = iter.next().map(std::path::Path::new),
            "--color" => {
                if let Some(value) = iter.next().and_then(|s| s.to_str()) {
                    color = clap::ValueEnum::from_str(value, false).unwrap_or_default();
                }
            }
            _ => {
                if let Some(path) = text.strip_prefix("--home=") {
                    home = Some(std::path::Path::new(path));
                } else if let Some(value) = text.strip_prefix("--color=") {
                    color = clap::ValueEnum::from_str(value, false).unwrap_or_default();
                }
            }
        }
    }
    print_notice(app::terminal_notice(home, color));
}

fn first_line(text: &str) -> String {
    text.lines()
        .map(str::trim)
        .find(|l| !l.is_empty())
        .unwrap_or_default()
        .trim_start_matches("error: ")
        .to_string()
}

fn print_json(value: &serde_json::Value) {
    let mut out = std::io::stdout().lock();
    let _ = writeln!(out, "{}", output::json_line(value));
}
