// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw get`: plain HTTP downloads, names, conflicts and resuming a `.part`.

mod common;

use common::{HttpServer, Page, TestHome};

fn body() -> Vec<u8> {
    (0..300_000u32).map(|i| (i % 251) as u8).collect()
}

#[test]
fn get_saves_names_and_refuses_to_overwrite() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    for path in ["/files/Big%20Buck.bin", "/files/Big%20Buck.bin?x=1"] {
        server.add(path, Page::new("application/octet-stream", body()));
    }
    server.add(
        "/dl",
        Page::new(
            "application/pdf\r\nContent-Disposition: attachment; filename=\"../report.pdf\"",
            b"%PDF-1.4".to_vec(),
        ),
    );
    let dir = tempfile::tempdir().unwrap();
    let d = dir.path().to_str().unwrap();

    let got = home.ok(&["get", &server.url("/files/Big%20Buck.bin?x=1"), "--dir", d]);
    assert_eq!(got["size_bytes"], 300_000, "{got}");
    assert_eq!(got["resumed_bytes"], 0);
    assert_eq!(
        std::fs::read(dir.path().join("Big Buck.bin")).unwrap(),
        body()
    );
    assert!(!dir.path().join("Big Buck.bin.part").exists());

    let (e, code) = home.err(&["get", &server.url("/files/Big%20Buck.bin"), "--dir", d]);
    assert_eq!(code, 8, "{e}");
    home.ok(&[
        "get",
        &server.url("/files/Big%20Buck.bin"),
        "--dir",
        d,
        "--overwrite",
    ]);

    let named = home.ok(&["get", &server.url("/dl"), "--save-dir", d]);
    assert_eq!(
        named["path"],
        dir.path().join("report.pdf").to_str().unwrap(),
        "{named}"
    );
    let renamed = home.ok(&["fetch", &server.url("/dl"), "-d", d, "--name", "mine.pdf"]);
    assert!(renamed["path"].as_str().unwrap().ends_with("mine.pdf"));

    // The default folder is the save_dir setting.
    home.ok(&["settings", "set", "save_dir", d]);
    let (_, code) = home.err(&["get", &server.url("/dl")]);
    assert_eq!(code, 8, "report.pdf is already in save_dir");

    assert_eq!(home.err(&["get", &server.url("/missing"), "--dir", d]).1, 6);
    assert_eq!(home.err(&["get", "ftp://example.com/x", "--dir", d]).1, 5);
    home.fw(&["get", &server.url("/dl"), "--dir", d, "--overwrite"])
        .assert()
        .success()
        .stdout(predicates::str::contains("saved:"));
}

#[test]
fn an_interrupted_get_resumes_from_its_part_file() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    server.add("/big.bin", Page::new("application/octet-stream", body()));
    let dir = tempfile::tempdir().unwrap();
    std::fs::write(dir.path().join("big.bin.part"), &body()[..120_000]).unwrap();

    let got = home.ok(&[
        "get",
        &server.url("/big.bin"),
        "--dir",
        dir.path().to_str().unwrap(),
    ]);
    assert_eq!(got["resumed_bytes"], 120_000, "{got}");
    assert_eq!(got["size_bytes"], 300_000);
    assert_eq!(std::fs::read(dir.path().join("big.bin")).unwrap(), body());
    let hits = server.hits.lock().unwrap().clone();
    assert_eq!(
        hits.len(),
        2,
        "one request for the name, one for the rest: {hits:?}"
    );
}

#[test]
fn torrent_urls_that_are_not_torrents_point_to_get() {
    let home = TestHome::new();
    home.start();
    let server = HttpServer::start();
    server.add(
        "/a.zip",
        Page::new("application/zip", b"PK\x03\x04".to_vec()),
    );
    let (e, code) = home.err(&["download", &server.url("/a.zip")]);
    assert_eq!(code, 5);
    assert!(e["hint"].as_str().unwrap().contains("fw get"), "{e}");
}
