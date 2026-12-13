// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Classifying what `fw download` is given.

use frostwire::error::ErrorCode;
use frostwire::input::{DownloadSource, classify, parse_peer};

#[test]
fn every_kind_of_source_is_recognized() {
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("x.torrent");
    std::fs::write(&file, b"d4:infod4:name1:xee").unwrap();
    assert_eq!(
        classify(file.to_str().unwrap()).unwrap().kind(),
        "torrent_file"
    );
    assert_eq!(
        classify("HTTPS://example.com/a.torrent").unwrap().kind(),
        "url"
    );
    assert_eq!(classify("http://example.com/a").unwrap().kind(), "url");
    let DownloadSource::Magnet(m) =
        classify("72ead223f1b6c6f2821aadf399453dabc8f9e0e4d73e6c87544450f4abc006a2").unwrap()
    else {
        panic!("a v2 hash is a magnet");
    };
    assert!(m.contains("urn:btmh:1220"));
    let DownloadSource::Magnet(m) = classify("YNCKHTQCWBTRNJIV4WNAE52SJUQCZO5C").unwrap() else {
        panic!("a base32 hash is a magnet");
    };
    assert!(m.contains("c344a3ce02b06716a515e59a0277524d202cbba2"));
}

#[test]
fn missing_files_and_garbage_are_not_found() {
    assert_eq!(
        classify("no-such.torrent").unwrap_err().code,
        ErrorCode::NotFound
    );
    assert_eq!(classify("   ").unwrap_err().code, ErrorCode::InvalidInput);
    assert_eq!(classify("ééééééééé").unwrap_err().code, ErrorCode::NotFound);
}

#[test]
fn peers_parse_and_bad_ones_fail() {
    assert_eq!(
        parse_peer(" host.example:51413 ").unwrap(),
        ("host.example".into(), 51413)
    );
    for bad in ["", ":1", "h:", "h:x", "h:70000", "a b:1", "[::1]"] {
        assert!(parse_peer(bad).is_err(), "{bad}");
    }
}
