// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Preservation waits for verified content before allowing seeding or automatic listing.

mod common;

use common::{TestHome, wait_until};
use frostwire::magnet::hex;
use sha2::{Digest, Sha256};
use std::time::Duration;

const LIMITS: &[&str] = &[
    "--min-seeds",
    "5",
    "--max-upload",
    "2G",
    "--duration",
    "30d",
    "--timeout",
    "30",
];

#[test]
fn invalid_bounds_and_hash_are_rejected_before_contacting_an_engine() {
    let home = TestHome::bare();
    for (seeds, upload, duration, hash) in [
        ("0", "1G", "30d", "0".repeat(64)),
        ("1", "unlimited", "30d", "0".repeat(64)),
        ("1", "1G", "0", "0".repeat(64)),
        ("1", "1G", "30d", "x".repeat(64)),
        ("1", "1G", "30d", "0".repeat(40)),
    ] {
        let (_, code) = home.err(&[
            "preserve",
            &"b".repeat(40),
            "--min-seeds",
            seeds,
            "--max-upload",
            upload,
            "--duration",
            duration,
            "--sha256",
            &hash,
        ]);
        assert_eq!(code, 2);
    }
}

#[test]
fn verified_copy_seeds_and_a_duplicate_cannot_overwrite_its_policy() {
    let source = TestHome::new();
    source.start();
    let file = source.path().join("sample.bin");
    let payload = b"Preserve this open sample.";
    std::fs::write(&file, payload).unwrap();
    let created = source.ok(&[
        "create-torrent",
        file.to_str().unwrap(),
        "--no-default-trackers",
        "--seed",
    ]);
    let torrent = created["created"]["torrent_file"].as_str().unwrap();
    let id = created["created"]["info"]["id"].as_str().unwrap();
    let peer = format!("127.0.0.1:{}", source.listen_port());
    assert!(wait_until(Duration::from_secs(20), || source
        .ok(&["show", id])["state"]
        == "seeding"));
    let receiver = TestHome::new();
    receiver.start();
    let hash = hex(&Sha256::digest(payload)).to_ascii_uppercase();
    let mut args = vec!["preserve", torrent, "--peer", &peer, "--sha256", &hash];
    args.extend_from_slice(LIMITS);
    let data = receiver.ok(&args);
    assert_eq!(data["waited"], true);
    assert_eq!(data["transfer"]["id"], id);
    let sharing = &data["transfer"]["sharing"];
    assert_eq!(sharing["no_seed"], false);
    assert_eq!(sharing["publish"], false);
    assert_eq!(sharing["min_seeds"], 5);
    assert_eq!(sharing["byte_limit"], 2_u64 << 30);
    assert!(sharing["deadline"].as_u64().unwrap() > 0);
    assert_eq!(
        std::fs::read(receiver.path().join("downloads/sample.bin")).unwrap(),
        payload
    );
    assert!(wait_until(Duration::from_secs(20), || receiver
        .ok(&["show", id])["state"]
        == "seeding"));
    let (_, code) = receiver.err(&args);
    assert_eq!(code, 8);
    assert_eq!(receiver.ok(&["show", id])["sharing"]["no_seed"], false);
}

#[test]
fn publisher_mismatch_or_ambiguous_content_never_enables_seeding() {
    for multiple in [false, true] {
        let home = TestHome::new();
        let dir = home.path().join("downloads");
        let folder = dir.join("collection");
        std::fs::create_dir_all(&folder).unwrap();
        let file = dir.join("one.bin");
        std::fs::write(&file, b"one").unwrap();
        std::fs::write(folder.join("a"), b"one").unwrap();
        std::fs::write(folder.join("b"), b"two").unwrap();
        let path = if multiple { &folder } else { &file };
        let created = home.ok(&[
            "create-torrent",
            path.to_str().unwrap(),
            "--no-default-trackers",
        ]);
        let torrent = created["created"]["torrent_file"].as_str().unwrap();
        let id = created["created"]["info"]["id"].as_str().unwrap();
        home.start();
        let hash = "0".repeat(64);
        let mut args = vec!["preserve", torrent, "--sha256", &hash, "--publish"];
        args.extend_from_slice(LIMITS);
        let (error, code) = home.err(&args);
        assert_eq!(code, 5, "{error}");
        assert!(error["message"].as_str().unwrap().contains("SHA-256"));
        assert!(wait_until(Duration::from_secs(10), || home
            .ok(&["show", id])["stop_reason"]
            == "no_seed"));
        assert_eq!(home.ok(&["show", id])["sharing"]["publish"], false);
        assert!(file.exists());
    }
}

#[test]
fn a_timeout_leaves_an_unpublished_download_that_will_stop_at_completion() {
    let home = TestHome::new();
    home.start();
    let id = "b".repeat(40);
    let (_, code) = home.err(&[
        "preserve",
        &id,
        "--min-seeds",
        "3",
        "--max-upload",
        "600M",
        "--duration",
        "1d",
        "--publish",
        "--timeout",
        "0",
    ]);
    assert_eq!(code, 9);
    let t = home.ok(&["show", &id]);
    assert_eq!(t["sharing"]["no_seed"], true);
    assert_eq!(t["sharing"]["publish"], false);
    assert!(t["sharing"]["deadline"].is_null());
}

#[test]
fn explicit_publication_is_bounded_by_the_wall_clock_deadline() {
    let home = TestHome::new();
    let file = home.path().join("downloads/data.bin");
    std::fs::create_dir_all(file.parent().unwrap()).unwrap();
    std::fs::write(&file, b"Data").unwrap();
    let created = home.ok(&[
        "create-torrent",
        file.to_str().unwrap(),
        "--no-default-trackers",
    ]);
    home.start();
    let data = home.ok(&[
        "preserve",
        created["created"]["torrent_file"].as_str().unwrap(),
        "--min-seeds",
        "3",
        "--max-upload",
        "10M",
        "--duration",
        "2s",
        "--publish",
        "--timeout",
        "20",
    ]);
    let t = &data["transfer"];
    let id = t["id"].as_str().unwrap();
    assert_eq!(t["sharing"]["publish"], true);
    assert!(wait_until(Duration::from_secs(12), || home
        .ok(&["show", id])["stop_reason"]
        == "deadline"));
    assert!(file.exists());
}
