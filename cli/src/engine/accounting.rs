// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Local, cumulative BitTorrent traffic and upload allowances.
//!
//! The engine serializes samples, removals and checkpoints through one ledger. Totals
//! and the samples they include share one atomic file. Removing a transfer forgets
//! its id without subtracting its contribution. An interval crossing midnight belongs
//! to the UTC day of its final sample. Only the current day and month are retained.

use crate::error::{FwError, Result};
use crate::logs::utc_timestamp;
use crate::paths::{Home, write_atomic};
use crate::settings::Settings;
use crate::units::{format_bytes, format_duration};
use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

const FILE: &str = "accounting.json";
const DAY: u64 = 86_400;

#[derive(Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
struct Counters {
    uploaded: u64,
    downloaded: u64,
    seeded_ms: u64,
}

/// Last observations and aggregate contribution for one FrostWire home.
///
/// ```
/// use frostwire::{engine::accounting::Ledger, settings::Settings};
/// let mut ledger = Ledger::default();
/// ledger.observe("id", 1024, 2048, 1000, 1);
/// let report = ledger.report(&Settings::default(), 1);
/// assert_eq!(report.daily_uploaded_bytes, 1024);
/// ```
#[derive(Default, Serialize, Deserialize)]
pub struct Ledger {
    total: Counters,
    samples: BTreeMap<String, Counters>,
    day: u64,
    daily: u64,
    monthly: u64,
    #[serde(skip)]
    dirty: bool,
    #[serde(skip)]
    last_save: Option<std::time::Instant>,
}

impl Ledger {
    /// Loads the most recent checkpoint, or an empty ledger on first use.
    ///
    /// # Errors
    /// Returns an error if an existing ledger cannot be read or decoded.
    pub fn load(home: &Home) -> Result<Self> {
        let path = home.root().join(FILE);
        match std::fs::read(&path) {
            Ok(data) => serde_json::from_slice(&data)
                .map_err(|e| FwError::invalid(format!("{} is not valid: {e}", path.display()))),
            Err(e) if e.kind() == std::io::ErrorKind::NotFound => Ok(Self::default()),
            Err(e) => Err(FwError::io(&format!("reading {}", path.display()), &e)),
        }
    }

    /// Atomically saves all changes since the last successful checkpoint.
    ///
    /// # Errors
    /// Returns an error if encoding or writing fails. Changes remain pending.
    pub fn save(&mut self, home: &Home) -> Result<()> {
        self.checkpoint(home, true)
    }

    pub(super) fn checkpoint(&mut self, home: &Home, force: bool) -> Result<()> {
        if !force && self.last_save.is_some_and(|t| t.elapsed().as_secs() < 60) {
            return Ok(());
        }
        if self.dirty {
            home.ensure()?;
            let data = serde_json::to_vec(self)
                .map_err(|e| FwError::internal(format!("encoding accounting data: {e}")))?;
            write_atomic(&home.root().join(FILE), &data, true)?;
            self.last_save = Some(std::time::Instant::now());
            self.dirty = false;
        }
        Ok(())
    }

    // Never award a second allowance when the wall clock moves backwards.
    fn advance(&mut self, now_secs: u64) {
        let day = now_secs / DAY;
        if day > self.day {
            let month = |n: u64| {
                let mut stamp = utc_timestamp(n.saturating_mul(DAY));
                // Keep YYYY-MM even for years with more than four digits.
                if let Some(pos) = stamp.rfind('-') {
                    stamp.truncate(pos);
                }
                stamp
            };
            if month(day) != month(self.day) {
                self.monthly = 0;
            }
            self.day = day;
            self.daily = 0;
            self.dirty = true;
        }
    }

    /// Records cumulative byte counts and seeding milliseconds for a restored transfer.
    /// Pre-upgrade counts with no earlier sample contribute to lifetime totals only.
    pub fn restore(
        &mut self,
        id: &str,
        uploaded: u64,
        downloaded: u64,
        seeded_ms: u64,
        now_secs: u64,
    ) {
        let prior = self.samples.contains_key(id);
        self.record(
            id,
            Counters {
                uploaded,
                downloaded,
                seeded_ms,
            },
            now_secs,
            prior,
        );
    }

    /// Adds positive changes in cumulative byte counts and seeding milliseconds.
    /// A counter that falls establishes a new baseline for that counter alone.
    pub fn observe(
        &mut self,
        id: &str,
        uploaded: u64,
        downloaded: u64,
        seeded_ms: u64,
        now_secs: u64,
    ) {
        self.record(
            id,
            Counters {
                uploaded,
                downloaded,
                seeded_ms,
            },
            now_secs,
            true,
        );
    }

    fn record(&mut self, id: &str, current: Counters, now_secs: u64, charge: bool) {
        self.advance(now_secs);
        let old = match self.samples.get_mut(id) {
            Some(last) if *last == current => return,
            Some(last) => std::mem::replace(last, current),
            None => {
                self.samples.insert(id.to_owned(), current);
                Counters::default()
            }
        };
        let sent = current.uploaded.saturating_sub(old.uploaded);
        if charge {
            self.daily = self.daily.saturating_add(sent);
            self.monthly = self.monthly.saturating_add(sent);
        }
        self.total.uploaded = self.total.uploaded.saturating_add(sent);
        self.total.downloaded = self
            .total
            .downloaded
            .saturating_add(current.downloaded.saturating_sub(old.downloaded));
        self.total.seeded_ms = self
            .total
            .seeded_ms
            .saturating_add(current.seeded_ms.saturating_sub(old.seeded_ms));
        self.dirty = true;
    }

    /// Discards the transfer's baseline on removal. Its totals still count.
    pub fn forget(&mut self, id: &str) {
        self.dirty |= self.samples.remove(id).is_some();
    }

    /// Applies the current allowances to the current UTC windows at Unix time `now_secs`.
    pub fn report(&mut self, settings: &Settings, now_secs: u64) -> Report {
        self.advance(now_secs);
        let exceeded = |used: u64, limit: u64| limit != 0 && used >= limit;
        #[expect(clippy::cast_precision_loss, reason = "ratio is for display only")]
        let ratio = (self.total.downloaded != 0)
            .then_some(self.total.uploaded as f64 / self.total.downloaded as f64);
        Report {
            uploaded_bytes: self.total.uploaded,
            downloaded_bytes: self.total.downloaded,
            seeding_seconds: self.total.seeded_ms / 1000,
            ratio,
            daily_uploaded_bytes: self.daily,
            monthly_uploaded_bytes: self.monthly,
            upload_budget_daily: settings.upload_budget_daily,
            upload_budget_monthly: settings.upload_budget_monthly,
            blocked: exceeded(self.daily, settings.upload_budget_daily)
                || exceeded(self.monthly, settings.upload_budget_monthly),
        }
    }
}

/// Contribution and upload budgets. Contains no transfer ids or file names.
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize, JsonSchema)]
pub struct Report {
    /// Lifetime uploaded bytes, including those sent while downloading.
    pub uploaded_bytes: u64,
    /// Lifetime downloaded bytes.
    pub downloaded_bytes: u64,
    /// Lifetime seconds seeding, summed across transfers.
    pub seeding_seconds: u64,
    /// Lifetime upload divided by download, absent when no bytes were downloaded.
    pub ratio: Option<f64>,
    /// Bytes uploaded in this UTC day.
    pub daily_uploaded_bytes: u64,
    /// Bytes uploaded in this UTC calendar month.
    pub monthly_uploaded_bytes: u64,
    /// Daily allowance in bytes, zero for unlimited.
    pub upload_budget_daily: u64,
    /// Monthly allowance in bytes, zero for unlimited.
    pub upload_budget_monthly: u64,
    /// At least one upload allowance has been reached.
    pub blocked: bool,
}

impl Report {
    /// Renders the UTC allowances and lifetime totals in binary units.
    #[must_use]
    pub fn human(&self) -> String {
        let limit = |n| {
            if n == 0 {
                "unlimited".into()
            } else {
                format_bytes(n)
            }
        };
        let ratio = self
            .ratio
            .map_or_else(|| "-".to_owned(), |v| format!("{v:.2}"));
        let state = if self.blocked {
            "Allowance reached"
        } else {
            "Within allowance"
        };
        format!(
            "Upload budgets (UTC)   {state}\n  Today        {} / {}\n  This month   {} / {}\n\nLifetime contribution\n  Uploaded     {}\n  Downloaded   {}\n  Ratio        {ratio}\n  Time seeding {}",
            format_bytes(self.daily_uploaded_bytes),
            limit(self.upload_budget_daily),
            format_bytes(self.monthly_uploaded_bytes),
            limit(self.upload_budget_monthly),
            format_bytes(self.uploaded_bytes),
            format_bytes(self.downloaded_bytes),
            format_duration(Some(self.seeding_seconds))
        )
    }
}
