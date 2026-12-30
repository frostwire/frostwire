// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw get`: plain HTTP downloads, names, conflicts and resuming a `.part`.

mod common;

use common::{HttpServer, Page, TestHome};
use std::io::{BufRead, BufReader, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::sync::atomic::{AtomicUsize, Ordering};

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
    assert_eq!(parts(dir.path()).len(), 0);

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

/// A page that says which version it is.
fn version(etag: &str, body: Vec<u8>) -> Page {
    let headers = format!("application/octet-stream\r\nETag: \"{etag}\"");
    Page::new(&headers, body)
}

/// Serves version 1 of [`body`] at `path` and hangs up after 120,000 bytes of it. Returns the
/// partial file.
fn interrupt(home: &TestHome, server: &HttpServer, path: &str, dir: &Path) -> PathBuf {
    let page = Page {
        cut: Some(120_000),
        ..version("1", body())
    };
    server.add(path, page);
    let (e, code) = home.err(&["get", &server.url(path), "--dir", dir.to_str().unwrap()]);
    assert_eq!(code, 6, "{e}");
    let part = parts(dir).pop().unwrap();
    assert_eq!(std::fs::metadata(&part).unwrap().len(), 120_000);
    part
}

/// The partial files in `dir`.
fn parts(dir: &Path) -> Vec<PathBuf> {
    std::fs::read_dir(dir)
        .unwrap()
        .map(|entry| entry.unwrap().path())
        .filter(|path| path.extension().is_some_and(|e| e == "part"))
        .collect()
}

#[test]
fn a_partial_file_is_not_continued_with_another_file() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    let other: Vec<u8> = body().iter().map(|b| b ^ 0xff).collect();
    server.add("/2/big.bin", version("1", other.clone()));
    for (path, same_link) in [("/2/big.bin", false), ("/1/big.bin", true)] {
        let dir = tempfile::tempdir().unwrap();
        interrupt(&home, &server, "/1/big.bin", dir.path());
        if same_link {
            server.add(path, version("2", other.clone()));
        }
        let got = home.ok(&[
            "get",
            &server.url(path),
            "--dir",
            dir.path().to_str().unwrap(),
        ]);
        assert_eq!(got["resumed_bytes"], 0, "{got}");
        let saved = std::fs::read(dir.path().join("big.bin")).unwrap();
        assert!(saved == other, "{path} is mixed from two files");
    }
}

#[test]
fn a_partial_file_that_is_complete_or_too_long_does_not_fail_for_ever() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    for (extra, resumed) in [(0, 300_000), (5, 0)] {
        let dir = tempfile::tempdir().unwrap();
        let part = interrupt(&home, &server, "/big.bin", dir.path());
        let mut all = body();
        all.resize(all.len() + extra, 0);
        std::fs::write(part, all).unwrap();
        server.add("/big.bin", version("1", body()));
        server.hits.lock().unwrap().clear();
        let got = home.ok(&[
            "get",
            &server.url("/big.bin"),
            "--dir",
            dir.path().to_str().unwrap(),
        ]);
        assert_eq!(got["resumed_bytes"], resumed, "{got}");
        assert_eq!(server.hits.lock().unwrap().len(), 1);
        assert_eq!(std::fs::read(dir.path().join("big.bin")).unwrap(), body());
        assert_eq!(parts(dir.path()).len(), 0);
    }
}

/// Answers a range with `partial`, and everything else with the ten digits, of which the first
/// answer sends only four. Returns its port and the number of ranges asked for.
fn digits_server(partial: &'static str) -> (u16, Arc<AtomicUsize>) {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    let ranges = Arc::new(AtomicUsize::new(0));
    let count = Arc::clone(&ranges);
    std::thread::spawn(move || {
        for (i, mut s) in listener.incoming().flatten().enumerate() {
            let asked = BufReader::new(&s)
                .lines()
                .map_while(Result::ok)
                .take_while(|line| !line.is_empty())
                .filter(|line| line.to_ascii_lowercase().starts_with("range: bytes=4-"))
                .count();
            count.fetch_add(asked, Ordering::SeqCst);
            let answer = match (asked, i) {
                (0, 0) => "200 OK\r\nContent-Length: 10\r\nETag: \"1\"\r\n\r\n0123",
                (0, _) => {
                    "200 OK\r\nContent-Length: 10\r\nETag: \"1\"\r\nAccept-Ranges: bytes\r\n\r\n0123456789"
                }
                _ => partial,
            };
            let _ = write!(s, "HTTP/1.1 {answer}");
        }
    });
    (port, ranges)
}

#[test]
fn only_the_missing_rest_of_the_same_file_is_appended() {
    let home = TestHome::bare();
    for (partial, resumed) in [
        (
            "206 OK\r\nContent-Range: bytes 4-9/10\r\nContent-Length: 6\r\n\r\n456789",
            4,
        ),
        (
            "206 OK\r\nContent-Range: bytes 0-5/10\r\nContent-Length: 6\r\n\r\n012345",
            0,
        ),
        (
            "206 OK\r\nContent-Range: bytes 4-9/20\r\nContent-Length: 6\r\n\r\nabcdef",
            0,
        ),
        (
            "206 OK\r\nContent-Range: bytes 4-9/10\r\nETag: \"2\"\r\nContent-Length: 6\r\n\r\nabcdef",
            0,
        ),
        ("416 No\r\nContent-Length: 0\r\n\r\n", 0),
    ] {
        let (port, ranges) = digits_server(partial);
        let dir = tempfile::tempdir().unwrap();
        let url = format!("http://127.0.0.1:{port}/ten.txt");
        let args = ["get", &url, "--dir", dir.path().to_str().unwrap()];
        home.err(&args);
        let got = home.ok(&args);
        assert_eq!(got["resumed_bytes"], resumed, "{partial}: {got}");
        assert_eq!(ranges.load(Ordering::SeqCst), 1, "{partial}");
        let saved = std::fs::read_to_string(dir.path().join("ten.txt")).unwrap();
        assert_eq!(saved, "0123456789", "{partial}");
    }
}

/// Most file systems allow names of 255 bytes; this one has 250.
#[test]
fn a_long_name_leaves_room_for_the_partial_file() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    server.add("/x", version("1", body()));
    let dir = tempfile::tempdir().unwrap();
    let name = "é".repeat(125);
    let folder = dir.path().to_str().unwrap();
    home.ok(&["get", &server.url("/x"), "--dir", folder, "--name", &name]);
    assert!(dir.path().join(name).is_file());
}

#[test]
fn an_interrupted_get_resumes_from_its_part_file() {
    let home = TestHome::bare();
    let server = HttpServer::start();
    let dir = tempfile::tempdir().unwrap();
    let url = server.url("/big.bin");
    interrupt(&home, &server, "/big.bin", dir.path());
    server.hits.lock().unwrap().clear();
    server.add("/big.bin", version("1", body()));

    let got = home.ok(&["get", &url, "--dir", dir.path().to_str().unwrap()]);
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
    use std::io::Read;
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
    assert_eq!(parts(dir.path()).len(), 1);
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

    let folder = downloads.join("FrostWire/data.bin");
    std::fs::create_dir_all(&folder).unwrap();
    let (error, code) = home.err(&["get", &url, "--overwrite"]);
    assert_eq!(code, 7, "{error}");
    assert!(folder.is_dir());
}
