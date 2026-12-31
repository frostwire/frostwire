// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw watch`: one event per change of the transfers, so agents can stop polling.
//!
//! `fw watch` asks the engine for the transfers once per interval and reports what changed
//! since the last look: a transfer added or removed, its metadata arrived, or its state
//! changed (`downloading` to `finished`, to `paused`, to `error`, ...). The first look reports
//! every transfer already there as `present`. [`diff`] is the pure part.
//!
//! ```
//! use frostwire::transfer::{Transfer, TransferState};
//! use frostwire::watch::{EventKind, Watcher};
//! let mut w = Watcher::default();
//! let t = Transfer::example();
//! assert_eq!(w.look(&[t.clone()], 0)[0].event, EventKind::Present);
//! let mut done = t.clone();
//! done.state = TransferState::Finished;
//! let events = w.look(&[done], 1);
//! assert_eq!(events[0].event, EventKind::State);
//! assert_eq!(events[0].previous_state, Some(TransferState::Downloading));
//! ```

use crate::seeding::StopReason;
use crate::transfer::{Transfer, TransferState};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

/// What happened to a transfer.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
#[serde(rename_all = "snake_case")]
pub enum EventKind {
    /// It was already there when `fw watch` started.
    Present,
    /// It was added.
    Added,
    /// Its metadata arrived: the name, size and file list are known now.
    Metadata,
    /// Its state changed (`previous_state` says from what).
    State,
    /// All wanted data is present and the transfer began seeding.
    SeedingStarted,
    /// The engine reached its upload ratio.
    SeedRatioReached,
    /// The engine reached its active seeding time limit.
    SeedTimeReached,
    /// The engine reached its per-transfer upload byte budget.
    SeedBudgetReached,
    /// The transfer left active seeding or finished directly into a policy pause.
    SeedingStopped,
    /// It was removed.
    Removed,
}

impl EventKind {
    /// The name shown to people.
    #[must_use]
    pub fn label(self) -> &'static str {
        match self {
            EventKind::Present => "present",
            EventKind::Added => "added",
            EventKind::Metadata => "metadata",
            EventKind::State => "state",
            EventKind::SeedingStarted => "seeding_started",
            EventKind::SeedRatioReached => "seed_ratio_reached",
            EventKind::SeedTimeReached => "seed_time_reached",
            EventKind::SeedBudgetReached => "seed_budget_reached",
            EventKind::SeedingStopped => "seeding_stopped",
            EventKind::Removed => "removed",
        }
    }
}

/// One change, as `fw watch --json` prints it (in a `watch.event` envelope).
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct WatchEvent {
    /// What happened.
    pub event: EventKind,
    /// The transfer id.
    pub id: String,
    /// When it was seen, Unix seconds.
    pub at: u64,
    /// The state before, for `state` events.
    pub previous_state: Option<TransferState>,
    /// The transfer as it is now (as it was last seen, for `removed`).
    pub transfer: Transfer,
}

/// Why `fw watch` ended, in its final `watch` envelope.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct WatchReport {
    /// How many events it printed.
    pub events: u64,
    /// `timeout`, `complete`, `error`, `removed`, `paused`, a transfer's
    /// `stop_reason`, or `ratio_target` when the observed ratio reached `--until-ratio`.
    pub reason: String,
    /// Latest sample for a seeding watch of one transfer. For a removal this
    /// describes the last observation before the transfer disappeared.
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub transfer: Option<Transfer>,
}

/// Remembers the last look at the transfers and turns the next one into events.
#[derive(Debug, Default)]
pub struct Watcher {
    seen: Option<BTreeMap<String, Transfer>>,
    seeding_events: bool,
}

impl Watcher {
    /// Include seeding transitions and reached limits after the ordinary state event.
    /// The first observation still produces only `present`.
    ///
    /// ```
    /// use frostwire::watch::{EventKind, Watcher};
    /// use frostwire::transfer::{Transfer, TransferState};
    /// let mut w = Watcher::with_seeding_events();
    /// let mut t = Transfer::example();
    /// w.look(std::slice::from_ref(&t), 0);
    /// t.state = TransferState::Seeding;
    /// assert_eq!(w.look(&[t], 1)[1].event, EventKind::SeedingStarted);
    /// ```
    #[must_use]
    pub fn with_seeding_events() -> Self {
        Self {
            seen: None,
            seeding_events: true,
        }
    }

    /// The events between the last look and `now` (seen at `at`, Unix seconds). The first look
    /// reports every transfer as [`EventKind::Present`].
    pub fn look(&mut self, now: &[Transfer], at: u64) -> Vec<WatchEvent> {
        let current: BTreeMap<String, Transfer> =
            now.iter().map(|t| (t.id.clone(), t.clone())).collect();
        let events = match &self.seen {
            None => now
                .iter()
                .map(|t| event(EventKind::Present, t, None, at))
                .collect(),
            Some(before) => changes(before, now, at, self.seeding_events),
        };
        self.seen = Some(current);
        events
    }
}

fn event(kind: EventKind, t: &Transfer, previous: Option<TransferState>, at: u64) -> WatchEvent {
    WatchEvent {
        event: kind,
        id: t.id.clone(),
        at,
        previous_state: previous,
        transfer: t.clone(),
    }
}

/// The events that turn `before` into `now`: additions and changes in `now`'s order, then
/// removals in id order. Progress and speeds alone are not events.
///
/// ```
/// use frostwire::transfer::Transfer;
/// use frostwire::watch::{diff, EventKind};
/// let t = Transfer::example();
/// let before = [(t.id.clone(), t.clone())].into_iter().collect();
/// assert!(diff(&before, &[t.clone()], 0).is_empty());
/// assert_eq!(diff(&before, &[], 0)[0].event, EventKind::Removed);
/// ```
#[must_use]
pub fn diff(before: &BTreeMap<String, Transfer>, now: &[Transfer], at: u64) -> Vec<WatchEvent> {
    changes(before, now, at, false)
}

fn changes(
    before: &BTreeMap<String, Transfer>,
    now: &[Transfer],
    at: u64,
    seeding_events: bool,
) -> Vec<WatchEvent> {
    let mut out = Vec::new();
    for t in now {
        match before.get(&t.id) {
            None => out.push(event(EventKind::Added, t, None, at)),
            Some(old) => {
                if old.total_bytes == 0 && t.total_bytes > 0 {
                    out.push(event(EventKind::Metadata, t, None, at));
                }
                if old.state != t.state {
                    out.push(event(EventKind::State, t, Some(old.state), at));
                }
                if seeding_events {
                    seed_changes(old, t, |kind| out.push(event(kind, t, None, at)));
                }
            }
        }
    }
    for (id, old) in before {
        if !now.iter().any(|t| &t.id == id) {
            out.push(event(EventKind::Removed, old, None, at));
        }
    }
    out
}

fn seed_changes(old: &Transfer, t: &Transfer, mut emit: impl FnMut(EventKind)) {
    // Both Finished (selective downloads) and Seeding upload wanted content.
    if t.state.is_complete() {
        if !old.state.is_complete() {
            emit(EventKind::SeedingStarted);
        }
        return;
    }
    let policy_stop = t.stop_reason.is_some() && old.stop_reason != t.stop_reason;
    if policy_stop {
        match t.stop_reason {
            Some(StopReason::Ratio) => emit(EventKind::SeedRatioReached),
            Some(StopReason::Time) => emit(EventKind::SeedTimeReached),
            Some(StopReason::Bytes) => emit(EventKind::SeedBudgetReached),
            _ => {}
        }
    }
    if old.state.is_complete() || policy_stop {
        emit(EventKind::SeedingStopped);
    }
}
