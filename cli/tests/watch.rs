// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw watch`: the events between two looks at the transfers.

use frostwire::transfer::{Transfer, TransferState};
use frostwire::watch::{EventKind, Watcher, diff};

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
    ] {
        assert_eq!(
            serde_json::to_value(k).unwrap(),
            serde_json::Value::String(k.label().into())
        );
    }
}
