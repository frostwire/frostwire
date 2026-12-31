// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Local contribution accounting and UTC upload windows.

use frostwire::engine::accounting::{Ledger, Report};
use frostwire::paths::Home;
use frostwire::settings::Settings;

const DAY: u64 = 86_400;

#[test]
fn restart_removal_and_readding_keep_lifetime_totals_without_double_counting() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    let mut l = Ledger::load(&home).unwrap();
    let settings = Settings::default();
    l.restore("existing", 10, 40, 1000, 1);
    l.observe("existing", 12, 40, 1300, 2);
    l.observe("new", 8, 0, 0, 2);
    l.save(&home).unwrap();
    let mut l = Ledger::load(&home).unwrap();
    l.restore("existing", 12, 40, 1300, 4);
    l.restore("new", 9, 0, 0, 4);
    let r = l.report(&settings, 4);
    assert_eq!(
        (r.uploaded_bytes, r.downloaded_bytes, r.daily_uploaded_bytes),
        (21, 40, 11)
    );
    l.forget("existing");
    l.save(&home).unwrap();
    let mut l = Ledger::load(&home).unwrap();
    l.observe("existing", 3, 8, 700, 5);
    let r = l.report(&settings, 5);
    assert_eq!(
        (r.uploaded_bytes, r.downloaded_bytes, r.seeding_seconds),
        (24, 48, 2)
    );
    assert_eq!(r.daily_uploaded_bytes, 14);
    assert_eq!(r.ratio, Some(0.5));
    assert!(r.human().contains("0.50"));
    let json = serde_json::to_string(&r).unwrap();
    assert!(!json.contains("existing"));
    assert_eq!(serde_json::from_str::<Report>(&json).unwrap(), r);
}

#[test]
fn budgets_reset_independently_on_the_utc_calendar_even_without_a_new_sample() {
    let settings = Settings {
        upload_budget_daily: 10,
        upload_budget_monthly: 15,
        ..Settings::default()
    };
    let mut l = Ledger::default();
    // January 30 and 31, 1970.
    l.observe("a", 4, 0, 0, 30 * DAY - 1);
    l.observe("b", 6, 0, 0, 30 * DAY - 1);
    let r = l.report(&settings, 30 * DAY - 1);
    assert!(r.blocked);
    assert_eq!(r.ratio, None);
    let r = l.report(&settings, 30 * DAY);
    assert!(!r.blocked);
    assert_eq!((r.daily_uploaded_bytes, r.monthly_uploaded_bytes), (0, 10));
    l.observe("b", 11, 0, 0, 30 * DAY);
    assert!(l.report(&settings, 30 * DAY).blocked);
    // A clock adjustment must not refill the budget.
    assert!(l.report(&settings, 29 * DAY).blocked);
    assert!(!l.report(&Settings::default(), 30 * DAY).blocked);
    let r = l.report(&settings, 31 * DAY);
    assert_eq!((r.daily_uploaded_bytes, r.monthly_uploaded_bytes), (0, 0));
    assert!(!r.blocked);
    assert_eq!(r.uploaded_bytes, 15);
    l.observe("a", 6, 0, 0, 31 * DAY);
    assert_eq!(l.report(&settings, 31 * DAY).monthly_uploaded_bytes, 2);
}

#[test]
fn a_native_counter_reset_restarts_only_its_baseline() {
    let mut l = Ledger::default();
    l.observe("a", 30, 40, 1000, 0);
    l.observe("a", 0, 41, 1000, 1);
    l.observe("a", 4, 42, 1000, 2);
    let r = l.report(&Settings::default(), 2);
    assert_eq!((r.uploaded_bytes, r.downloaded_bytes), (34, 42));
    assert_eq!(r.monthly_uploaded_bytes, 34);
    assert!(r.human().contains("unlimited"));
}

#[test]
fn a_damaged_ledger_is_not_a_fresh_allowance() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    std::fs::write(home.root().join("accounting.json"), b"{}").unwrap();
    assert!(Ledger::load(&home).is_err());
}
