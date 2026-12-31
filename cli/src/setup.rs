// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! First-run sharing choices. No engine or network is needed.

use crate::error::{ErrorCode, FwError, Result};
use crate::output::Style;
use crate::paths::Home;
use crate::seeding::Ratio;
use crate::settings::Settings;
use std::io::{self, BufRead, IsTerminal, Write};

pub(crate) fn fresh(home: &Home) -> bool {
    !home.settings_file().exists()
        && !home.lock_file().exists()
        && !home.log_file().exists()
        && !home.daemon_file().exists()
        && (!home.identity_file().exists() || crate::icebridge::recorded_file(home).exists())
        && !home.transfers_dir().exists()
}

pub(crate) fn current(home: &Home) -> Result<Settings> {
    if fresh(home) {
        Ok(unattended())
    } else {
        Settings::load(home)
    }
}

pub(crate) fn unattended() -> Settings {
    let mut settings = Settings {
        seed_ratio_limit: Ratio::from_milli(1000),
        seed_time_limit: 86400,
        ..Settings::default()
    };
    settings.icebridge.share_seeding = Some(false);
    settings
}

pub(crate) fn interactive(home: &Home, style: Style) -> Result<bool> {
    if !io::stdin().is_terminal() || !io::stdout().is_terminal() || !io::stderr().is_terminal() {
        return Ok(false);
    }
    configure(home, io::stdin().lock(), io::stderr().lock(), style)
}

fn ask(
    input: &mut impl BufRead,
    out: &mut impl Write,
    prompt: &str,
    choices: &[&str],
) -> io::Result<usize> {
    loop {
        write!(out, "  {prompt} ")?;
        out.flush()?;
        let mut line = String::new();
        if input.read_line(&mut line)? == 0 || matches!(line.trim(), "q" | "Q") {
            return Err(io::Error::new(
                io::ErrorKind::Interrupted,
                "setup cancelled",
            ));
        }
        let answer = line.trim();
        if answer.is_empty() {
            return Ok(0);
        }
        if let Some(index) = choices
            .iter()
            .position(|s| s.split('|').any(|v| answer.eq_ignore_ascii_case(v)))
        {
            return Ok(index);
        }
        writeln!(
            out,
            "  Please choose one of the options shown, or q to quit."
        )?;
    }
}

fn dialog(input: &mut impl BufRead, out: &mut impl Write, style: Style) -> io::Result<Settings> {
    writeln!(
        out,
        "\n  {}   {}\n  {}",
        style.cyan("FrostWire  /  CLI"),
        style.bold("Welcome"),
        style.dim("Choose how you share. Press Enter for [defaults] or q to quit.")
    )?;
    loop {
        writeln!(
            out,
            "\n  {}  {}",
            style.cyan("1 / 2"),
            style.bold("Keep sharing after a download finishes?")
        )?;
        writeln!(
            out,
            "  Seeding helps others download. While downloading, you may\n  upload pieces even if you stop at completion.\n"
        )?;
        writeln!(
            out,
            "  [1]  Stop at completion and keep the files\n   2   Seed to ratio 1.0 or for 24 hours, whichever comes first\n   3   Seed until you pause or remove the transfer"
        )?;
        let seed = ask(input, out, "Choose [1], 2 or 3 ›", &["1", "2", "3"])?;
        writeln!(
            out,
            "\n  {}  {}",
            style.cyan("2 / 2"),
            style.bold("List your public seeds on IceBridge?")
        )?;
        writeln!(
            out,
            "  Peers can browse names, sizes, file counts and hashes.\n  This includes torrents you choose to seed later. Private,\n  paused and I2P-only transfers stay unlisted.\n\n  Search works either way. An active IceBridge node shares\n  your IP and UDP port and forwards other peers' searches."
        )?;
        let list = ask(
            input,
            out,
            "List automatically? y / [N] ›",
            &["n|no", "y|yes"],
        )? == 1;
        let mut settings = Settings {
            seeding: seed != 0,
            ..Settings::default()
        };
        settings.icebridge.share_seeding = Some(list);
        let label = match seed {
            0 => "Stop at completion",
            1 => {
                settings.seed_ratio_limit = Ratio::from_milli(1000);
                settings.seed_time_limit = 86_400;
                "Ratio 1.0 or 24 hours"
            }
            _ => "Unlimited",
        };
        writeln!(
            out,
            "\n  {}\n  Seeding             {}\n  Automatic listings  {}\n",
            style.bold("Your choices"),
            style.cyan(label),
            style.cyan(if list { "On" } else { "Off" })
        )?;
        if ask(input, out, "[S]ave or [e]dit? ›", &["s|save", "e|edit"])? == 0 {
            return Ok(settings);
        }
    }
}

/// Ask both questions and save once, only in a new home. Returns whether choices were saved.
///
/// # Errors
/// Returns an error on cancellation, a concurrent configuration change or I/O failure.
///
/// ```
/// use frostwire::{output::Style, paths::Home, setup::configure};
/// let dir = tempfile::tempdir().unwrap();
/// let home = Home::at(dir.path());
/// assert!(configure(&home, &b"2\nn\ns\n"[..], Vec::new(), Style { color: false }).unwrap());
/// ```
pub fn configure(
    home: &Home,
    mut input: impl BufRead,
    mut out: impl Write,
    style: Style,
) -> Result<bool> {
    if !fresh(home) {
        return Ok(false);
    }
    let settings =
        dialog(&mut input, &mut out, style).map_err(|e| FwError::io("setting up sharing", &e))?;
    if !fresh(home) {
        return Err(FwError::new(
            ErrorCode::Conflict,
            "FrostWire settings changed during setup. Nothing was overwritten.",
        ));
    }
    save_new(home, &settings)?;
    writeln!(
        out,
        "\n  {}  Change these anytime with fw settings.\n",
        style.green("Saved.")
    )
    .map_err(|e| FwError::io("showing the setup result", &e))?;
    Ok(true)
}

// Publish a complete file without replacing a concurrent settings change.
pub(crate) fn save_new(home: &Home, settings: &Settings) -> Result<()> {
    home.ensure()?;
    let path = home.root().join(format!(".setup-{}", std::process::id()));
    let bytes = serde_json::to_vec_pretty(settings)?;
    crate::paths::write_atomic(&path, &bytes, true)?;
    let saved = std::fs::hard_link(&path, home.settings_file());
    let _ = std::fs::remove_file(path);
    saved.map_err(|e| FwError::io("saving first-run settings", &e))?;
    crate::paths::sync_parent(home.root());
    Ok(())
}

pub(crate) fn welcome() -> Option<u8> {
    let style = Style::for_stream(crate::output::ColorChoice::Auto, true);
    match Home::resolve(None).and_then(|home| interactive(&home, style)) {
        Ok(true) => {
            eprintln!("  Run fw start to start the engine, or fw --help for commands.");
            Some(0)
        }
        Err(e) => {
            eprintln!("{e}");
            Some(e.code.exit_code())
        }
        Ok(false) => None,
    }
}
