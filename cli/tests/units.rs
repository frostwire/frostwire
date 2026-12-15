// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Sizes, rates and durations.

use frostwire::units::{format_bytes, format_duration, format_rate, parse_bool, parse_size};

#[test]
fn bytes_are_formatted_with_binary_units() {
    assert_eq!(format_bytes(1024), "1.0 KiB");
    assert_eq!(format_bytes(1024 * 1024 * 1024 * 3), "3.0 GiB");
    assert_eq!(format_bytes(u64::MAX), "16.0 EiB");
}

#[test]
fn rates_and_durations_read_well() {
    assert_eq!(format_rate(1), "1 B/s");
    assert_eq!(format_duration(Some(0)), "0s");
    assert_eq!(format_duration(Some(3600)), "1h00m");
    assert_eq!(format_duration(Some(86_400)), "1d00h");
}

#[test]
fn sizes_parse_with_every_suffix() {
    for (text, want) in [
        ("0", 0),
        ("none", 0),
        ("1b", 1),
        ("2KB", 2048),
        ("2kib", 2048),
        ("3 m", 3 << 20),
        ("1g", 1 << 30),
        ("1T", 1 << 40),
        ("0.5k", 512),
        ("10M/s", 10 << 20),
    ] {
        assert_eq!(parse_size(text).unwrap(), want, "{text}");
    }
}

#[test]
fn bad_sizes_are_refused_with_a_hint() {
    for text in ["", "k", "1.2.3M", "abc", "1e9", "99999999999T", "1.5"] {
        let e = parse_size(text).unwrap_err();
        assert!(e.hint.is_some(), "{text}");
    }
}

#[test]
fn bools_accept_the_usual_words() {
    for t in ["true", "YES", "on", "1"] {
        assert!(parse_bool(t).unwrap());
    }
    for t in ["false", "No", "OFF", "0"] {
        assert!(!parse_bool(t).unwrap());
    }
    assert!(parse_bool("2").is_err());
}

#[test]
fn network_names_and_peer_flags() {
    use frostwire::network::NetworkMode;
    use frostwire::peers::{sources, transport, valid_tracker};
    for m in [
        NetworkMode::Mixed,
        NetworkMode::I2pOnly,
        NetworkMode::ClearnetOnly,
    ] {
        assert_eq!(NetworkMode::parse(m.name()).unwrap(), m);
    }
    assert_eq!(transport(1 << 16), "i2p");
    assert_eq!(transport(1 << 18 | 1 << 20), "ssl, encrypted");
    assert_eq!(sources(4 | 8 | 16), vec!["pex", "lsd", "resume"]);
    assert!(!valid_tracker("http://host/with space"));
    assert!(!valid_tracker(&format!("http://h/{}", "a".repeat(3000))));
}
