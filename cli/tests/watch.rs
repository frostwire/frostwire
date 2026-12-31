// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw watch`: the events between two looks at the transfers.

use frostwire::paths::Home;
use frostwire::protocol::{DaemonInfo, Envelope, Request};
use frostwire::transfer::{Transfer, TransferState};
use frostwire::watch::{EventKind, Watcher, diff};
use std::io::{BufRead, BufReader, Write};
use std::net::TcpListener;
use std::sync::{Arc, Mutex};

fn transfer(id: &str, state: TransferState, total: u64) -> Transfer {
    Transfer {
        id: id.into(),
        state,
        total_bytes: total,
        ..Transfer::example()
    }
}

fn kinds(events: &[frostwire::watch::WatchEvent]) -> Vec<(EventKind, String)> {
    events.iter().map(|e| (e.event, e.id.clone())).collect()
}

#[test]
fn the_first_look_reports_what_is_there() {
    let mut w = Watcher::default();
    assert_eq!(w.look(&[], 1).len(), 0);
    let a = transfer("a", TransferState::Paused, 0);
    let events = w.look(std::slice::from_ref(&a), 2);
    assert_eq!(kinds(&events), vec![(EventKind::Added, "a".into())]);
    let mut fresh = Watcher::default();
    let events = fresh.look(&[a], 3);
    assert_eq!(kinds(&events), vec![(EventKind::Present, "a".into())]);
    assert_eq!(events[0].at, 3);
}

#[test]
fn changes_become_events_in_order_and_progress_alone_does_not() {
    let mut w = Watcher::default();
    let a = transfer("a", TransferState::Metadata, 0);
    let b = transfer("b", TransferState::Downloading, 10);
    w.look(&[a.clone(), b.clone()], 0);

    let mut busy = b.clone();
    busy.progress = 0.9;
    busy.download_rate = 1_000;
    busy.done_bytes = 9;
    assert_eq!(w.look(&[a.clone(), busy.clone()], 1).len(), 0);

    // The metadata arrives and the state moves on in the same look: both are reported.
    let a2 = transfer("a", TransferState::Downloading, 500);
    let events = w.look(&[a2.clone(), busy.clone()], 2);
    assert_eq!(
        kinds(&events),
        vec![
            (EventKind::Metadata, "a".into()),
            (EventKind::State, "a".into())
        ]
    );
    assert_eq!(events[1].previous_state, Some(TransferState::Metadata));
    assert_eq!(events[1].transfer.state, TransferState::Downloading);

    // A new one, a finished one and a removed one.
    let c = transfer("c", TransferState::Paused, 0);
    let done = transfer("a", TransferState::Finished, 500);
    let events = w.look(&[done, c], 3);
    assert_eq!(
        kinds(&events),
        vec![
            (EventKind::State, "a".into()),
            (EventKind::Added, "c".into()),
            (EventKind::Removed, "b".into()),
        ]
    );
    assert_eq!(
        events[2].transfer.progress, 0.9,
        "removed reports the last look"
    );
}

#[test]
fn diff_of_identical_looks_is_empty() {
    let a = transfer("a", TransferState::Seeding, 1);
    let before = [(a.id.clone(), a.clone())].into_iter().collect();
    assert_eq!(diff(&before, &[a], 0).len(), 0);
}

#[test]
fn events_serialize_with_snake_case_names() {
    let mut w = Watcher::default();
    let e = w
        .look(&[transfer("a", TransferState::Paused, 0)], 7)
        .remove(0);
    let v = serde_json::to_value(&e).unwrap();
    assert_eq!(v["event"], "present");
    assert_eq!(v["previous_state"], serde_json::Value::Null);
    assert_eq!(v["transfer"]["state"], "paused");
    for k in [
        EventKind::Present,
        EventKind::Added,
        EventKind::Metadata,
        EventKind::State,
        EventKind::Removed,
        EventKind::SeedingStarted,
        EventKind::SeedRatioReached,
        EventKind::SeedTimeReached,
        EventKind::SeedBudgetReached,
        EventKind::SeedingStopped,
    ] {
        assert_eq!(
            serde_json::to_value(k).unwrap(),
            serde_json::Value::String(k.label().into())
        );
    }
}

/// An engine that knows one transfer: it answers every request with it and notes the requests.
/// With `lost`, the transfer is removed before it is settled. Runs until the test process ends.
fn engine_with(home: &std::path::Path, t: &Transfer, lost: bool) -> Arc<Mutex<Vec<Request>>> {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let info = DaemonInfo {
        pid: std::process::id(),
        port: listener.local_addr().unwrap().port(),
        token: "local".into(),
        version: "test".into(),
        started_at: 0,
        locked: true,
    };
    let file = Home::at(home).daemon_file();
    std::fs::write(file, serde_json::to_vec(&info).unwrap()).unwrap();
    let asked = Arc::new(Mutex::new(Vec::new()));
    let (notes, t) = (Arc::clone(&asked), t.clone());
    std::thread::spawn(move || {
        let mut gone = false;
        for stream in listener.incoming() {
            let mut stream = stream.unwrap();
            let mut line = String::new();
            BufReader::new(&stream).read_line(&mut line).unwrap();
            let request = serde_json::from_str::<Envelope>(&line).unwrap().request;
            gone |= lost && matches!(request, Request::Settle { .. });
            let reply = match request {
                Request::List if gone => serde_json::json!({"ok": true, "data": []}),
                Request::List => serde_json::json!({"ok": true, "data": [t]}),
                _ if gone => serde_json::json!({
                    "ok": false, "error": {"code": "not_found", "message": "removed"}
                }),
                _ => serde_json::json!({"ok": true, "data": t}),
            };
            notes.lock().unwrap().push(request);
            stream.write_all(format!("{reply}\n").as_bytes()).unwrap();
        }
    });
    asked
}

/// Runs `fw --json watch` on `t` with `args`: its envelopes and what it asked the engine.
fn watched(t: &Transfer, lost: bool, args: &[&str]) -> (Vec<serde_json::Value>, Vec<Request>) {
    let dir = tempfile::tempdir().unwrap();
    let asked = engine_with(dir.path(), t, lost);
    let out = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .env_remove("FW_HOME")
        .env_remove("FW_JSON")
        .arg("--home")
        .arg(dir.path())
        .args(["--json", "watch", &t.id, "--interval", "0.1"])
        .args(args)
        .output()
        .unwrap();
    assert!(out.status.success(), "{out:?}");
    let lines = String::from_utf8_lossy(&out.stdout)
        .lines()
        .map(|l| serde_json::from_str(l).unwrap())
        .collect();
    let asked = asked.lock().unwrap().clone();
    (lines, asked)
}

fn failed() -> Transfer {
    let mut t = Transfer::example();
    t.state = TransferState::Error;
    t.error = Some("Input/output error".into());
    t
}

/// A failed transfer never completes: waiting for it would take for ever.
#[test]
fn until_complete_ends_when_the_transfer_fails() {
    let (lines, _) = watched(&failed(), false, &["--until-complete", "--timeout", "3"]);
    assert_eq!(lines.len(), 2, "{lines:?}");
    assert_eq!(lines[0]["data"]["transfer"]["error"], "Input/output error");
    assert_eq!(lines[1]["ok"], true);
    assert_eq!(lines[1]["data"]["reason"], "error");
}

/// Without a wait condition, a person can resume a failed transfer while it is watched.
#[test]
fn watch_alone_goes_on_after_a_failure() {
    let (lines, _) = watched(&failed(), false, &["--timeout", "1"]);
    assert_eq!(lines.last().unwrap()["data"]["reason"], "timeout");
}

/// Finished is not "on disk" yet: the engine writes its cache first, as for `--wait`.
#[test]
fn until_complete_has_the_files_written_before_it_ends() {
    let mut t = Transfer::example();
    t.state = TransferState::Finished;
    let (lines, asked) = watched(&t, false, &["--until-complete", "--timeout", "3"]);
    assert_eq!(lines.last().unwrap()["data"]["reason"], "complete");
    assert!(
        matches!(asked.last(), Some(Request::Settle { id }) if *id == t.id),
        "{asked:?}"
    );
}

#[test]
fn a_transfer_removed_while_its_files_are_written_ends_as_removed() {
    let mut t = Transfer::example();
    t.state = TransferState::Finished;
    let (lines, _) = watched(&t, true, &["--until-complete", "--timeout", "3"]);
    assert_eq!(lines.len(), 3, "{lines:?}");
    assert_eq!(lines[1]["data"]["event"], "removed");
    assert_eq!(lines[2]["data"]["reason"], "removed");
}

/// The regular stream stays unchanged. Opted-in clients see lifecycle events once per transition.
#[test]
fn seeding_events_report_limits_even_when_a_short_seed_is_between_polls() {
    use frostwire::seeding::StopReason;
    for (reason, event) in [
        (StopReason::Ratio, EventKind::SeedRatioReached),
        (StopReason::Time, EventKind::SeedTimeReached),
        (StopReason::Bytes, EventKind::SeedBudgetReached),
    ] {
        let mut w = Watcher::with_seeding_events();
        let mut t = Transfer::example();
        w.look(std::slice::from_ref(&t), 1);
        t.state = TransferState::Finished;
        let started = w.look(std::slice::from_ref(&t), 2);
        assert_eq!(started[1].event, EventKind::SeedingStarted);
        t.state = TransferState::Seeding;
        assert_eq!(w.look(std::slice::from_ref(&t), 3).len(), 1);

        t.state = TransferState::Paused;
        t.stop_reason = Some(reason);
        t.sharing.uploaded_bytes = 718;
        let stopped = w.look(std::slice::from_ref(&t), 4);
        assert_eq!(stopped.len(), 3);
        assert_eq!(stopped[1].event, event);
        assert_eq!(stopped[2].event, EventKind::SeedingStopped);
        assert_eq!(stopped[2].transfer.sharing.uploaded_bytes, 718);
        assert_eq!(stopped[2].transfer.stop_reason, Some(reason));
        assert_eq!(w.look(std::slice::from_ref(&t), 5).len(), 0);

        let mut brief = Watcher::with_seeding_events();
        brief.look(&[Transfer::example()], 0);
        assert_eq!(brief.look(&[t], 1)[1].event, event);
    }
}

/// Agents can finish a watch even when they arrive after a transfer stopped.
#[test]
fn stopped_reports_why_and_includes_last_counters() {
    use frostwire::seeding::StopReason;
    for (reason, expected) in [
        (Some(StopReason::Ratio), "ratio"),
        (Some(StopReason::Time), "time"),
        (Some(StopReason::NoSeed), "no_seed"),
        (Some(StopReason::Bytes), "bytes"),
        (Some(StopReason::Swarm), "swarm"),
        (Some(StopReason::Deadline), "deadline"),
        (None, "paused"),
    ] {
        let mut t = Transfer::example();
        t.state = TransferState::Paused;
        t.stop_reason = reason;
        t.sharing.seeding_seconds = 120;
        let (lines, _) = watched(&t, false, &["--until-stopped", "--timeout", "2"]);
        let report = &lines.last().unwrap()["data"];
        assert_eq!(report["reason"], expected);
        assert_eq!(report["transfer"]["sharing"]["seeding_seconds"], 120);
    }
    let (lines, _) = watched(&failed(), false, &["--until-stopped", "--timeout", "2"]);
    assert_eq!(lines.last().unwrap()["data"]["reason"], "error");
}

/// Reaching an observed ratio is distinct from an earlier policy stop, and neither writes settings.
#[test]
fn watching_a_ratio_only_reads_the_engine() {
    let mut t = Transfer::example();
    t.state = TransferState::Seeding;
    t.sharing.uploaded_bytes = 3_000;
    let args = ["--until-ratio", "1.5", "--timeout", "2"];
    let (lines, asked) = watched(&t, false, &args);
    assert_eq!(lines.last().unwrap()["data"]["reason"], "ratio_target");
    assert!(
        asked
            .iter()
            .all(|r| matches!(r, Request::Get { .. } | Request::List))
    );
    t.sharing.uploaded_bytes -= 1;
    t.state = TransferState::Paused;
    t.stop_reason = Some(frostwire::seeding::StopReason::Ratio);
    let (lines, _) = watched(&t, false, &args);
    assert_eq!(lines.last().unwrap()["data"]["reason"], "ratio");
}

/// Timeout reports the latest sample even if the state never changed.
#[test]
fn seeding_timeout_preserves_the_last_snapshot() {
    let t = transfer("abcd", TransferState::Seeding, 1);
    let (lines, _) = watched(&t, false, &["--until-stopped", "--timeout", "0"]);
    let report = &lines.last().unwrap()["data"];
    assert_eq!(report["reason"], "timeout");
    assert_eq!(report["transfer"]["id"], t.id);
    let (ordinary, _) = watched(&t, false, &["--timeout", "0"]);
    assert!(ordinary.last().unwrap()["data"].get("transfer").is_none());
}

/// Every wait has one transfer and one attainable, unambiguous condition.
#[test]
fn conflicting_or_meaningless_seeding_waits_are_rejected() {
    use clap::Parser;
    use frostwire::cli::Cli;

    for args in [
        &["--until-stopped"][..],
        &["--until-ratio", "1"],
        &["abcd", "--until-ratio", "0"],
        &["abcd", "--until-ratio", "unlimited"],
        &["abcd", "--until-ratio", "1", "--until-complete"],
        &["abcd", "--until-ratio", "1", "--until-stopped"],
        &["abcd", "--until-stopped", "--until-complete"],
    ] {
        assert!(
            Cli::try_parse_from(["fw", "watch"].into_iter().chain(args.iter().copied())).is_err(),
            "{args:?}"
        );
    }
    assert!(Cli::try_parse_from(["fw", "watch", "--seeding-events"]).is_ok());
}
