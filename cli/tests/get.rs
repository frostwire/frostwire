// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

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

#[test]
fn a_body_that_ends_short_keeps_the_part_for_later() {
    use std::io::{Read, Write};
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        for mut s in listener.incoming().flatten() {
            let mut buf = [0u8; 2048];
            let _ = s.read(&mut buf);
            let _ = s.write_all(
                b"HTTP/1.1 200 OK\r\nContent-Length: 1000\r\nConnection: close\r\n\r\nonly this much",
            );
        }
    });
    let home = TestHome::bare();
    let dir = tempfile::tempdir().unwrap();
    let url = format!("http://127.0.0.1:{port}/cut.bin");
    let (e, code) = home.err(&["get", &url, "--dir", dir.path().to_str().unwrap()]);
    assert_eq!(code, 6, "{e}");
    assert!(e["hint"].as_str().unwrap().contains("again"), "{e}");
    assert!(dir.path().join("cut.bin.part").exists());
    assert!(!dir.path().join("cut.bin").exists());
}

#[test]
fn names_from_headers() {
    use frostwire::fetch::{disposition_name, file_name, safe_file_name};
    assert_eq!(
        disposition_name("attachment; filename*=UTF-8''%E2%82%AC%20rates.txt").as_deref(),
        Some("€ rates.txt")
    );
    assert_eq!(
        disposition_name("attachment; filename*=UTF-8''; filename=\"b.txt\"").as_deref(),
        Some("b.txt"),
        "an empty filename* falls back to filename"
    );
    assert_eq!(disposition_name("attachment; filename=\"\""), None);
    assert_eq!(file_name("https://h.example", None), "download");
    assert_eq!(file_name("https://h.example/a/b/", None), "b");
    assert_eq!(safe_file_name("con:tr<o>l?.txt. "), "control.txt");
    assert_eq!(
        safe_file_name(&"n".repeat(500)).len(),
        frostwire::fetch::MAX_NAME_CHARS
    );
}

#[test]
fn default_download_directories() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    server.add("/data.bin", Page::new("application/octet-stream", body()));
    server.add("/meta", Page::new("application/x-bittorrent\r\nContent-Disposition: attachment; filename=\"test.torrent\"", body()));
    let downloads = home.path().join("Downloads");
    home.ok(&["get", &server.url("/data.bin")]);
    assert!(downloads.join("FrostWire/data.bin").is_file());
    home.ok(&["get", &server.url("/meta")]);
    assert!(downloads.join("Torrents/test.torrent").is_file());
    home.ok(&[
        "get",
        &server.url("/meta"),
        "--dir",
        home.path().to_str().unwrap(),
    ]);
    assert!(home.path().join("test.torrent").is_file());
}

#[test]
fn unavailable_download_folders_report_io_errors_without_falling_back() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    server.add("/data.bin", Page::new("application/octet-stream", body()));
    let downloads = home.path().join("Downloads");
    std::fs::create_dir(&downloads).unwrap();
    let blocked = downloads.join("Torrents");
    std::fs::write(&blocked, b"keep me").unwrap();
    let url = server.url("/data.bin");
    let (error, code) = home.err(&["get", &url, "--name", "album.TORRENT"]);
    assert_eq!(code, 7, "{error}");
    assert!(!downloads.join("FrostWire/album.TORRENT").exists());
    let (error, code) = home.err(&["create-torrent", blocked.to_str().unwrap()]);
    assert_eq!(code, 7, "{error}");
    assert_eq!(std::fs::read(blocked).unwrap(), b"keep me");

    let folder = downloads.join("FrostWire");
    std::fs::create_dir_all(folder.join("data.bin.part")).unwrap();
    let (error, code) = home.err(&["get", &url]);
    assert_eq!(code, 7, "{error}");
    assert!(!folder.join("data.bin").exists());
}
