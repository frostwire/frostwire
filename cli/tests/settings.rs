// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Settings: keys, parsing, persistence.

use frostwire::error::ErrorCode;
use frostwire::paths::Home;
use frostwire::settings::{KEYS, Settings};

#[test]
fn every_key_can_be_read_set_and_reset() {
    let mut s = Settings::default();
    for k in KEYS {
        let before = s.get(k.name).unwrap();
        let value = match k.kind {
            "path" => "/tmp/fw-x".to_string(),
            "bytes_per_second" | "bytes" => "1K".to_string(),
            "ratio" => "1.5".to_string(),
            "duration" => "7d".to_string(),
            "port" => "1234".to_string(),
            "count" => "7".to_string(),
            "engines" => "nyaa,apibay".to_string(),
            "network" => "i2p".to_string(),
            "router" => "external".to_string(),
            "bool" => (!before.as_bool().unwrap()).to_string(),
            _ => "127.0.0.2:0".to_string(),
        };
        s.set(k.name, &value).unwrap();
        assert_ne!(s.get(k.name).unwrap(), before, "{}", k.name);
        s.reset_key(k.name).unwrap();
        assert_eq!(s.get(k.name).unwrap(), before, "{}", k.name);
    }
}

#[test]
fn bad_values_and_unknown_keys_are_refused() {
    let mut s = Settings::default();
    assert_eq!(s.set("nope", "1").unwrap_err().code, ErrorCode::NotFound);
    assert_eq!(s.get("nope").unwrap_err().code, ErrorCode::NotFound);
    assert_eq!(s.reset_key("nope").unwrap_err().code, ErrorCode::NotFound);
    for (k, v) in [
        ("save_dir", " "),
        ("i2p.host", ""),
        ("max_connections", "-1"),
        ("i2p.port", "x"),
        ("dht", "maybe"),
        ("upload_limit", "fast"),
        ("upload_budget_daily", "1M/s"),
        ("upload_budget_monthly", "-1"),
        ("seed_bytes_limit", "0.00001K"),
        ("search.engines", "nope"),
        ("search.engines", ","),
        ("search.web", "maybe"),
        ("i2p.default_network", "tor"),
        ("i2p.router", "tor"),
        ("i2p.reseed", "maybe"),
        ("i2p.share", "unlimited"),
        ("i2p.share", "lots"),
    ] {
        assert_eq!(
            s.set(k, v).unwrap_err().code,
            ErrorCode::InvalidInput,
            "{k}={v}"
        );
    }
}

#[test]
fn relative_save_dirs_become_absolute() {
    let mut s = Settings::default();
    s.set("save_dir", "rel/dir").unwrap();
    assert!(s.save_dir.is_absolute());
}

#[test]
fn settings_persist_and_partial_files_get_defaults() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path().join("home"));
    let mut s = Settings::default();
    s.set("download_limit", "3M").unwrap();
    s.set("upload_budget_daily", "2.5G").unwrap();
    s.set("upload_budget_monthly", "40GiB").unwrap();
    s.set("seed_bytes_limit", "1T").unwrap();
    s.save(&home).unwrap();
    let saved = Settings::load(&home).unwrap();
    assert_eq!(saved.upload_budget_daily, 5 << 29);
    assert_eq!(saved.upload_budget_monthly, 40 << 30);
    assert_eq!(saved.seed_bytes_limit, 1 << 40);
    assert_eq!(Settings::load(&home).unwrap().download_limit, 3 << 20);
    std::fs::write(home.settings_file(), br#"{"dht": false}"#).unwrap();
    let partial = Settings::load(&home).unwrap();
    assert!(!partial.dht);
    assert_eq!(partial.upload_budget_daily, 0);
    assert_eq!(partial.upload_budget_monthly, 0);
    assert_eq!(partial.seed_bytes_limit, 0);
    assert_eq!(partial.i2p.port, 7656);
    std::fs::write(home.settings_file(), b"{broken").unwrap();
    let e = Settings::load(&home).unwrap_err();
    assert_eq!(e.code, ErrorCode::InvalidInput);
    assert!(e.hint.unwrap().contains("reset"));
}

#[cfg(unix)]
#[test]
fn the_settings_file_is_private() {
    use std::os::unix::fs::PermissionsExt;
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    Settings::default().save(&home).unwrap();
    let mode = std::fs::metadata(home.settings_file())
        .unwrap()
        .permissions()
        .mode();
    assert_eq!(mode & 0o777, 0o600);
}
