// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw library`: listing by type, local search, sorting, open and safe deletes.

mod common;

use common::TestHome;

fn put(dir: &std::path::Path, rel: &str, size: usize) {
    let p = dir.join(rel);
    std::fs::create_dir_all(p.parent().unwrap()).unwrap();
    std::fs::write(p, vec![b'x'; size]).unwrap();
}

#[test]
fn the_library_lists_searches_and_sorts() {
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    put(lib.path(), "Big Buck Bunny/bbb.mp4", 300);
    put(lib.path(), "Big Buck Bunny/bbb.srt", 10);
    put(lib.path(), "album/01 Song.MP3", 200);
    put(lib.path(), "album/cover.jpg", 50);
    put(lib.path(), "ubuntu.iso", 500);
    put(lib.path(), "notes", 1);
    put(lib.path(), ".hidden/secret.mp3", 1);
    let dir = lib.path().to_str().unwrap();
    home.ok(&["settings", "set", "save_dir", dir]);

    let all = home.ok(&["library", "list"]);
    assert_eq!(all["total"], 6, "hidden files are skipped: {all}");
    assert_eq!(all["total_bytes"], 1061);
    assert_eq!(
        all["files"][0]["relative"], "album/01 Song.MP3",
        "by name: {all}"
    );

    let video = home.ok(&["library", "list", "--type", "videos", "--sort", "size"]);
    let names: Vec<&str> = video["files"]
        .as_array()
        .unwrap()
        .iter()
        .map(|f| f["relative"].as_str().unwrap())
        .collect();
    assert_eq!(
        names,
        vec!["Big Buck Bunny/bbb.mp4", "Big Buck Bunny/bbb.srt"]
    );
    assert_eq!(video["files"][0]["kind"], "video");

    let found = home.ok(&["library", "search", "bunny", "MP4"]);
    assert_eq!(found["total"], 1, "{found}");
    let page = home.ok(&[
        "library", "list", "--sort", "size", "-n", "1", "--offset", "1",
    ]);
    assert_eq!(
        page["files"][0]["relative"], "Big Buck Bunny/bbb.mp4",
        "{page}"
    );
    assert_eq!(page["total"], 6);
    let other = home.ok(&["library", "list", "--type", "other", "--dir", dir]);
    assert_eq!(other["files"][0]["relative"], "notes");
    home.fw(&["library", "list", "--type", "nope"])
        .assert()
        .code(2);
    home.fw(&["library", "list", "-n", "2"])
        .assert()
        .success()
        .stdout(predicates::str::contains("(2 shown)"));
}

#[test]
fn deletes_stay_inside_the_library() {
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    let outside = tempfile::tempdir().unwrap();
    put(lib.path(), "a/keep.txt", 3);
    put(lib.path(), "a/drop.txt", 3);
    put(outside.path(), "precious.txt", 3);
    let dir = lib.path().to_str().unwrap();
    home.ok(&["settings", "set", "save_dir", dir]);

    let (e, code) = home.err(&[
        "library",
        "delete",
        lib.path().join("a/drop.txt").to_str().unwrap(),
        outside.path().join("precious.txt").to_str().unwrap(),
    ]);
    assert_eq!(code, 5, "{e}");
    assert!(
        lib.path().join("a/drop.txt").exists(),
        "nothing is deleted when one path is refused"
    );
    assert!(outside.path().join("precious.txt").exists());
    assert_eq!(
        home.err(&["library", "delete", lib.path().join("a").to_str().unwrap()])
            .1,
        5,
        "folders are never deleted"
    );
    assert_eq!(home.err(&["library", "delete", "/no/such/file"]).1, 4);

    let deleted = home.ok(&[
        "library",
        "delete",
        lib.path().join("a/drop.txt").to_str().unwrap(),
    ]);
    assert_eq!(deleted["deleted"].as_array().unwrap().len(), 1);
    assert!(!lib.path().join("a/drop.txt").exists());
    assert!(lib.path().join("a/keep.txt").exists());
}

#[cfg(unix)]
#[test]
fn open_uses_the_configured_opener() {
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    put(lib.path(), "a.txt", 1);
    let file = lib.path().join("a.txt");
    let out = home
        .fw(&["--json", "library", "open", file.to_str().unwrap()])
        .env("FW_OPENER", "true")
        .output()
        .unwrap();
    assert!(out.status.success(), "{out:?}");
    let failed = home
        .fw(&["--json", "library", "open", file.to_str().unwrap()])
        .env("FW_OPENER", "false")
        .output()
        .unwrap();
    assert_eq!(failed.status.code(), Some(7));
    let missing = home
        .fw(&["--json", "library", "open", file.to_str().unwrap()])
        .env("FW_OPENER", "/no/such/program")
        .output()
        .unwrap();
    assert_eq!(missing.status.code(), Some(7), "the file is there");
    assert!(String::from_utf8_lossy(&missing.stdout).contains("set FW_OPENER"));
    assert_eq!(home.err(&["library", "open", "/no/such/file"]).1, 4);
}

/// Opening a downloaded program would run it.
#[cfg(unix)]
#[test]
fn open_only_hands_over_media_and_documents() {
    use std::os::unix::fs::PermissionsExt;
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    let trace = lib.path().join("trace");
    let opener = lib.path().join("opener");
    std::fs::write(&opener, "#!/bin/sh\nbasename \"$1\" >> \"$TRACE\"\n").unwrap();
    std::fs::set_permissions(&opener, std::fs::Permissions::from_mode(0o755)).unwrap();
    let open = |name: &str| {
        home.fw(&["--json", "library", "open"])
            .arg(lib.path().join(name))
            .env("FW_OPENER", &opener)
            .env("TRACE", &trace)
            .output()
            .unwrap()
    };
    for name in [
        "setup.exe",
        "run.sh",
        "run.command",
        "page.html",
        "drawing.svg",
        "disk.dmg",
        "README",
    ] {
        put(lib.path(), name, 1);
    }
    std::os::unix::fs::symlink(lib.path().join("run.sh"), lib.path().join("song.mp3")).unwrap();
    std::fs::create_dir(lib.path().join("App.pdf")).unwrap();
    for name in [
        "setup.exe",
        "run.sh",
        "run.command",
        "page.html",
        "drawing.svg",
        "disk.dmg",
        "README",
        "song.mp3",
        "App.pdf",
    ] {
        let out = open(name);
        assert_eq!(out.status.code(), Some(5), "{name}: {out:?}");
        assert!(!trace.exists(), "{name} was opened");
    }
    for name in ["Track.MP3", "book.pdf", "linux.torrent"] {
        put(lib.path(), name, 1);
        assert!(open(name).status.success(), "{name}");
    }
    assert_eq!(
        std::fs::read_to_string(&trace).unwrap(),
        "Track.MP3\nbook.pdf\nlinux.torrent\n"
    );
}

/// A torrent's maker chooses the file names, so none may reach a command interpreter.
#[cfg(windows)]
#[test]
fn a_file_name_is_never_a_command() {
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    for name in [
        "x.txt",
        "x.txt&mkdir,pwned&b.txt",
        "50%TEMP%, $(1) 'it''s' [a] `n.txt",
    ] {
        put(lib.path(), name, 1);
        let out = home
            .fw(&["--json", "library", "open"])
            .arg(lib.path().join(name))
            .current_dir(lib.path())
            .env_remove("FW_OPENER")
            .output()
            .unwrap();
        assert!(!lib.path().join("pwned").exists(), "{name} ran a command");
        assert!(out.status.success(), "{name}: {out:?}");
    }
}

#[cfg(unix)]
#[test]
fn links_are_never_deleted() {
    let home = TestHome::bare();
    let lib = tempfile::tempdir().unwrap();
    let outside = tempfile::tempdir().unwrap();
    put(outside.path(), "precious.txt", 3);
    std::os::unix::fs::symlink(
        outside.path().join("precious.txt"),
        lib.path().join("link.txt"),
    )
    .unwrap();
    let (_, code) = home.err(&[
        "library",
        "delete",
        "--dir",
        lib.path().to_str().unwrap(),
        lib.path().join("link.txt").to_str().unwrap(),
    ]);
    assert_eq!(code, 5);
    assert!(outside.path().join("precious.txt").exists());
}

#[test]
fn media_kinds_scans_and_sorting() {
    use frostwire::library::{MediaKind, SortBy, inside, kind_of, openable, scan, sort};
    use std::path::Path;
    for (word, kind) in [
        ("Music", MediaKind::Audio),
        ("video", MediaKind::Video),
        ("pictures", MediaKind::Images),
        ("docs", MediaKind::Documents),
        ("applications", MediaKind::Programs),
        ("torrent", MediaKind::Torrents),
        ("other", MediaKind::Other),
    ] {
        assert_eq!(MediaKind::parse(word), Some(kind), "{word}");
    }
    assert_eq!(MediaKind::parse("everything"), None);
    for (file, kind) in [
        ("a.flac", MediaKind::Audio),
        ("a.webm", MediaKind::Video),
        ("a.PNG", MediaKind::Images),
        ("a.epub", MediaKind::Documents),
        ("a.dmg", MediaKind::Programs),
        ("a.torrent", MediaKind::Torrents),
        ("a.weird", MediaKind::Other),
    ] {
        assert_eq!(kind_of(Path::new(file)), kind, "{file}");
    }

    let lib = tempfile::tempdir().unwrap();
    put(lib.path(), "old.txt", 1);
    put(lib.path(), "deep/er/new.txt", 1);
    let day_ago = std::time::SystemTime::now() - std::time::Duration::from_hours(24);
    std::fs::File::options()
        .write(true)
        .open(lib.path().join("old.txt"))
        .unwrap()
        .set_modified(day_ago)
        .unwrap();
    put(lib.path(), ".hidden", 1);
    let mut files = scan(lib.path());
    assert_eq!(files.len(), 2);
    sort(&mut files, SortBy::Date);
    assert_eq!(files[0].relative, "deep/er/new.txt");
    assert_eq!(scan(&lib.path().join("missing")), vec![]);

    let other = tempfile::tempdir().unwrap();
    put(other.path(), "x.txt", 1);
    let e = inside(lib.path(), &other.path().join("x.txt")).unwrap_err();
    assert_eq!(e.code.exit_code(), 5, "{e:?}");
    assert_eq!(openable(lib.path()).unwrap_err().code.exit_code(), 5);
}
