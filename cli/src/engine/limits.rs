// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! One ledger per engine. Sample under the ledger lock so older samples can
//! never replace newer ones. Release it before acquiring the session hold.

use super::{Engine, accounting::Report, now_secs};
use crate::error::Result;
use std::sync::{PoisonError, atomic::Ordering};

impl Engine {
    pub(crate) fn accounting_report(&self) -> Result<Report> {
        self.sample_usage(false, true)
    }

    pub(super) fn sample_usage(&self, restore: bool, flush: bool) -> Result<Report> {
        let mut ledger = self
            .accounting
            .lock()
            .unwrap_or_else(PoisonError::into_inner);
        let now = now_secs();
        let settings = self.settings();
        for h in self.handles()? {
            let Ok(s) = h.status() else { continue };
            let id = s.info_hash.to_hex();
            let Some(record) = self.read_record(&id) else {
                continue;
            };
            let (up, time) = self.seeds.totals(&record, &id, &s);
            let down = u64::try_from(s.all_time_download).unwrap_or_default();
            let ms = u64::try_from(time.as_millis()).unwrap_or(u64::MAX);
            if restore {
                ledger.restore(&id, up, down, ms, now);
            } else {
                ledger.observe(&id, up, down, ms, now);
            }
        }
        let report = ledger.report(&settings, now);
        let limited = settings.upload_budget_daily != 0 || settings.upload_budget_monthly != 0;
        let saved = ledger.checkpoint(&self.home, flush || limited);
        let blocked = report.blocked || (limited && saved.is_err());
        self.seeds.budget_blocked.store(blocked, Ordering::SeqCst);
        drop(ledger);
        let mut held = self.vpn_held.lock().unwrap_or_else(PoisonError::into_inner);
        self.apply_hold(&mut held, self.vpn_blocked(), false);
        saved?;
        Ok(report)
    }

    pub(super) fn forget_usage(&self, id: &str) {
        let mut ledger = self
            .accounting
            .lock()
            .unwrap_or_else(PoisonError::into_inner);
        ledger.forget(id);
        if let Err(e) = ledger.save(&self.home) {
            crate::daemon_log!("saving statistics: {}", e.message);
        }
    }
}
