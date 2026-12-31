// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The engine's side of [`crate::seeding`]: meters what each transfer uploaded and how long it
//! seeded, keeps those numbers with the transfer's record, and stops transfers that reached a
//! limit. It is told the moment a download finishes and also looks at every transfer once a
//! second.

use super::{Records, ResumeWatch, TORRENT_FINISHED_ALERT};
use crate::seeding::{Meter, Policy, Sharing, StopReason, verdict};
use crate::settings::Settings;
use crate::transfer::Transfer;
use rlibtorrent::alert::AlertKind;
use rlibtorrent::manager::AlertListener;
use rlibtorrent::{Alert, TorrentFlags, TorrentHandle, TorrentState, TorrentStatus};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::{Duration, Instant};

/// How often the counters of a transfer are written to its record while they grow. Each time syncs
/// the disk, and a crash or a kill loses at most this much of them.
const SAVE_EVERY: Duration = Duration::from_mins(10);

struct Metered {
    meter: Meter,
    saved: (u64, u64),
    saved_at: Instant,
}

fn millis(d: Duration) -> u64 {
    u64::try_from(d.as_millis()).unwrap_or(u64::MAX)
}

/// Whether every wanted byte is on disk (never while nothing is wanted).
pub(super) fn is_complete(s: &TorrentStatus) -> bool {
    matches!(s.state, TorrentState::Finished | TorrentState::Seeding)
        && s.total_wanted > 0
        && s.total_wanted_done >= s.total_wanted
}

pub(super) struct Seeds {
    pub(super) budget_blocked: AtomicBool,
    records: Arc<Records>,
    snapshots: Arc<ResumeWatch>,
    settings: Arc<Mutex<Settings>>,
    /// Whether VPN-Drop protection holds the session, so nothing is being seeded.
    pub(super) vpn_blocked: Arc<AtomicBool>,
    // Only swarm-paused transfers have a next tracker refresh.
    refresh: Mutex<HashMap<String, Instant>>,
    meters: Mutex<HashMap<String, Metered>>,
    /// Held while deciding to stop and while a person resumes or changes limits.
    gate: Mutex<()>,
}

impl Seeds {
    pub(super) fn new(
        records: Arc<Records>,
        snapshots: Arc<ResumeWatch>,
        settings: Arc<Mutex<Settings>>,
        vpn_blocked: Arc<AtomicBool>,
    ) -> Self {
        Seeds {
            budget_blocked: AtomicBool::new(false),
            records,
            snapshots,
            settings,
            vpn_blocked,
            refresh: Mutex::default(),
            meters: Mutex::default(),
            gate: Mutex::new(()),
        }
    }

    pub(super) fn gate(&self) -> MutexGuard<'_, ()> {
        self.gate.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn meters(&self) -> MutexGuard<'_, HashMap<String, Metered>> {
        self.meters.lock().unwrap_or_else(PoisonError::into_inner)
    }

    fn settings(&self) -> Settings {
        self.settings
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .clone()
    }

    /// The policy of the transfer whose record is `record`.
    pub(super) fn policy(&self, record: &super::Record) -> Policy {
        Policy::resolve(
            &self.settings(),
            record.seeding,
            record.published,
            record.seed_waived,
        )
    }

    /// A meter as the record left it, brought up to what libtorrent kept.
    fn meter(record: &super::Record, s: &TorrentStatus) -> Meter {
        Meter::new(
            record.uploaded,
            Duration::from_millis(record.seeded_ms),
            u64::try_from(s.all_time_upload).unwrap_or(0),
            Duration::from_secs(u64::try_from(s.finished_duration).unwrap_or(0)),
        )
    }

    /// What `id` uploaded and seeded so far, without counting any time.
    pub(super) fn totals(
        &self,
        record: &super::Record,
        id: &str,
        s: &TorrentStatus,
    ) -> (u64, Duration) {
        let mut meter = self
            .meters()
            .get(id)
            .map_or_else(|| Self::meter(record, s), |m| m.meter.clone());
        let total = u64::try_from(s.all_time_upload).unwrap_or(0);
        meter.observe(total, Instant::now(), false);
        (meter.uploaded(), meter.seeded())
    }

    /// Looks at the counters of `id` at `now` and saves them when due (or when `save`).
    /// Returns the bytes uploaded and the time seeded.
    fn observe(
        &self,
        id: &str,
        s: &TorrentStatus,
        now: Instant,
        save: bool,
    ) -> Option<(u64, Duration)> {
        let mut meters = self.meters();
        let total = u64::try_from(s.all_time_upload).unwrap_or(0);
        let m = match meters.entry(id.to_string()) {
            std::collections::hash_map::Entry::Occupied(e) => e.into_mut(),
            std::collections::hash_map::Entry::Vacant(e) => {
                let record = self.records.read(id)?;
                e.insert(Metered {
                    meter: Self::meter(&record, s),
                    saved: (record.uploaded, record.seeded_ms),
                    saved_at: now,
                })
            }
        };
        let seeding = is_complete(s)
            && s.error.is_empty()
            && !s.flags.contains(TorrentFlags::PAUSED)
            && !self.vpn_blocked.load(Ordering::SeqCst)
            && !self.budget_blocked.load(Ordering::SeqCst);
        m.meter.observe(total, now, seeding);
        let current = (m.meter.uploaded(), millis(m.meter.seeded()));
        let due = now.saturating_duration_since(m.saved_at) >= SAVE_EVERY;
        if current != m.saved && (save || due) {
            m.saved_at = now;
            if self.records.update(id, |r| {
                (r.uploaded, r.seeded_ms) = current;
            }) {
                m.saved = current;
            }
        }
        Some((current.0, m.meter.seeded()))
    }

    /// Forgets the meter of a removed transfer.
    pub(super) fn forget(&self, id: &str) {
        self.meters().remove(id);
        self.refresh
            .lock()
            .unwrap_or_else(PoisonError::into_inner)
            .remove(id);
    }

    /// Counts what `h` did up to `now`, writing it to the record when `save`.
    pub(super) fn count(&self, h: &TorrentHandle, now: Instant, save: bool) {
        if let Ok(s) = h.status() {
            self.observe(&s.info_hash.to_hex(), &s, now, save);
        }
    }

    /// Stops `h` when a limit is reached. With the clock's `now` it first counts the time and
    /// upload up to it; without, it only reads what was counted.
    pub(super) fn check(&self, h: &TorrentHandle, now: Option<Instant>) {
        let _gate = self.gate();
        let Ok(s) = h.status() else { return };
        let id = s.info_hash.to_hex();
        let counted = match now {
            Some(now) => self.observe(&id, &s, now, false),
            None => self.records.read(&id).map(|r| self.totals(&r, &id, &s)),
        };
        let Some((uploaded, seeded)) = counted else {
            return;
        };
        // Paused by hand (or for I2P) is left alone; queued ones still count as running.
        let by_hand =
            s.flags.contains(TorrentFlags::PAUSED) && !s.flags.contains(TorrentFlags::AUTO_MANAGED);
        if !is_complete(&s) {
            return;
        }
        let Some(record) = self.records.read(&id) else {
            return;
        };
        let reason = self.decision(&record, &s, uploaded, seeded);
        if by_hand {
            if record.stop_reason == Some(StopReason::Swarm)
                && !record.i2p_hold
                && !self.vpn_blocked.load(Ordering::SeqCst)
                && !self.budget_blocked.load(Ordering::SeqCst)
                && (record.network != crate::network::NetworkMode::I2pOnly
                    || self.settings().i2p.enabled)
            {
                self.revisit(h, &id, reason, now.unwrap_or_else(Instant::now));
            }
            return;
        }
        if let Some(reason) = reason {
            self.stop(h, &id, reason, now.unwrap_or_else(Instant::now));
        }
    }

    /// The reason a paused transfer's limits are reached now, were it to run.
    pub(super) fn reached(&self, h: &TorrentHandle) -> Option<StopReason> {
        let s = h.status().ok()?;
        let id = s.info_hash.to_hex();
        let record = self.records.read(&id)?;
        let (uploaded, seeded) = self.totals(&record, &id, &s);
        self.decision(&record, &s, uploaded, seeded)
    }

    fn byte_limit(&self, r: &super::Record) -> Option<u64> {
        if r.seed_waived {
            return None;
        }
        r.seeding
            .bytes
            .or_else(|| (!r.published).then(|| self.settings().seed_bytes_limit))
            .filter(|v| *v > 0)
    }

    fn decision(
        &self,
        r: &super::Record,
        s: &TorrentStatus,
        uploaded: u64,
        seeded: Duration,
    ) -> Option<StopReason> {
        let policy = self.policy(r);
        let wanted = u64::try_from(s.total_wanted).unwrap_or(0);
        let reason = verdict(policy, wanted, uploaded, seeded);
        let other_seeds = u32::try_from(s.num_complete)
            .ok()
            .map(|n| n.saturating_sub(u32::from(!s.flags.contains(TorrentFlags::PAUSED))));
        crate::seeding::stopping_reason(
            reason,
            policy.time_secs,
            seeded.as_secs(),
            self.byte_limit(r).is_some_and(|v| uploaded >= v),
            r.seeding,
            other_seeds,
            super::now_secs(),
        )
    }

    // Caller holds the gate. A manual pause clears Swarm and cannot be undone here.
    fn revisit(&self, h: &TorrentHandle, id: &str, reason: Option<StopReason>, now: Instant) {
        if reason == Some(StopReason::Swarm) {
            let mut refresh = self.refresh.lock().unwrap_or_else(PoisonError::into_inner);
            let next = refresh.entry(id.to_string()).or_insert(now);
            if now >= *next {
                *next = now + Duration::from_mins(15);
                drop(refresh);
                let _ = h.scrape_tracker(-1);
            }
        } else if reason.is_some() {
            self.records.update(id, |r| r.stop_reason = reason);
        } else if self.snapshots.invalidate(h).is_ok()
            && h.set_flags(TorrentFlags::AUTO_MANAGED).is_ok()
            && h.resume().is_ok()
        {
            self.records.update(id, |r| {
                r.paused = false;
                r.stop_reason = None;
            });
        }
    }

    fn stop(&self, h: &TorrentHandle, id: &str, reason: StopReason, now: Instant) {
        if h.unset_flags(TorrentFlags::AUTO_MANAGED).is_err() || h.pause().is_err() {
            return;
        }
        self.count(h, now, true);
        self.records.update(id, |r| {
            r.paused = true;
            r.stop_reason = Some(reason);
        });
        self.snapshots.request(h);
        crate::daemon_log!("stopped {id}: {}", reason.label());
    }

    /// Runs `h` again if a limit stopped it, because it turned out not to be complete.
    pub(super) fn not_finished(&self, h: &TorrentHandle) {
        let _gate = self.gate();
        let Ok(id) = h.info_hash().map(|i| i.to_hex()) else {
            return;
        };
        let Some(record) = self.records.read(&id).filter(|r| r.stop_reason.is_some()) else {
            return;
        };
        // An I2P only transfer waits until I2P is on again.
        let held =
            record.network == crate::network::NetworkMode::I2pOnly && !self.settings().i2p.enabled;
        self.records.update(&id, |r| {
            r.paused = false;
            r.stop_reason = None;
            r.i2p_hold |= held;
        });
        if held {
            return;
        }
        let _ = h.set_flags(TorrentFlags::AUTO_MANAGED);
        let _ = h.resume();
    }

    /// Fills in what only the record and the meter know.
    pub(super) fn describe(&self, h: &TorrentHandle, t: &mut Transfer) {
        let Some(record) = self.records.read(&t.id) else {
            return;
        };
        let (uploaded, seeded) = h.status().map_or(
            (record.uploaded, Duration::from_millis(record.seeded_ms)),
            |s| self.totals(&record, &t.id, &s),
        );
        let policy = self.policy(&record);
        #[expect(clippy::cast_precision_loss, reason = "a ratio for people")]
        let ratio = (t.total_bytes > 0).then_some(uploaded as f64 / t.total_bytes as f64);
        t.stop_reason = record.stop_reason;
        let own = record.seeding;
        t.sharing = Sharing {
            automatic_listing: own
                .publish
                .or(self.settings().icebridge.share_seeding)
                .unwrap_or(true),
            budget_blocked: self.budget_blocked.load(Ordering::SeqCst),
            custom_limits: own.seed_ratio.is_some()
                || own.seed_time.is_some()
                || own.bytes.is_some()
                || own.no_seed.is_some()
                || own.min_seeds.is_some()
                || own.deadline.is_some(),
            byte_limit: self.byte_limit(&record),
            min_seeds: record.seeding.min_seeds.filter(|n| *n > 0),
            publish: record.seeding.publish,
            deadline: record.seeding.deadline,
            uploaded_bytes: uploaded,
            ratio,
            seeding_seconds: seeded.as_secs(),
            ratio_limit: policy.ratio.value(),
            time_limit_seconds: (policy.time_secs > 0).then_some(policy.time_secs),
            no_seed: policy.no_seed,
            published: record.published,
        };
    }
}

/// Stops a transfer that must not seed the moment it finishes, not at the next look.
pub(super) struct FinishWatch(pub(super) Arc<Seeds>);

impl AlertListener for FinishWatch {
    fn types(&self) -> Option<Vec<i32>> {
        Some(vec![TORRENT_FINISHED_ALERT])
    }

    fn alert(&self, alert: &Alert) {
        if let (Some(h), AlertKind::TorrentFinished) = (&alert.torrent, &alert.kind) {
            self.0.check(h, None);
        }
    }
}
