// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw video` through telluride-rs against a local web server (the generic extractor).

mod common;

use common::{HttpServer, Page, TestHome, write_payload};
use predicates::prelude::*;

fn server_with_clip() -> (HttpServer, Vec<u8>) {
    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("clip.mp4");
    write_payload(&file, 300_000, 3);
    let bytes = std::fs::read(&file).unwrap();
    let server = HttpServer::start();
    server.add("/media/clip.mp4", Page::new("video/mp4", bytes.clone()));
    (server, bytes)
}

#[test]
fn video_info_reads_a_direct_media_url() {
    let (server, _) = server_with_clip();
    let home = TestHome::bare();
    let info = home.ok(&["video", "--info", &server.url("/media/clip.mp4")]);
    assert_eq!(info["title"], "clip");
    assert_eq!(info["extractor"], "generic");
    assert_ne!(info["formats"].as_array().unwrap().len(), 0);
    home.fw(&["video", "--info", &server.url("/media/clip.mp4")])
        .assert()
        .success()
        .stdout(predicate::str::contains("extractor generic"));
}

#[test]
fn video_download_saves_the_bytes() {
    let (server, bytes) = server_with_clip();
    let home = TestHome::bare();
    let out = home.path().join("videos");
    let got = home.ok(&[
        "video",
        "-d",
        out.to_str().unwrap(),
        &server.url("/media/clip.mp4"),
    ]);
    let file = std::path::PathBuf::from(got["file"].as_str().unwrap());
    assert!(file.starts_with(&out), "{got}");
    assert_eq!(std::fs::read(&file).unwrap(), bytes);
    assert_eq!(got["bytes"], bytes.len());
    assert_eq!(got["audio_only"], false);
    let human = home.path().join("again");
    home.fw(&[
        "video",
        "-d",
        human.to_str().unwrap(),
        &server.url("/media/clip.mp4"),
    ])
    .assert()
    .success()
    .stdout(predicate::str::contains("saved:"));
}

#[test]
fn video_errors() {
    let (server, _) = server_with_clip();
    let home = TestHome::bare();
    // A direct media URL is recognized by its extension alone; the 404 shows when downloading.
    let out = home.path().join("v");
    let (e, code) = home.err(&[
        "video",
        "-d",
        out.to_str().unwrap(),
        &server.url("/missing.mp4"),
    ]);
    assert_ne!(code, 0);
    assert!(e["code"].is_string(), "{e}");
    let (e, code) = home.err(&["video", "not a url"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("invalid_input", 5));
}

#[test]
fn the_saved_file_is_read_from_the_log() {
    use frostwire::video::saved_file_from_log;
    assert_eq!(
        saved_file_from_log("[download] Destination: /x/a b.mp4\n[download] 100%\n").as_deref(),
        Some("/x/a b.mp4")
    );
    assert_eq!(saved_file_from_log("nothing"), None);
}
