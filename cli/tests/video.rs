// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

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

/// The second link was reported as saved, with the first link's file.
#[test]
fn links_with_the_same_file_name_are_separate_files() {
    let name = format!("{}.mp4", "video".repeat(45)); // Telluride cuts names at 200
    let (a, b) = (format!("/a/{name}"), format!("/b/{name}"));
    let server = HttpServer::start();
    server.add(&a, Page::new("video/mp4", vec![1; 5_000]));
    server.add(&b, Page::new("video/mp4", vec![2; 7_000]));
    let dir = tempfile::tempdir().unwrap();
    let save = |path: &str| {
        frostwire::video::download(&server.url(path), dir.path(), false, None)
            .unwrap()
            .file
    };
    let first = save(&a);
    let second = save(&b);
    assert_eq!(std::fs::read(&second).unwrap(), [2; 7_000]);
    assert_ne!(first, second);
    assert_eq!(save(&a), first);
    assert_eq!(std::fs::read(&first).unwrap(), [1; 5_000]);
    assert_eq!(std::fs::read_dir(dir.path()).unwrap().count(), 2);
}

fn assert_page_unreadable(url: &str) {
    let (e, code) = TestHome::bare().err(&["video", "--info", url]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("network", 6));
    assert!(
        e["message"].as_str().unwrap().contains("could not read"),
        "{e}"
    );
}

#[test]
fn video_info_reports_a_refused_connection() {
    assert_page_unreadable(&format!("http://127.0.0.1:{}/watch", common::free_port()));
}

#[test]
fn video_info_reports_http_failure() {
    let server = HttpServer::start();
    server.add(
        "/watch",
        Page {
            status: 503,
            ..Page::new("text/html", "Unavailable")
        },
    );
    assert_page_unreadable(&server.url("/watch"));
}

#[test]
fn video_info_reports_a_page_without_media() {
    let server = HttpServer::start();
    server.add(
        "/watch",
        Page::new("text/html", "<html><body>Empty</body></html>"),
    );
    let (e, code) = TestHome::bare().err(&["video", "--info", &server.url("/watch")]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
    assert!(
        e["message"]
            .as_str()
            .unwrap()
            .contains("no video or audio found"),
        "{e}"
    );
}

#[cfg(unix)]
#[test]
fn video_download_reports_a_read_only_folder() {
    use std::os::unix::fs::PermissionsExt;

    let (server, _) = server_with_clip();
    let dir = tempfile::tempdir().unwrap();
    let out = dir.path();
    std::fs::set_permissions(out, std::fs::Permissions::from_mode(0o555)).unwrap();
    if std::fs::File::create(out.join("probe")).is_ok() {
        return; // Privileged users can still write here.
    }
    let (e, code) = TestHome::bare().err(&[
        "video",
        "-d",
        out.to_str().unwrap(),
        &server.url("/media/clip.mp4"),
    ]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("io", 7));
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
    assert_eq!((e["code"].as_str().unwrap(), code), ("network", 6));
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
    // the video is deleted once its audio is out
    assert_eq!(
        saved_file_from_log("[download] Destination: a.mp4\n[ExtractAudio] Destination: a.m4a\n")
            .as_deref(),
        Some("a.m4a")
    );
    assert_eq!(saved_file_from_log("nothing"), None);
}

#[test]
fn video_text_stays_on_one_line() {
    let (server, _) = server_with_clip();
    let page = format!(
        "<html><head><title>音\x1b[31m楽</title></head><body><video src=\"{}\"></video></body></html>",
        server.url("/media/clip.mp4")
    );
    server.add("/watch", Page::new("text/html; charset=utf-8", page));
    let home = TestHome::bare();
    let url = server.url("/watch");
    let args = ["video", "--info", &url];
    assert_eq!(home.ok(&args)["title"], "音 [31m楽");
    home.fw(&args)
        .assert()
        .success()
        .stdout(predicate::str::contains("音 [31m楽"));
}

#[cfg(unix)]
#[test]
fn video_progress_leaves_the_saved_path_alone() {
    let (server, bytes) = server_with_clip();
    let dir = tempfile::tempdir().unwrap();
    let path = dir.path().join("音\x1b[2J\u{9b}楽");
    let mut progress = Vec::new();
    let saved = frostwire::video::download(
        &server.url("/media/clip.mp4"),
        &path,
        false,
        Some(&mut progress),
    )
    .unwrap();
    assert!(saved.file.starts_with(&path));
    assert_eq!(std::fs::read(saved.file).unwrap(), bytes);
    let text = String::from_utf8(progress).unwrap();
    assert!(text.contains("音 [2J 楽"), "{text:?}");
}
