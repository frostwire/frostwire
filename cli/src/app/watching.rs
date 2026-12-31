// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The polling and terminal sides of `fw watch`.

use super::{Done, WatchArgs, describe, done, unix_now};
use crate::client;
use crate::error::{ErrorCode, FwError, Result};
use crate::output::{Style, Terminal};
use crate::paths::Home;
use crate::protocol::Request;
use crate::seeding::StopReason;
use crate::transfer::{Transfer, TransferState};
use crate::watch::{WatchEvent, WatchReport, Watcher};
use std::fmt::Write as _;
use std::io::Write;
use std::time::{Duration, Instant};

fn print_events(events: &[WatchEvent], json: bool, style: Style) -> Result<()> {
    let mut out = std::io::stdout().lock();
    for e in events {
        if json {
            let data = serde_json::to_value(e)
                .map_err(|err| FwError::internal(format!("encoding an event: {err}")))?;
            let event = crate::output::success_json("watch.event", data);
            writeln!(out, "{}", crate::output::json_line(&event))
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
            writeln!(Terminal::new(&mut out), "{text}")
        }
        .map_err(|e| FwError::io("writing a watch event", &e))?;
    }
    out.flush()
        .map_err(|e| FwError::io("flushing watch events", &e))
}

fn outcome(home: &Home, a: &WatchArgs, t: &Transfer) -> Result<Option<&'static str>> {
    if !a.until_complete && !a.until_stopped && a.until_ratio.is_none() {
        return Ok(None);
    }
    if t.state == TransferState::Error {
        return Ok(Some("error"));
    }
    if a.until_complete {
        if !t.is_complete() {
            return Ok(None);
        }
        // Finished may still be in the write cache. A removal or failure during
        // the flush will be visible in the next sample.
        let settle = Request::Settle { id: t.id.clone() };
        return match client::request_as::<Transfer>(home, &settle) {
            Ok(settled) => Ok(settled.is_complete().then_some("complete")),
            Err(e) if matches!(e.code, ErrorCode::NotFound | ErrorCode::Timeout) => Ok(None),
            Err(e) => Err(e),
        };
    }
    if a.until_ratio
        .is_some_and(|r| r.reached(t.total_bytes, t.sharing.uploaded_bytes))
    {
        return Ok(Some("ratio_target"));
    }
    Ok(match t.stop_reason {
        Some(StopReason::Ratio) => Some("ratio"),
        Some(StopReason::Time) => Some("time"),
        Some(StopReason::NoSeed) => Some("no_seed"),
        Some(StopReason::Bytes) => Some("bytes"),
        Some(StopReason::Swarm) => Some("swarm"),
        Some(StopReason::Deadline) => Some("deadline"),
        None if t.state == TransferState::Paused => Some("paused"),
        None => None,
    })
}

/// Prints one envelope per event with `--json`, then returns the final report.
pub(super) fn watch(home: &Home, a: &WatchArgs, json: bool, style: Style) -> Result<Done> {
    let mut latest = match &a.id {
        Some(id) => Some(client::request_as::<Transfer>(
            home,
            &Request::Get { id: id.clone() },
        )?),
        None => None,
    };
    let started = Instant::now();
    let interval = Duration::from_secs_f64(a.interval);
    let timeout = a.timeout.map(Duration::from_secs);
    let seeding = a.seeding_events || a.until_stopped || a.until_ratio.is_some();
    let mut watcher = if seeding {
        Watcher::with_seeding_events()
    } else {
        Watcher::default()
    };
    let mut count = 0u64;
    let reason = loop {
        let mut transfers: Vec<Transfer> = client::request_as(home, &Request::List)?;
        if let Some(t) = &latest {
            transfers.retain(|current| current.id == t.id);
        }
        let events = watcher.look(&transfers, unix_now());
        print_events(&events, json, style)?;
        count += events.len() as u64;
        if latest.is_some() {
            // Removal can also happen between resolving the id and the very first list.
            let Some(t) = transfers.pop() else {
                break "removed";
            };
            let end = outcome(home, a, &t)?;
            latest = Some(t);
            if let Some(why) = end {
                break why;
            }
        }
        let remaining = timeout.map_or(interval, |limit| limit.saturating_sub(started.elapsed()));
        if remaining.is_zero() {
            break "timeout";
        }
        std::thread::sleep(interval.min(remaining));
    };
    let report = WatchReport {
        events: count,
        reason: reason.to_string(),
        transfer: if seeding { latest } else { None },
    };
    let mut human = style.dim(&format!("{count} events; stopped: {reason}"));
    if let Some(t) = &report.transfer {
        let s = &t.sharing;
        let ratio = s
            .ratio
            .map_or_else(|| "unknown".to_string(), |value| format!("{value:.3}"));
        let _ = write!(
            human,
            "\n  Uploaded {}   Ratio {ratio}   Seeded {}s",
            crate::units::format_bytes(s.uploaded_bytes),
            s.seeding_seconds
        );
    }
    done("watch", &report, human)
}
