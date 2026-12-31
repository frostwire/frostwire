// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! First-run sharing choices are independent and committed together.
use frostwire::{output::Style, paths::Home, settings::Settings, setup::configure};

const PLAIN: Style = Style { color: false };

#[test]
fn every_sharing_combination_survives_another_launch() {
    for seed in 1..=3 {
        for list in [true, false] {
            let dir = tempfile::tempdir().unwrap();
            let home = Home::at(dir.path());
            let answers = format!("{seed}\n{}\ns\n", if list { "YES" } else { "no" });
            let mut out = Vec::new();
            assert!(configure(&home, answers.as_bytes(), &mut out, PLAIN).unwrap());
            assert!(!out.contains(&27));
            let s = Settings::load(&home).unwrap();
            assert_eq!(s.seeding, seed != 1);
            assert_eq!(s.seed_time_limit, if seed == 2 { 86400 } else { 0 });
            assert_eq!(s.seed_ratio_limit.milli(), if seed == 2 { 1000 } else { 0 });
            assert_eq!(s.icebridge.share_seeding, Some(list));
            assert_eq!(s.icebridge.enabled, None);
            assert!(!configure(&home, &b""[..], Vec::new(), PLAIN).unwrap());
        }
    }
}

#[test]
fn editing_replaces_both_answers_and_enter_keeps_sharing_off() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    let mut out = Vec::new();
    assert!(
        configure(
            &home,
            &b"wrong\n2\ny\ne\n\n\n\n"[..],
            &mut out,
            Style { color: true }
        )
        .unwrap()
    );
    assert!(out.contains(&27));
    assert!(String::from_utf8(out).unwrap().contains("Please choose"));
    let s = Settings::load(&home).unwrap();
    assert!(!s.seeding);
    assert_eq!(s.icebridge.share_seeding, Some(false));
    assert_eq!(s.seed_time_limit, 0);
}

#[test]
fn cancellation_or_eof_leaves_no_partial_settings_and_upgrades_skip_setup() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    for input in ["q\n", "2\n", "3\ny\nQ\n"] {
        assert!(configure(&home, input.as_bytes(), Vec::new(), PLAIN).is_err());
        assert!(!home.settings_file().exists());
    }
    std::fs::create_dir(home.transfers_dir()).unwrap();
    assert!(!configure(&home, &b""[..], Vec::new(), PLAIN).unwrap());
}

mod common;

#[test]
fn unattended_setup_never_enables_automatic_listing_or_unlimited_seeding() {
    for args in [
        &["i2p", "stop"][..],
        &["icebridge", "stop"],
        &["settings", "set", "reports", "off"],
        &["settings", "reset", "--all"],
    ] {
        let home = common::TestHome::bare();
        home.ok(args);
        let s = Settings::load(&Home::at(home.path())).unwrap();
        assert_eq!(s.icebridge.share_seeding, Some(false), "{args:?}");
        assert_eq!(s.seed_ratio_limit.milli(), 1000);
        assert_eq!(s.seed_time_limit, 86400);
    }
}

#[test]
fn an_identity_created_by_the_new_cli_is_not_an_upgrade() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    std::fs::write(home.identity_file(), b"existing").unwrap();
    assert!(!configure(&home, &b""[..], Vec::new(), PLAIN).unwrap());
    std::fs::write(home.root().join("icebridge.recorded"), b"").unwrap();
    assert!(configure(&home, &b"1\nn\ns\n"[..], Vec::new(), PLAIN).unwrap());
}
