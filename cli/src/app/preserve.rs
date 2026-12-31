// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Download with sharing disabled at completion, then opt in to bounded preservation.
//! If the command goes away during download or hashing, nothing enables seeding.

use super::{
    Done, DownloadReport, add_source, describe, done, may_fetch_torrent, unix_now, wait_for,
};
use crate::client;
use crate::engine::AddResult;
use crate::error::{ErrorCode, FwError, Result};
use crate::files::FilesReport;
use crate::input::{DownloadSource, classify};
use crate::network::NetworkMode;
use crate::output::Style;
use crate::paths::Home;
use crate::protocol::{AddSource, Request};
use crate::seeding::{Choice, Ratio, SeedOptions, StopReason};
use crate::transfer::{Transfer, TransferState};
use crate::units::format_bytes;
use sha2::{Digest, Sha256};
use std::io::{BufRead, BufReader};
use std::num::NonZeroU64;
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

/// A preservation request always has both a byte budget and a wall-clock deadline.
#[derive(Debug, clap::Args)]
pub struct PreserveArgs {
    /// A new magnet link, info hash, .torrent file or .torrent URL.
    source: String,
    /// Seed when fewer than this many other seeds are known.
    #[arg(long, value_parser = clap::value_parser!(u32).range(1..))]
    min_seeds: u32,
    /// Upload budget including pieces sent while downloading (for example 100G).
    #[arg(long, value_parser = upload_budget)]
    max_upload: NonZeroU64,
    /// Time from completion and optional verification, including pauses (for example 30d).
    #[arg(long, value_parser = duration)]
    duration: NonZeroU64,
    /// Check this publisher SHA-256 before seeding. Requires a single-file torrent.
    #[arg(long, value_parser = checksum, value_name = "HASH")]
    sha256: Option<String>,
    /// Also list this seed on IceBridge if public and eligible. Off by default.
    #[arg(long)]
    publish: bool,
    /// Where to save the download.
    #[arg(long, short = 'd', value_name = "DIR")]
    dir: Option<PathBuf>,
    /// Connect directly to a peer. Repeat for more.
    #[arg(long = "peer", value_name = "HOST:PORT")]
    peers: Vec<String>,
    /// Networks to use (mixed, i2p or clearnet).
    #[arg(long, value_parser = NetworkMode::parse)]
    network: Option<NetworkMode>,
    /// Limit the download wait. On timeout the download continues without seeding at completion.
    #[arg(long, value_name = "SECONDS")]
    timeout: Option<u64>,
}

fn upload_budget(value: &str) -> Result<NonZeroU64> {
    NonZeroU64::new(crate::settings::parse_budget(value)?)
        .ok_or_else(|| FwError::invalid("set a positive upload budget, for example 100G"))
}

fn duration(value: &str) -> Result<NonZeroU64> {
    NonZeroU64::new(crate::units::parse_duration(value)?)
        .filter(|seconds| unix_now().checked_add(seconds.get()).is_some())
        .ok_or_else(|| FwError::invalid("set a positive preservation duration, for example 30d"))
}

fn checksum(value: &str) -> Result<String> {
    crate::magnet::parse_info_hash(value)
        .filter(|s| s.len() == 64)
        .ok_or_else(|| FwError::invalid("a SHA-256 checksum has 64 hexadecimal digits"))
}

fn download(home: &Home, a: &PreserveArgs) -> Result<String> {
    let source = classify(&a.source)?;
    for peer in &a.peers {
        crate::input::parse_peer(peer)?;
    }
    client::daemon_info(home)?;
    if matches!(source, DownloadSource::Url(_)) {
        may_fetch_torrent(home, a.network)?;
    }
    let add = add_source(home, &source)?;
    let result: Result<AddResult> = client::request_as(
        home,
        &Request::Add {
            source: add.clone(),
            save_dir: a.dir.clone().map(crate::settings::absolute),
            peers: a.peers.clone(),
            paused: false,
            only: Vec::new(),
            sequential: false,
            network: a.network,
            seeding: SeedOptions {
                new_only: true,
                no_seed: Some(true),
                publish: Some(false),
                ..SeedOptions::default()
            },
            published: false,
        },
    );
    if let (DownloadSource::Url(_), AddSource::TorrentFile(fetched)) = (&source, &add)
        && !matches!(&result, Err(e) if e.code == ErrorCode::Timeout)
    {
        let _ = std::fs::remove_file(fetched);
    }
    let result = result?;
    if !result.added {
        return Err(FwError::new(
            ErrorCode::Conflict,
            "this transfer already exists",
        ));
    }
    Ok(result.transfer.id)
}

fn verify(home: &Home, t: &Transfer, expected: &str) -> Result<()> {
    let list: FilesReport = client::request_as(home, &Request::Files { id: t.id.clone() })?;
    let [file] = list.files.as_slice() else {
        return Err(FwError::invalid(
            "SHA-256 verification requires exactly one file",
        ));
    };
    let root = Path::new(&t.save_path);
    let path = crate::library::inside(root, &root.join(&file.path))?;
    let read_error = |e| FwError::io("reading the file for SHA-256 verification", &e);
    let input = std::fs::File::open(path).map_err(read_error)?;
    if input.metadata().map_err(read_error)?.len() != file.size_bytes {
        return Err(FwError::invalid(
            "the file size changed before SHA-256 verification",
        ));
    }
    let mut reader = BufReader::with_capacity(256 * 1024, input);
    let mut hash = Sha256::new();
    loop {
        let bytes = reader.fill_buf().map_err(read_error)?;
        if bytes.is_empty() {
            break;
        }
        hash.update(bytes);
        let n = bytes.len();
        reader.consume(n);
    }
    if crate::magnet::hex(&hash.finalize()) != expected {
        return Err(
            FwError::invalid("SHA-256 does not match the publisher checksum").with_hint(
                "The transfer stays paused. Check the publisher and the file before sharing it.",
            ),
        );
    }
    Ok(())
}

// The disk flush may finish before the engine processes its completion alert.
fn wait_for_pause(home: &Home, mut t: Transfer) -> Result<Transfer> {
    let start = Instant::now();
    while t.state != TransferState::Paused || t.stop_reason != Some(StopReason::NoSeed) {
        if !t.is_complete() || !t.sharing.no_seed || start.elapsed() > Duration::from_secs(5) {
            return Err(FwError::new(
                ErrorCode::Conflict,
                "the download did not stop at completion. Check fw show before sharing it",
            ));
        }
        std::thread::sleep(Duration::from_millis(100));
        t = client::request_as(home, &Request::Get { id: t.id })?;
    }
    Ok(t)
}

pub(super) fn preserve(
    home: &Home,
    a: &PreserveArgs,
    style: Style,
    progress: bool,
) -> Result<Done> {
    let id = download(home, a)?;
    let t = wait_for_pause(
        home,
        wait_for(home, &id, a.timeout.map(Duration::from_secs), progress)?,
    )?;
    if let Some(expected) = &a.sha256 {
        verify(home, &t, expected)?;
        // Hashing a large model can take minutes. Respect a change made meanwhile.
        let current: Transfer = client::request_as(home, &Request::Get { id: id.clone() })?;
        if current.save_path != t.save_path
            || current.stop_reason != Some(StopReason::NoSeed)
            || current.state != TransferState::Paused
            || current.sharing.publish != Some(false)
            || !current.sharing.no_seed
            || !current.is_complete()
        {
            return Err(FwError::new(
                ErrorCode::Conflict,
                "the transfer changed during SHA-256 verification",
            ));
        }
    }
    let deadline = unix_now()
        .checked_add(a.duration.get())
        .ok_or_else(|| FwError::invalid("preservation duration is too long"))?;
    let transfer: Transfer = client::request_as(
        home,
        &Request::Limit {
            id,
            download: None,
            upload: None,
            seeding: SeedOptions {
                no_seed: Some(false),
                ratio: Some(Choice::Set(Ratio::UNLIMITED)),
                time: Some(Choice::Set(0)),
                bytes: Some(a.max_upload.get()),
                min_seeds: Some(a.min_seeds),
                deadline: Some(deadline),
                publish: Some(a.publish),
                ..SeedOptions::default()
            },
        },
    )?;
    if transfer.sharing.deadline != Some(deadline)
        || transfer.sharing.byte_limit != Some(a.max_upload.get())
        || transfer.sharing.min_seeds != Some(a.min_seeds)
        || transfer.sharing.publish != Some(a.publish)
        || transfer.sharing.no_seed
    {
        return Err(FwError::new(
            ErrorCode::Engine,
            "the engine did not confirm the preservation limits",
        )
        .with_hint(format!(
            "Check fw show {} and the engine log.",
            transfer.short_id()
        )));
    }
    let human = format!(
        "{} {}\n  Target {} seeds, upload budget {}, ends {}.{}",
        style.green("Preservation configured."),
        describe(&transfer, style),
        a.min_seeds,
        format_bytes(a.max_upload.get()),
        crate::logs::utc_timestamp(deadline),
        if a.sha256.is_some() {
            " SHA-256 verified."
        } else {
            ""
        },
    );
    done(
        "preserve",
        &DownloadReport {
            added: true,
            waited: true,
            transfer,
        },
        human,
    )
}
