// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Magnet links.

use frostwire::magnet::{
    MAX_MAGNET_LEN, Magnet, base32_decode, hex, parse_info_hash, percent_decode, percent_encode,
};

const V1: &str = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
const V2: &str = "72ead223f1b6c6f2821aadf399453dabc8f9e0e4d73e6c87544450f4abc006a2";

#[test]
fn a_full_magnet_link_is_read() {
    let text = format!(
        "MAGNET:?xt=urn:btih:{}&xt=urn:btmh:1220{V2}&dn=My+File&xl=1234&tr=udp%3A%2F%2Fa%3A1&tr.1=udp%3A%2F%2Fb%3A2&tr=udp%3A%2F%2Fa%3A1&ws=http%3A%2F%2Fw%2Ff&x.pe=10.0.0.1%3A6881&unknown=1",
        V1.to_uppercase()
    );
    let m = Magnet::parse(&text).unwrap();
    assert_eq!(m.info_hash_v1.as_deref(), Some(V1));
    assert_eq!(m.info_hash_v2.as_deref(), Some(V2));
    assert_eq!(m.name.as_deref(), Some("My File"));
    assert_eq!(m.size, Some(1234));
    assert_eq!(m.trackers, vec!["udp://a:1", "udp://b:2"]);
    assert_eq!(m.web_seeds, vec!["http://w/f"]);
    assert_eq!(m.peers, vec!["10.0.0.1:6881"]);
    assert_eq!(m.id(), V1);
    assert_eq!(Magnet::parse(&m.to_uri()).unwrap(), m);
}

#[test]
fn a_v2_only_magnet_uses_the_v2_hash_as_id() {
    let m = Magnet::parse(&format!("magnet:?xt=urn:btmh:1220{V2}")).unwrap();
    assert_eq!(m.id(), V2);
    assert!(m.info_hash_v1.is_none());
}

#[test]
fn broken_magnets_are_refused() {
    for text in [
        "",
        "magnet:",
        "magnet:?",
        "magnet:?xt=urn:btih:123",
        "magnet:?xt=urn:btmh:1220abcd",
        &format!("magnet:?xt=urn:btih:{V2}"),
        "magnet:?xt=urn:sha1:abc",
        "magnét:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a",
    ] {
        let e = Magnet::parse(text).unwrap_err();
        assert_eq!(e.code, frostwire::error::ErrorCode::InvalidInput, "{text}");
    }
    let long = format!("magnet:?xt=urn:btih:{V1}&dn={}", "a".repeat(MAX_MAGNET_LEN));
    assert!(Magnet::parse(&long).is_err());
}

#[test]
fn info_hashes_are_normalized() {
    assert_eq!(parse_info_hash(&V1.to_uppercase()).as_deref(), Some(V1));
    assert_eq!(parse_info_hash(V2).as_deref(), Some(V2));
    assert_eq!(
        parse_info_hash(" ynckhtqcwbtrnjiv4wnae52sjuqczo5c ")
            .unwrap()
            .len(),
        40
    );
    assert!(parse_info_hash("g".repeat(40).as_str()).is_none());
    assert!(parse_info_hash("1".repeat(32).as_str()).is_none());
}

#[test]
fn base32_and_hex_helpers() {
    assert_eq!(base32_decode("").unwrap(), b"");
    assert_eq!(base32_decode("MY").unwrap(), b"f");
    assert!(base32_decode("M").is_none());
    assert_eq!(hex(&[]), "");
}

#[test]
fn percent_coding_round_trips() {
    for s in ["", "a b", "ü/ñ?&=", "100%", "+"] {
        assert_eq!(percent_decode(&percent_encode(s)), s);
    }
    assert_eq!(percent_decode("%"), "%");
    assert_eq!(percent_decode("%4"), "%4");
    assert_eq!(percent_decode("%ff%fe"), "\u{fffd}\u{fffd}");
}
