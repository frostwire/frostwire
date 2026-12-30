// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! End to end through the real `fw` binary and two real engines on loopback: one seeds a
//! torrent it created, the other downloads it (from the .torrent, a magnet link that needs the
//! metadata exchange, and a URL), then pause, resume, restart and remove.

mod common;

use common::{HttpServer, Page, TestHome, wait_until, write_payload};
use predicates::prelude::*;
use std::path::PathBuf;
use std::time::Duration;

struct Seeder {
    home: TestHome,
    torrent: PathBuf,
    id: String,
    port: u16,
    content: tempfile::TempDir,
}

fn seeder(size: usize) -> Seeder {
    let home = TestHome::new();
    home.start();
    let content = tempfile::tempdir().unwrap();
    let dir = content.path().join("album");
    write_payload(&dir.join("one.bin"), size, 7);
    write_payload(&dir.join("two.bin"), size / 3, 9);
    let made = home.ok(&[
        "create-torrent",
        dir.to_str().unwrap(),
        "--no-default-trackers",
        "--seed",
    ]);
    let id = made["created"]["info"]["id"].as_str().unwrap().to_string();
    assert_eq!(made["seeding"]["id"], id.as_str());
    let torrent = PathBuf::from(made["created"]["torrent_file"].as_str().unwrap());
    assert!(
        wait_until(Duration::from_secs(30), || home.ok(&["show", &id])["state"]
            == "seeding"),
        "the seed never became a seed"
    );
    let port = home.listen_port();
    Seeder {
        home,
        torrent,
        id,
        port,
        content,
    }
}

fn same_files(a: &std::path::Path, b: &std::path::Path) {
    for f in ["one.bin", "two.bin"] {
        assert_eq!(
            std::fs::read(a.join("album").join(f)).unwrap(),
            std::fs::read(b.join("album").join(f)).unwrap(),
            "{f} differs"
        );
    }
}

/// `fw rmtransfer --delete-files --delete-torrent` leaves nothing of the transfer behind.
fn remove_everything(
    me: &TestHome,
    seed: &Seeder,
    snapshot: &std::path::Path,
    save: &std::path::Path,
) {
    let short = &seed.id[..6];
    let removed = me.ok(&["rmtransfer", short, "--delete-files", "--delete-torrent"]);
    assert!(!snapshot.exists());
    assert_eq!(removed["files_deleted"], true);
    assert_eq!(
        removed["torrent_deleted"],
        seed.torrent.to_str().unwrap(),
        "{removed}"
    );
    assert!(
        !seed.torrent.exists(),
        "the .torrent it was added from is gone"
    );
    assert!(wait_until(Duration::from_secs(10), || !save
        .join("album")
        .join("one.bin")
        .exists()));
    assert_eq!(me.ok(&["transfers"])["transfers"], serde_json::json!([]));
    me.fw(&["transfers"])
        .assert()
        .success()
        .stdout(predicate::str::contains("no transfers"));
    let (e, code) = me.err(&["show", short]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
}

/// `--delete-torrent` deletes the copy that fw saved in `Downloads/Torrents`.
fn remove_with_saved_copy(me: &TestHome, id: &str, copy: &std::path::Path) {
    let removed = me.ok(&["rmtransfer", id, "--delete-files", "--delete-torrent"]);
    // as paths: on Windows the test's own has both kinds of slashes
    let deleted = removed["torrent_deleted"]
        .as_str()
        .map(std::path::Path::new);
    assert_eq!(deleted, Some(copy), "{removed}");
    assert!(!copy.exists());
}

fn pause_and_restart(me: &TestHome, seed: &Seeder, snapshot: &std::path::Path, saved: impl Fn()) {
    let short = &seed.id[..6];
    let paused = me.ok(&["pause", short]);
    assert_eq!(paused["state"], "paused", "{paused}");
    me.fw(&["pause", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("paused"));

    saved();
    std::fs::remove_file(snapshot).unwrap();
    // A restart keeps the transfer and its paused state.
    let stopped = me.ok(&["stop"]);
    assert_eq!(stopped["was_running"], true);
    assert!(!me.path().join("daemon.json").exists());
    saved();
    seed.home.ok(&["stop"]);
    // The embedded metadata alone must suffice, even with no live seed.
    std::fs::rename(
        me.path().join(format!("transfers/{}.torrent", seed.id)),
        me.path().join("backup.torrent"),
    )
    .unwrap();
    me.start();
    let back = me.ok(&["show", short]);
    assert_eq!(back["state"], "paused", "{back}");
    std::fs::remove_file(snapshot).unwrap();
    me.ok(&["pause", short]);
    saved();
}

#[test]
fn a_magnet_without_metadata_does_not_leave_rejected_snapshots() {
    let me = TestHome::new();
    me.start();
    let id = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    let added = me.ok(&["download", id]);
    assert_eq!(added["transfer"]["name"], id, "a magnet without a name");
    me.ok(&["pause", id]);
    me.ok(&["stop"]);
    let file = me.path().join(format!("transfers/{id}.fastresume"));
    assert!(!file.exists());
    me.start();
    assert_eq!(me.ok(&["show", id])["state"], "paused");
    assert!(!file.with_extension("fastresume.rejected").exists());
}

#[test]
fn wait_for_an_existing_seed_receives_the_flush_before_the_settle_timeout() {
    let seed = seeder(100_000);
    let start = std::time::Instant::now();
    let done = seed.home.ok(&["download", &seed.id, "--wait"]);
    assert_eq!(done["transfer"]["progress"], 1.0);
    assert!(start.elapsed() < Duration::from_secs(15));
}

#[test]
fn resumed_transfers_recheck_after_a_crash() {
    let seed = seeder(600_000);
    seed.home.ok(&["stop"]);
    let me = TestHome::new();
    let mut child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .arg("--home")
        .arg(me.path())
        .args(["start", "--foreground"])
        .stderr(std::process::Stdio::null())
        .spawn()
        .unwrap();
    assert!(wait_until(Duration::from_secs(30), || me
        .json(&["status"])
        .0["data"]["running"]
        == true));
    me.ok(&["download", seed.torrent.to_str().unwrap()]);
    assert!(wait_until(Duration::from_secs(10), || me
        .ok(&["show", &seed.id])["state"]
        == "downloading"));
    let snapshot = me.path().join(format!("transfers/{}.fastresume", seed.id));
    me.ok(&["pause", &seed.id]);
    assert!(snapshot.exists());
    me.ok(&["resume", &seed.id]);
    // Model pieces reaching disk after the last pause, without relying on loopback timing.
    let album = me.path().join("downloads/album");
    std::fs::create_dir_all(&album).unwrap();
    std::fs::copy(
        seed.content.path().join("album/one.bin"),
        album.join("one.bin"),
    )
    .unwrap();
    child.kill().unwrap();
    child.wait().unwrap();
    assert!(!snapshot.exists());
    me.start();
    assert!(wait_until(Duration::from_secs(10), || me
        .ok(&["show", &seed.id])["done_bytes"]
        .as_u64()
        .unwrap()
        > 500_000));
    me.ok(&["stop"]);
    assert!(snapshot.exists());
    me.start();
    assert!(!snapshot.exists());
}

/// A service manager stops a program with SIGTERM. The engine died there and then, without its
/// resume data, and left daemon.json behind.
#[cfg(unix)]
#[test]
fn a_signal_to_stop_saves_what_stop_saves() {
    let seed = seeder(600_000);
    seed.home.ok(&["stop"]);
    let me = TestHome::new();
    let snapshot = me.path().join(format!("transfers/{}.fastresume", seed.id));
    for signal in ["-TERM", "-INT"] {
        // Under nohup, a closed terminal must not end it.
        let mut child = std::process::Command::new("nohup")
            .arg(assert_cmd::cargo::cargo_bin("fw"))
            .arg("--home")
            .arg(me.path())
            .args(["start", "--foreground"])
            .stdout(std::process::Stdio::null())
            .stderr(std::process::Stdio::null())
            .spawn()
            .unwrap();
        let signal_it = |signal: &str| {
            let pid = child.id().to_string();
            let sent = std::process::Command::new("kill")
                .args([signal, &pid])
                .status();
            assert!(sent.unwrap().success());
        };
        assert!(wait_until(Duration::from_secs(30), || me
            .json(&["status"])
            .0["data"]["running"]
            == true));
        signal_it("-HUP");
        if signal == "-TERM" {
            me.ok(&["download", seed.torrent.to_str().unwrap()]);
        }
        assert!(wait_until(Duration::from_secs(10), || me
            .ok(&["show", &seed.id])["state"]
            == "downloading"));
        assert!(!snapshot.exists());
        signal_it(signal);
        let mut ended = None;
        wait_until(Duration::from_secs(30), || {
            ended = child.try_wait().unwrap();
            ended.is_some()
        });
        let _ = child.kill();
        assert_eq!(ended.and_then(|e| e.code()), Some(0), "{signal}");
        assert!(snapshot.exists(), "{signal}");
        assert!(!me.path().join("daemon.json").exists(), "{signal}");
    }
}

#[test]
fn removing_a_just_finished_transfer_cancels_pending_saves() {
    let seed = seeder(100_000);
    let me = &seed.home;
    let snapshot = me.path().join(format!("transfers/{}.fastresume", seed.id));
    for _ in 0..3 {
        me.ok(&["remove", &seed.id]);
        assert!(!snapshot.exists());
        me.ok(&[
            "download",
            seed.torrent.to_str().unwrap(),
            "--dir",
            seed.content.path().to_str().unwrap(),
        ]);
        assert!(wait_until(Duration::from_secs(10), || me
            .ok(&["show", &seed.id])["state"]
            == "seeding"));
    }
    me.ok(&["remove", &seed.id]);
    me.ok(&["stop"]);
    assert!(!snapshot.exists());
    assert!(
        !std::fs::read_to_string(me.path().join("daemon.log"))
            .unwrap()
            .contains("timed out saving")
    );
}

#[test]
fn a_valid_snapshot_skips_hashing_the_payload() {
    let seed = seeder(100_000);
    seed.home.ok(&["stop"]);
    // A full recheck would reject the changed piece. Keep this offline fixture isolated.
    let file = seed.content.path().join("album/one.bin");
    let mut data = std::fs::read(&file).unwrap();
    data[0] ^= 1;
    std::fs::write(file, data).unwrap();
    seed.home.start();
    assert!(wait_until(Duration::from_secs(10), || seed
        .home
        .ok(&["show", &seed.id])["state"]
        == "seeding"));
}

#[test]
fn snapshot_write_failure_does_not_lose_the_transfer() {
    let seed = seeder(120_000);
    let me = &seed.home;
    me.ok(&["stop"]);
    let snapshot = me.path().join(format!("transfers/{}.fastresume", seed.id));
    std::fs::remove_file(&snapshot).unwrap();
    std::fs::create_dir(&snapshot).unwrap();
    me.start();
    me.ok(&["pause", &seed.id]);
    me.ok(&["stop"]);
    assert!(
        std::fs::read_to_string(me.path().join("daemon.log"))
            .unwrap()
            .contains("saving resume data")
    );
    me.start();
    assert_eq!(me.ok(&["show", &seed.id])["state"], "paused");
}

#[test]
fn corrupt_and_foreign_snapshots_fall_back_to_the_original_torrent() {
    let seed = seeder(100_000);
    let other = seeder(80_000);
    let snapshot = seed
        .home
        .path()
        .join(format!("transfers/{}.fastresume", seed.id));
    other.home.ok(&["stop"]);
    let foreign = std::fs::read(
        other
            .home
            .path()
            .join(format!("transfers/{}.fastresume", other.id)),
    )
    .unwrap();
    for data in [foreign, b"not bencoded".to_vec(), Vec::new()] {
        seed.home.ok(&["stop"]);
        if data.is_empty() {
            std::fs::File::create(&snapshot)
                .unwrap()
                .set_len(32 * 1024 * 1024 + 1)
                .unwrap();
        } else {
            std::fs::write(&snapshot, data).unwrap();
        }
        seed.home.start();
        assert!(snapshot.with_extension("fastresume.rejected").is_file());
        std::fs::remove_file(snapshot.with_extension("fastresume.rejected")).unwrap();
        assert!(wait_until(Duration::from_secs(10), || seed
            .home
            .ok(&["show", &seed.id])["state"]
            == "seeding"));
    }
}

/// Allows or forbids writing to a file.
fn set_writable(file: &std::path::Path, writable: bool) {
    let mut p = std::fs::metadata(file).unwrap().permissions();
    #[allow(clippy::permissions_set_readonly_false)]
    p.set_readonly(!writable);
    std::fs::set_permissions(file, p).unwrap();
}

/// A download that stopped because a file can be read but not written, and that file; `None`
/// for root, who writes anyway. libtorrent treats it like a full disk: it sets no error.
fn unwritable_download(seed: &Seeder) -> Option<(TestHome, PathBuf)> {
    let me = TestHome::new();
    me.start();
    let file = me.path().join("downloads/album/one.bin");
    std::fs::create_dir_all(file.parent().unwrap()).unwrap();
    std::fs::write(&file, vec![0; 600_000]).unwrap();
    set_writable(&file, false);
    if std::fs::OpenOptions::new().write(true).open(&file).is_ok() {
        return None;
    }
    let (e, _) = me.err(&download_from(seed));
    assert_eq!(e["code"], "engine", "{e}");
    assert!(e["message"].as_str().unwrap().contains("one.bin"), "{e}");
    let shown = me.ok(&["show", &seed.id]);
    assert_eq!(shown["state"], "error", "{shown}");
    assert!(
        shown["error"].as_str().unwrap().contains("one.bin"),
        "{shown}"
    );
    Some((me, file))
}

/// `fw download --wait` of the seed's torrent, well under libtorrent's own ten minute retry.
fn download_from(seed: &Seeder) -> [&str; 7] {
    let peer: &str = Box::leak(format!("127.0.0.1:{}", seed.port).into_boxed_str());
    let torrent = seed.torrent.to_str().unwrap();
    [
        "download",
        torrent,
        "--peer",
        peer,
        "--wait",
        "--timeout",
        "60",
    ]
}

#[test]
fn a_transfer_that_cannot_be_written_is_an_error_until_it_is_resumed() {
    let seed = seeder(600_000);
    let Some((me, file)) = unwritable_download(&seed) else {
        return;
    };
    assert_eq!(me.ok(&["pause", &seed.id])["state"], "paused");

    set_writable(&file, true);
    let resumed = me.ok(&["resume", &seed.id]);
    assert_ne!(resumed["state"], "error", "{resumed}");
    me.ok(&download_from(&seed));
    same_files(seed.content.path(), &me.path().join("downloads"));
}

/// A failed write that is not libtorrent's idea of a full disk, here because a folder is in the
/// way, leaves an error in libtorrent that lasts until it runs again.
#[test]
fn a_transfer_that_libtorrent_stopped_with_an_error_can_be_paused_and_resumed() {
    let seed = seeder(600_000);
    let me = TestHome::new();
    me.start();
    let folder = me.path().join("downloads/album/one.bin");
    std::fs::create_dir_all(&folder).unwrap();
    let failed = || {
        me.err(&download_from(&seed));
        let shown = me.ok(&["show", &seed.id]);
        assert_eq!(shown["state"], "error", "{shown}");
    };
    failed();
    let all = me.ok(&["pause-all"]);
    assert_eq!(all["transfers"][0]["state"], "paused", "{all}");
    me.ok(&["resume", &seed.id]);
    failed();
    assert_eq!(me.ok(&["pause", &seed.id])["state"], "paused");

    std::fs::remove_dir(&folder).unwrap();
    let resumed = me.ok(&["resume", &seed.id]);
    assert_ne!(resumed["state"], "error", "{resumed}");
    me.ok(&download_from(&seed));
    same_files(seed.content.path(), &me.path().join("downloads"));
}

/// The last pieces can fail to be written after libtorrent has counted them, more often the
/// smaller the torrent. It is not a finished transfer then, not even one that must not seed.
#[test]
fn a_finished_transfer_whose_last_pieces_are_not_written_is_an_error() {
    for no_seed in [false, true, false, true] {
        let seed = seeder(48_000);
        let me = TestHome::new();
        me.start();
        let file = me.path().join("downloads/album/one.bin");
        std::fs::create_dir_all(file.parent().unwrap()).unwrap();
        std::fs::write(&file, vec![0; 48_000]).unwrap();
        set_writable(&file, false);
        if std::fs::OpenOptions::new().write(true).open(&file).is_ok() {
            return;
        }
        let mut args = download_from(&seed).to_vec();
        if no_seed {
            args.push("--no-seed");
        }
        let (e, _) = me.err(&args);
        assert!(e["message"].as_str().unwrap().contains("one.bin"), "{e}");
        let shown = me.ok(&["show", &seed.id]);
        assert_eq!(shown["state"], "error", "{shown}");
        assert!(shown["progress"].as_f64().unwrap() < 1.0, "{shown}");

        set_writable(&file, true);
        me.ok(&["resume", &seed.id]);
        me.ok(&args);
        same_files(seed.content.path(), &me.path().join("downloads"));
    }
}

#[test]
fn resuming_everything_tries_a_transfer_that_could_not_be_written_again() {
    let seed = seeder(600_000);
    let Some((me, file)) = unwritable_download(&seed) else {
        return;
    };
    set_writable(&file, true);
    me.ok(&["resume-all"]);
    me.ok(&download_from(&seed));
    same_files(seed.content.path(), &me.path().join("downloads"));
}

#[test]
fn a_restart_tries_a_transfer_that_could_not_be_written_again() {
    let seed = seeder(600_000);
    let Some((me, file)) = unwritable_download(&seed) else {
        return;
    };
    me.ok(&["stop"]);
    set_writable(&file, true);
    me.start();
    me.ok(&download_from(&seed));
    same_files(seed.content.path(), &me.path().join("downloads"));
}

#[test]
fn a_torrent_file_downloads_from_a_local_seed_and_survives_a_restart() {
    let seed = seeder(600_000);
    let peer = format!("127.0.0.1:{}", seed.port);
    let me = TestHome::new();
    assert_eq!(me.ok(&["start"])["already_running"], false);
    assert_eq!(me.ok(&["start"])["already_running"], true);
    me.fw(&["start"])
        .assert()
        .success()
        .stdout(predicate::str::contains("already running"));

    let got = me.ok(&[
        "download",
        seed.torrent.to_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "120",
    ]);
    assert_eq!(got["added"], true);
    assert_eq!(got["waited"], true);
    let t = &got["transfer"];
    assert_eq!(t["id"], seed.id.as_str());
    assert!(t["state"] == "seeding" || t["state"] == "finished", "{t}");
    assert_eq!(t["progress"], 1.0);
    let save = PathBuf::from(t["save_path"].as_str().unwrap());
    same_files(seed.content.path(), &save);

    let snapshot = me.path().join(format!("transfers/{}.fastresume", seed.id));
    let saved = || {
        let bytes = std::fs::read(&snapshot).unwrap();
        let params = rlibtorrent::AddTorrentParams::from_resume_data(&bytes).unwrap();
        assert_eq!(params.info_hash().to_hex(), seed.id);
        let info = params.torrent_info().unwrap();
        let resume = rlibtorrent::Entry::decode(&bytes).unwrap();
        let pieces = resume.get("pieces").unwrap().as_bytes().unwrap();
        let have: u32 = pieces.iter().map(|byte| byte.count_ones()).sum();
        assert_eq!(have, u32::try_from(info.num_pieces()).unwrap());
    };
    assert!(wait_until(Duration::from_secs(5), || snapshot.is_file()));
    saved();
    std::fs::remove_file(&snapshot).unwrap();

    // Adding it again changes nothing.
    let again = me.ok(&["download", seed.torrent.to_str().unwrap()]);
    assert_eq!(again["added"], false);
    me.fw(&["download", seed.torrent.to_str().unwrap()])
        .assert()
        .success()
        .stdout(predicate::str::contains("already there"));

    let short = &seed.id[..6];
    let list = me.ok(&["transfers"]);
    assert_eq!(list["transfers"].as_array().unwrap().len(), 1);
    me.fw(&["transfers"])
        .assert()
        .success()
        .stdout(predicate::str::contains("album"));
    me.fw(&["show", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("magnet"));
    let magnet = me.ok(&["magnet", "of", short]);
    assert!(magnet["magnet"].as_str().unwrap().contains(&seed.id));

    pause_and_restart(&me, &seed, &snapshot, saved);
    let resumed = me.ok(&["resume", short]);
    assert_ne!(resumed["state"], "paused");
    me.fw(&["resume", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("resumed"));
    assert!(
        wait_until(Duration::from_secs(60), || me.ok(&["show", short])["state"]
            == "seeding"),
        "the restarted transfer did not find its files again"
    );

    let status = me.ok(&["status"]);
    let engine = &status["engine"];
    assert_eq!(status["running"], true);
    assert_eq!(engine["transfers"], 1);
    assert_eq!(engine["dht_running"], false);
    assert!(engine["listen_port"].as_u64().unwrap() > 0);
    me.fw(&["status"])
        .assert()
        .success()
        .stdout(predicate::str::contains("running:"));

    remove_everything(&me, &seed, &snapshot, &save);
    me.fw(&["stop"])
        .assert()
        .success()
        .stdout(predicate::str::contains("stopped"));
}

#[test]
fn a_magnet_link_fetches_its_metadata_from_the_seed() {
    let seed = seeder(300_000);
    let me = TestHome::new();
    me.start();
    let magnet = format!("magnet:?xt=urn:btih:{}&dn=album", seed.id);
    let added = me.ok(&[
        "download",
        &magnet,
        "--peer",
        &format!("127.0.0.1:{}", seed.port),
        "--paused",
    ]);
    assert_eq!(added["transfer"]["state"], "paused");
    me.ok(&["resume", &seed.id]);
    let done = me.ok(&["download", &seed.id, "--wait", "--timeout", "120"]);
    assert_eq!(done["added"], false);
    assert_eq!(done["transfer"]["progress"], 1.0);
    same_files(
        seed.content.path(),
        &PathBuf::from(done["transfer"]["save_path"].as_str().unwrap()),
    );
    let exported = me
        .path()
        .join(format!("Downloads/Torrents/{}.torrent", seed.id));
    assert!(wait_until(Duration::from_secs(10), || exported.is_file()));
    assert_eq!(
        me.ok(&["torrent-info", exported.to_str().unwrap()])["id"],
        seed.id
    );
    // The metadata was saved, so a restart does not need the magnet's peers again.
    assert!(wait_until(Duration::from_secs(10), || {
        let _ = me.ok(&["transfers"]);
        me.path()
            .join("transfers")
            .join(format!("{}.torrent", seed.id))
            .exists()
    }));
    let _ = seed.home.ok(&["status"]);
    remove_with_saved_copy(&me, &seed.id, &exported);
}

fn priority_of(files: &serde_json::Value, name: &str) -> String {
    files["files"]
        .as_array()
        .unwrap()
        .iter()
        .find(|f| f["path"].as_str().unwrap().ends_with(name))
        .unwrap_or_else(|| panic!("{name} not listed: {files}"))["priority"]
        .as_str()
        .unwrap()
        .to_string()
}

#[test]
fn only_downloads_the_chosen_files_and_priorities_survive_a_restart() {
    let seed = seeder(300_000);
    let me = TestHome::new();
    me.start();
    let peer = format!("127.0.0.1:{}", seed.port);
    let torrent = seed.torrent.to_str().unwrap();
    // A pattern that matches nothing is refused before anything is added.
    let (e, code) = me.err(&["download", torrent, "--only", "*.mkv", "--peer", &peer]);
    assert_eq!(code, 5, "{e}");
    assert!(
        e["message"].as_str().unwrap().contains("matches none"),
        "{e}"
    );
    assert_eq!(me.ok(&["transfers"])["transfers"], serde_json::json!([]));

    let done = me.ok(&[
        "download",
        torrent,
        "--only",
        "TWO.*",
        "--peer",
        &peer,
        "--sequential",
        "--wait",
        "--timeout",
        "120",
    ]);
    assert_eq!(done["transfer"]["progress"], 1.0, "{done}");
    let save = PathBuf::from(done["transfer"]["save_path"].as_str().unwrap());
    assert_eq!(
        std::fs::read(save.join("album/two.bin")).unwrap(),
        std::fs::read(seed.content.path().join("album/two.bin")).unwrap()
    );
    let full = std::fs::metadata(seed.content.path().join("album/one.bin"))
        .unwrap()
        .len();
    let one = std::fs::metadata(save.join("album/one.bin")).map_or(0, |m| m.len());
    assert!(
        one < full,
        "one.bin was skipped but has {one} of {full} bytes"
    );

    let short = &seed.id[..6];
    let files = me.ok(&["files", short]);
    assert_eq!(files["metadata"], true);
    assert_eq!(files["sequential"], true);
    assert_eq!(priority_of(&files, "one.bin"), "skip");
    assert_eq!(priority_of(&files, "two.bin"), "normal");
    me.fw(&["files", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("two.bin").and(predicate::str::contains("skip")));

    // Bad targets are refused; a good one changes the file and is saved.
    assert_eq!(me.err(&["priority", short, "high", "99"]).1, 5);
    assert_eq!(me.err(&["priority", short, "high", "*.avi"]).1, 5);
    me.fw(&["priority", short, "urgent", "0"]).assert().code(2);
    let changed = me.ok(&["priority", short, "high", "two.bin"]);
    assert_eq!(priority_of(&changed, "two.bin"), "high");
    let off = me.ok(&["sequential", short, "off"]);
    assert_eq!(off["sequential"], false);

    me.ok(&["stop"]);
    me.start();
    let back = me.ok(&["files", short]);
    assert_eq!(priority_of(&back, "one.bin"), "skip", "{back}");
    assert_eq!(priority_of(&back, "two.bin"), "high", "{back}");
    assert_eq!(back["sequential"], false);

    // Wanting the skipped file again downloads it.
    me.ok(&["priority", short, "normal", "*"]);
    let all = me.ok(&["download", &seed.id, "--wait", "--timeout", "120"]);
    assert_eq!(all["transfer"]["progress"], 1.0, "{all}");
    same_files(seed.content.path(), &save);
}

#[test]
fn only_waits_for_a_magnets_metadata() {
    // Without a peer the metadata never comes: the patterns wait, and priorities are refused.
    let me = TestHome::new();
    me.start();
    let id = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    me.ok(&["download", id, "--only", "*.iso", "--paused"]);
    let files = me.ok(&["files", id]);
    assert_eq!(files["metadata"], false);
    assert_eq!(files["pending_only"], serde_json::json!(["*.iso"]));
    assert_eq!(files["files"], serde_json::json!([]));
    me.fw(&["files", id])
        .assert()
        .success()
        .stdout(predicate::str::contains("not known yet").and(predicate::str::contains("*.iso")));
    let (e, code) = me.err(&["priority", id, "skip", "0"]);
    assert_eq!(code, 8, "{e}");

    // With the seed, the metadata arrives and the patterns are applied.
    let seed = seeder(300_000);
    let other = TestHome::new();
    other.start();
    let magnet = format!("magnet:?xt=urn:btih:{}&dn=album", seed.id);
    let done = other.ok(&[
        "download",
        &magnet,
        "--only",
        "one.bin",
        "--peer",
        &format!("127.0.0.1:{}", seed.port),
        "--wait",
        "--timeout",
        "120",
    ]);
    assert_eq!(done["transfer"]["progress"], 1.0, "{done}");
    let files = other.ok(&["files", &seed.id]);
    assert_eq!(priority_of(&files, "one.bin"), "normal", "{files}");
    assert_eq!(priority_of(&files, "two.bin"), "skip", "{files}");
    assert_eq!(files["pending_only"], serde_json::json!([]));
    // The metadata alert saved the .torrent without anyone listing the transfers.
    assert!(
        other
            .path()
            .join(format!("transfers/{}.torrent", seed.id))
            .exists()
    );
}

fn json_lines(out: &std::process::Output) -> Vec<serde_json::Value> {
    String::from_utf8_lossy(&out.stdout)
        .lines()
        .map(|l| serde_json::from_str(l).unwrap_or_else(|e| panic!("not JSON ({e}): {l}")))
        .collect()
}

#[test]
fn watch_prints_one_envelope_per_event_then_a_summary() {
    let me = TestHome::new();
    // Without an engine there is nothing to watch.
    assert_eq!(me.err(&["watch", "--timeout", "1"]).1, 3);
    me.start();
    assert_eq!(me.err(&["watch", "ffff"]).1, 4);
    me.fw(&["watch", "--until-complete"]).assert().code(2);
    me.fw(&["watch", "--interval", "0"]).assert().code(2);

    let first = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    let second = "c344a3ce02b06716a515e59a0277524d202cbba2";
    me.ok(&["download", first, "--paused"]);
    let child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .env_remove("FW_HOME")
        .env_remove("FW_JSON")
        .arg("--home")
        .arg(me.path())
        .args(["--json", "watch", "--timeout", "5", "--interval", "0.2"])
        .stdout(std::process::Stdio::piped())
        .spawn()
        .unwrap();
    std::thread::sleep(Duration::from_millis(1200));
    me.ok(&["download", second, "--paused"]);
    std::thread::sleep(Duration::from_millis(800));
    let removed = me.ok(&["remove", first, "--delete-torrent"]);
    assert_eq!(
        removed["torrent_deleted"],
        serde_json::Value::Null,
        "a magnet has no .torrent file to delete: {removed}"
    );
    let out = child.wait_with_output().unwrap();
    assert!(out.status.success(), "{out:?}");
    let lines = json_lines(&out);
    let (last, events) = lines.split_last().unwrap();
    assert_eq!(last["command"], "watch", "{last}");
    assert_eq!(last["data"]["reason"], "timeout");
    assert_eq!(last["data"]["events"], events.len());
    let seen: Vec<(String, String)> = events
        .iter()
        .map(|e| {
            assert_eq!(e["command"], "watch.event");
            assert_eq!(e["ok"], true);
            (
                e["data"]["event"].as_str().unwrap().to_string(),
                e["data"]["id"].as_str().unwrap().to_string(),
            )
        })
        .collect();
    assert_eq!(
        seen,
        vec![
            ("present".into(), first.into()),
            ("added".into(), second.into()),
            ("removed".into(), first.into()),
        ]
    );

    // One transfer, until it completes: a seed is complete at once.
    let source = seeder(50_000);
    let out = source
        .home
        .fw(&[
            "--json",
            "watch",
            &source.id[..6],
            "--until-complete",
            "--timeout",
            "30",
        ])
        .output()
        .unwrap();
    let lines = json_lines(&out);
    assert_eq!(lines.len(), 2, "{lines:?}");
    assert_eq!(lines[0]["data"]["event"], "present");
    assert_eq!(lines[1]["data"]["reason"], "complete");
    source
        .home
        .fw(&["watch", &source.id[..6], "--until-complete"])
        .assert()
        .success()
        .stdout(predicate::str::contains("present").and(predicate::str::contains("complete")));
}

#[test]
fn a_torrent_url_is_fetched_and_added() {
    let seed = seeder(200_000);
    let server = HttpServer::start();
    server.add(
        "/album.torrent",
        Page::new(
            "application/x-bittorrent",
            std::fs::read(&seed.torrent).unwrap(),
        ),
    );
    server.add(
        "/page.html",
        Page::new("text/html", "<html>not a torrent</html>"),
    );
    let me = TestHome::new();
    me.start();
    let dir = me.path().join("elsewhere");
    let got = me.ok(&[
        "download",
        &server.url("/album.torrent"),
        "--dir",
        dir.to_str().unwrap(),
        "--peer",
        &format!("127.0.0.1:{}", seed.port),
        "-w",
        "--timeout",
        "120",
    ]);
    assert_eq!(got["transfer"]["save_path"], dir.to_str().unwrap());
    same_files(seed.content.path(), &dir);
    let exported = me
        .path()
        .join(format!("Downloads/Torrents/{}.torrent", seed.id));
    assert_eq!(
        std::fs::read(&exported).unwrap(),
        std::fs::read(&seed.torrent).unwrap()
    );
    let leftovers = std::fs::read_dir(me.path().join("incoming"))
        .unwrap()
        .count();
    assert_eq!(
        leftovers, 0,
        "the fetched .torrent is not kept in incoming/"
    );
    let (e, code) = me.err(&["download", &server.url("/page.html")]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("invalid_input", 5));
    let (e, code) = me.err(&["download", &server.url("/missing.torrent")]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("network", 6));

    let url = server.url("/album.torrent");
    me.ok(&["rmtransfer", &seed.id]);
    assert!(exported.is_file(), "the copy stays unless asked");
    me.ok(&["download", &url, "--paused"]);
    std::fs::write(&exported, "something else under that name").unwrap();
    let removed = me.ok(&["rmtransfer", &seed.id, "--delete-torrent"]);
    assert_eq!(removed["torrent_deleted"], serde_json::Value::Null);
    std::fs::remove_file(&exported).unwrap();
    me.ok(&["download", &url, "--paused"]);
    remove_with_saved_copy(&me, &seed.id, &exported);
}

#[test]
fn errors_from_the_running_engine() {
    let me = TestHome::new();
    me.start();
    let hash = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    let (e, code) = me.err(&["download", hash, "--wait", "--timeout", "1"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("timeout", 9));
    assert!(e["hint"].as_str().unwrap().contains("background"));
    me.fw(&["download", hash])
        .assert()
        .success()
        .stdout(predicate::str::contains("already there"));
    let (e, code) = me.err(&["pause", "ab"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("invalid_input", 5));
    let (e, code) = me.err(&["resume", "ffff"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
    let (_, code) = me.err(&["download", hash, "--peer", "nope"]);
    assert_eq!(code, 5);
    let bad = me.path().join("bad.torrent");
    std::fs::write(&bad, b"garbage").unwrap();
    let (e, _) = me.err(&["download", bad.to_str().unwrap()]);
    assert_eq!(e["code"], "invalid_input");
    me.fw(&["remove", "c12f"])
        .assert()
        .success()
        .stdout(predicate::str::contains("files kept"));

    // Two transfers sharing a prefix make it ambiguous.
    me.ok(&["download", "aaaa111111111111111111111111111111111111"]);
    me.ok(&["download", "aaaa222222222222222222222222222222222222"]);
    let (e, code) = me.err(&["pause", "aaaa"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("conflict", 8));
    me.ok(&["pause", "aaaa1"]);

    // Settings reach the running engine.
    let set = me.ok(&["settings", "set", "upload_limit", "1M"]);
    assert_eq!(set["applied_to_engine"], true);
    me.fw(&["settings", "set", "upload_limit", "0"])
        .assert()
        .success()
        .stdout(predicate::str::contains("applied"));
    let reset = me.ok(&["settings", "reset", "upload_limit"]);
    assert_eq!(reset["applied_to_engine"], true);

    // VPN-Drop protection holds BitTorrent back exactly when there is no VPN.
    me.ok(&["settings", "set", "vpn_required", "on"]);
    let s = me.ok(&["status"]);
    assert_eq!(s["engine"]["vpn_required"], true);
    assert_eq!(s["engine"]["vpn_blocked"], !frostwire::vpn::detect().active);
    me.fw(&["status"])
        .assert()
        .success()
        .stdout(predicate::str::contains("VPN-Drop protection on"));
    me.ok(&["settings", "set", "vpn_required", "off"]);
    assert_eq!(me.ok(&["status"])["engine"]["vpn_blocked"], false);

    // I2P through a (fake) router reaches the engine's settings.
    let sam = common::fake_sam("HELLO REPLY RESULT=OK VERSION=3.3\n").to_string();
    let on = me.ok(&["i2p", "start", "--port", &sam]);
    assert_eq!(on["engine_running"], true);
    assert_eq!(me.ok(&["status"])["engine"]["i2p_enabled"], true);
    me.fw(&["status"])
        .assert()
        .success()
        .stdout(predicate::str::contains("I2P        on"));
    me.ok(&["i2p", "stop"]);

    // A second engine for the same home is refused.
    let out = me
        .fw(&["--json", "start", "--foreground"])
        .output()
        .unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert_eq!(v["data"]["already_running"], true, "{v}");
    let out = me.fw(&["--json", "daemon"]).output().unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert_eq!(v["error"]["code"], "conflict", "{v}");
}

#[test]
fn a_wrong_token_or_a_stale_daemon_file_is_handled() {
    let me = TestHome::new();
    me.start();
    let file = me.path().join("daemon.json");
    let real = std::fs::read_to_string(&file).unwrap();
    let mut info: serde_json::Value = serde_json::from_str(&real).unwrap();
    info["token"] = "0".repeat(32).into();
    std::fs::write(&file, info.to_string()).unwrap();
    let (e, code) = me.err(&["transfers"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("conflict", 8));
    std::fs::write(&file, &real).unwrap();
    me.ok(&["stop"]);

    // A daemon.json left by a crash points nowhere: commands say "not running", start cleans up.
    info["port"] = common::free_port().into();
    std::fs::write(&file, info.to_string()).unwrap();
    let (e, _) = me.err(&["transfers"]);
    assert_eq!(e["code"], "daemon_not_running");
    std::fs::write(&file, "not json").unwrap();
    let (e, _) = me.err(&["transfers"]);
    assert_eq!(e["code"], "daemon_not_running");
    me.start();
    me.ok(&["stop"]);
    std::fs::write(&file, info.to_string()).unwrap();
    assert_eq!(me.ok(&["stop"])["was_running"], false);
    assert!(file.exists(), "only an engine deletes daemon.json");
    me.start();
}

#[cfg(unix)]
fn send_signal(pid: u64, signal: &str) {
    let sent = std::process::Command::new("kill")
        .args([signal, &pid.to_string()])
        .status();
    assert!(sent.unwrap().success());
}

/// Holds a process still until dropped, also when a check fails: a frozen engine can't be stopped.
#[cfg(unix)]
struct Frozen(u64);

#[cfg(unix)]
impl Frozen {
    fn new(pid: u64) -> Self {
        send_signal(pid, "-STOP");
        Frozen(pid)
    }
}

#[cfg(unix)]
impl Drop for Frozen {
    fn drop(&mut self) {
        send_signal(self.0, "-CONT");
    }
}

#[cfg(unix)]
fn engine_pid(me: &TestHome) -> u64 {
    me.ok(&["status"])["engine"]["pid"].as_u64().unwrap()
}

/// It took "did not answer" for "is gone", deleted daemon.json and started a second engine.
#[cfg(unix)]
#[test]
fn an_engine_that_does_not_answer_is_not_replaced() {
    let me = TestHome::new();
    me.start();
    let file = me.path().join("daemon.json");
    let before = std::fs::read_to_string(&file).unwrap();
    let pid = engine_pid(&me);

    let frozen = Frozen::new(pid);
    let replies = std::thread::scope(|s| {
        let start = s.spawn(|| me.json(&["start"]).0);
        let stop = s.spawn(|| me.json(&["stop"]).0);
        [start.join().unwrap(), stop.join().unwrap()]
    });
    for reply in replies {
        assert_eq!(reply["error"]["code"], "timeout", "{reply}");
        let message = reply["error"]["message"].as_str().unwrap();
        assert!(message.contains(&format!("pid {pid}")), "{message}");
    }
    assert_eq!(std::fs::read_to_string(&file).unwrap(), before);

    drop(frozen);
    assert_eq!(engine_pid(&me), pid);
}

/// The port of a crashed engine can belong to another program by now, one that never answers.
#[test]
fn another_program_on_the_old_port_does_not_keep_the_engine_from_starting() {
    let me = TestHome::new();
    let other = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let stale = serde_json::json!({
        "pid": 1, "port": other.local_addr().unwrap().port(), "token": "0".repeat(32),
        "version": "0.1.4", "started_at": 0, "locked": true
    });
    std::fs::write(me.path().join("daemon.json"), stale.to_string()).unwrap();

    me.start();

    assert_eq!(me.ok(&["status"])["running"], true);
}

/// A stopping engine takes no requests while it saves, and deletes daemon.json at its end.
#[cfg(unix)]
#[test]
fn start_waits_for_an_engine_that_is_stopping() {
    let me = TestHome::new();
    me.start();
    for _ in 0..3 {
        let old = engine_pid(&me);
        send_signal(old, "-TERM");
        if me.ok(&["start"])["already_running"] == true {
            // It answered before it saw the signal.
            let home = frostwire::paths::Home::at(me.path());
            assert!(wait_until(Duration::from_secs(30), || {
                frostwire::client::ping(&home).is_err()
            }));
            me.ok(&["start"]);
        }
        assert_ne!(
            engine_pid(&me),
            old,
            "daemon.json is that of the new engine"
        );
    }
}

#[test]
fn the_engine_runs_in_the_foreground() {
    let me = TestHome::new();
    let child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .args([
            "--json",
            "--home",
            me.path().to_str().unwrap(),
            "start",
            "--foreground",
        ])
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::null())
        .spawn()
        .unwrap();
    assert!(wait_until(Duration::from_secs(30), || me
        .json(&["status"])
        .0["data"]["running"]
        == true));
    me.ok(&["stop"]);
    let out = child.wait_with_output().unwrap();
    assert!(out.status.success());
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert_eq!(v["data"]["foreground"], true, "{v}");
}

#[test]
fn two_engines_never_share_a_home() {
    let me = TestHome::new();
    let spawn = || {
        std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
            .args(["--json", "--home", me.path().to_str().unwrap(), "start"])
            .env("NO_COLOR", "1")
            .output()
    };
    let (a, b) = std::thread::scope(|s| {
        let a = s.spawn(spawn);
        let b = s.spawn(spawn);
        (a.join().unwrap().unwrap(), b.join().unwrap().unwrap())
    });
    for out in [&a, &b] {
        assert!(
            out.status.success(),
            "{}",
            String::from_utf8_lossy(&out.stdout)
        );
    }
    let pid = |o: &std::process::Output| {
        serde_json::from_slice::<serde_json::Value>(&o.stdout).unwrap()["data"]["pid"].clone()
    };
    assert_eq!(pid(&a), pid(&b), "both report the one engine");
    me.ok(&["stop"]);
    let log = std::fs::read_to_string(me.path().join("daemon.log")).unwrap();
    assert_eq!(log.matches(" running, pid ").count(), 1, "{log}");
}

#[test]
fn the_command_port_drops_oversized_requests_before_the_token() {
    use std::io::{Read, Write};
    let me = TestHome::new();
    me.start();
    let info: serde_json::Value =
        serde_json::from_slice(&std::fs::read(me.path().join("daemon.json")).unwrap()).unwrap();
    let port = u16::try_from(info["port"].as_u64().unwrap()).unwrap();
    let mut s = std::net::TcpStream::connect(("127.0.0.1", port)).unwrap();
    let _ = s.write_all(&vec![b'x'; 200 * 1024]);
    let mut reply = String::new();
    let _ = s.read_to_string(&mut reply);
    assert!(reply.len() < 1024, "{reply}");
    assert!(!reply.contains(r#""ok":true"#));
    assert_eq!(
        me.ok(&["status"])["running"],
        true,
        "the engine is still up"
    );
}

#[test]
fn upper_case_magnets_are_accepted_and_vpn_drop_refuses_new_transfers() {
    let me = TestHome::new();
    me.start();
    let added = me.ok(&[
        "download",
        "MAGNET:?xt=urn:btih:C12FE1C06BBA254A9DC9F519B335AA7C1367A88A&dn=x",
    ]);
    assert_eq!(
        added["transfer"]["id"],
        "c12fe1c06bba254a9dc9f519b335aa7c1367a88a"
    );
    me.ok(&["pause", "c12f"]);
    me.ok(&["settings", "set", "vpn_required", "on"]);
    if !frostwire::vpn::detect().active {
        let (e, code) = me.err(&["download", "dd8255ecdc7ca55fb0bbf81323d87062db1f6d1c"]);
        assert_eq!((e["code"].as_str().unwrap(), code), ("vpn_required", 10));
        let (e, _) = me.err(&["resume", "c12f"]);
        assert_eq!(e["code"], "vpn_required");
    }
    me.ok(&["settings", "set", "vpn_required", "off"]);
    me.ok(&["resume", "c12f"]);
}

/// A torrent of one file.
const ALBUM: &str =
    "d4:infod6:lengthi1e4:name5:a.bin12:piece lengthi16384e6:pieces20:aaaaaaaaaaaaaaaaaaaaee";

/// A website with [`ALBUM`] at `/album.torrent`.
fn album_server() -> HttpServer {
    let server = HttpServer::start();
    server.add(
        "/album.torrent",
        Page::new("application/x-bittorrent", ALBUM),
    );
    server
}

/// The website would have seen the person's own address before the engine refused.
#[test]
fn a_torrent_link_is_not_fetched_while_vpn_drop_has_no_vpn() {
    if frostwire::vpn::detect().active {
        return;
    }
    let me = TestHome::new();
    let server = album_server();
    me.start();
    me.ok(&["settings", "set", "vpn_required", "on"]);
    let url = server.url("/album.torrent");
    let (e, code) = me.err(&["download", &url]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("vpn_required", 10));
    assert!(server.hits.lock().unwrap().is_empty(), "asked the website");
    me.ok(&["settings", "set", "vpn_required", "off"]);
    me.ok(&["download", &url, "--paused"]);
}

#[test]
fn a_refused_torrent_link_leaves_no_file_behind() {
    let me = TestHome::new();
    let server = album_server();
    me.start();
    let url = server.url("/album.torrent");
    let (e, _) = me.err(&["download", &url, "--only", "*.nothing"]);
    assert_eq!(e["code"], "invalid_input", "{e}");
    let incoming = me.path().join("incoming");
    assert_eq!(std::fs::read_dir(&incoming).unwrap().count(), 0);

    // A file that fw did not fetch is not its own to delete.
    let mine = incoming.join("mine.torrent");
    std::fs::write(&mine, ALBUM).unwrap();
    let path = mine.to_str().unwrap();
    me.err(&["download", path, "--only", "*.nothing"]);
    me.ok(&["download", path, "--paused"]);
    assert!(mine.is_file());
}

/// `fw start` with its output captured returns as soon as the engine answers. On Windows the
/// engine used to inherit the capturing pipes and keep them open, so the reader never saw
/// end-of-file until the engine exited.
#[test]
fn start_returns_while_its_output_is_captured() {
    use std::io::Read;
    let me = TestHome::new();
    let mut child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .args(["--json", "--home", me.path().to_str().unwrap(), "start"])
        .stdout(std::process::Stdio::piped())
        .stderr(std::process::Stdio::piped())
        .spawn()
        .unwrap();
    let mut out = child.stdout.take().unwrap();
    let mut err = child.stderr.take().unwrap();
    let (tx, rx) = std::sync::mpsc::channel();
    std::thread::spawn(move || {
        let mut text = String::new();
        let _ = out.read_to_string(&mut text);
        let mut ignored = String::new();
        let _ = err.read_to_string(&mut ignored);
        let _ = tx.send(text);
    });
    let text = rx
        .recv_timeout(Duration::from_secs(45))
        .expect("fw start's pipes stayed open: the engine inherited them");
    assert!(child.wait().unwrap().success(), "{text}");
    assert!(text.contains("\"ok\":true"), "{text}");
    me.ok(&["stop"]);
}

/// Starting the engine asks for support once, on the terminal and in the log, never in JSON.
#[test]
fn start_says_how_to_support_development() {
    const SUPPORT: &str = "Support development: https://www.frostwire.com/give";
    let me = TestHome::new();
    let out = me.fw(&["start"]).assert().success();
    let text = String::from_utf8_lossy(&out.get_output().stdout).to_string();
    assert_eq!(text.matches(SUPPORT).count(), 1, "{text}");
    let log = me.ok(&["logs"]);
    assert_eq!(log.to_string().matches(SUPPORT).count(), 1, "{log}");
    me.ok(&["stop"]);
    let json = me.ok(&["start"]);
    assert!(!json.to_string().contains("frostwire.com/give"), "{json}");
    me.ok(&["stop"]);
}

#[test]
fn move_puts_the_files_in_another_folder_and_a_restart_keeps_it() {
    let seed = seeder(200_000);
    let me = TestHome::new();
    me.start();
    let peer = format!("127.0.0.1:{}", seed.port);
    let done = me.ok(&[
        "download",
        seed.torrent.to_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "120",
    ]);
    let old = PathBuf::from(done["transfer"]["save_path"].as_str().unwrap());
    let short = &seed.id[..6];
    let target = tempfile::tempdir().unwrap();
    let new = target.path().join("moved here");

    let moved = me.ok(&["move", short, "--dir", new.to_str().unwrap()]);
    assert_eq!(moved["moved"], true, "{moved}");
    assert_eq!(moved["from"], old.to_str().unwrap());
    same_files(seed.content.path(), &new);
    assert!(
        !old.join("album").join("one.bin").exists(),
        "the old copy is gone"
    );
    assert_eq!(me.ok(&["show", short])["save_path"], new.to_str().unwrap());
    let again = me.ok(&["move", short, "--save-dir", new.to_str().unwrap()]);
    assert_eq!(again["moved"], false, "{again}");

    me.ok(&["stop"]);
    me.start();
    assert_eq!(
        me.ok(&["show", short])["save_path"],
        new.to_str().unwrap(),
        "a restart keeps the new folder"
    );

    // A folder that already has its files is refused, and nothing is replaced.
    let taken = target.path().join("taken");
    write_payload(&taken.join("album").join("one.bin"), 10, 1);
    let (e, code) = me.err(&["move", short, "--dir", taken.to_str().unwrap()]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("conflict", 8), "{e}");
    assert_eq!(
        std::fs::metadata(taken.join("album").join("one.bin"))
            .unwrap()
            .len(),
        10
    );
    me.fw(&["move", short, "--dir", target.path().to_str().unwrap()])
        .assert()
        .success()
        .stdout(predicate::str::contains("moved"));
    let (_, code) = me.err(&["move", "ffff", "--dir", "/tmp"]);
    assert_eq!(code, 4);
}

#[test]
fn network_modes_are_kept_and_i2p_only_fails_closed() {
    let seed = seeder(100_000);
    let me = TestHome::new();
    me.start();
    let peer = format!("127.0.0.1:{}", seed.port);
    let torrent = seed.torrent.to_str().unwrap();
    // I2P is off: an I2P only download is refused unless added paused.
    let (e, code) = me.err(&["download", torrent, "--network", "i2p"]);
    assert_eq!(
        (e["code"].as_str().unwrap(), code),
        ("i2p_unavailable", 11),
        "{e}"
    );
    assert!(e["hint"].as_str().unwrap().contains("fw i2p start"), "{e}");
    assert_eq!(me.ok(&["transfers"])["transfers"], serde_json::json!([]));

    let done = me.ok(&[
        "download",
        torrent,
        "--network",
        "clearnet",
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "120",
    ]);
    assert_eq!(done["transfer"]["network"], "clearnet_only", "{done}");
    let short = &seed.id[..6];

    // Switching to I2P only while I2P is off holds it back, and resuming is refused.
    let held = me.ok(&["network", short, "i2p"]);
    assert_eq!(held["network"], "i2p_only", "{held}");
    assert_eq!(held["state"], "paused", "{held}");
    assert_eq!(me.err(&["resume", short]).1, 11);
    me.fw(&["show", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("I2P only"));

    // A restart keeps the network and the hold.
    me.ok(&["stop"]);
    me.start();
    let back = me.ok(&["show", short]);
    assert_eq!(
        (back["network"].as_str(), back["state"].as_str()),
        (Some("i2p_only"), Some("paused")),
        "{back}"
    );

    // I2P on releases the hold; off holds it again.
    me.ok(&["i2p", "start", "--external", "--force"]);
    assert!(
        wait_until(Duration::from_secs(10), || me.ok(&["show", short])["state"]
            != "paused"),
        "I2P on resumes the held transfer"
    );
    me.ok(&["i2p", "stop"]);
    assert!(
        wait_until(Duration::from_secs(10), || me.ok(&["show", short])["state"]
            == "paused"),
        "I2P off holds it again"
    );

    // Back to mixed: it runs again and keeps its data.
    let mixed = me.ok(&["network", short, "mixed"]);
    assert_eq!(mixed["network"], "mixed", "{mixed}");
    assert_ne!(mixed["state"], "paused", "{mixed}");
    assert!(
        wait_until(
            Duration::from_secs(30),
            || me.ok(&["show", short])["progress"] == 1.0
        ),
        "it keeps its data"
    );
    let same = me.ok(&["network", short, "mixed"]);
    assert_eq!(same["network"], "mixed");
    me.fw(&["network", short, "tor"]).assert().code(2);

    // The default for new transfers.
    me.ok(&["settings", "set", "i2p.default_network", "i2p"]);
    let paused = me.ok(&[
        "download",
        "c12fe1c06bba254a9dc9f519b335aa7c1367a88a",
        "--paused",
    ]);
    assert_eq!(paused["transfer"]["network"], "i2p_only", "{paused}");
}

#[test]
fn limits_recheck_announce_and_pausing_everything() {
    let seed = seeder(100_000);
    let me = TestHome::new();
    me.start();
    let peer = format!("127.0.0.1:{}", seed.port);
    me.ok(&[
        "download",
        seed.torrent.to_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "120",
    ]);
    let short = &seed.id[..6];

    let limited = me.ok(&["limit", short, "--down", "2M", "--up", "100K"]);
    assert_eq!(limited["download_limit"], 2 * 1024 * 1024, "{limited}");
    assert_eq!(limited["upload_limit"], 100 * 1024, "{limited}");
    me.fw(&["limit", short]).assert().code(2);
    me.fw(&["show", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("limits"));
    me.ok(&["stop"]);
    me.start();
    let back = me.ok(&["show", short]);
    assert_eq!(
        back["upload_limit"],
        100 * 1024,
        "a restart keeps the limits: {back}"
    );
    let up_only = me.ok(&["limit", short, "--up", "unlimited"]);
    assert_eq!(
        (
            up_only["download_limit"].as_u64(),
            up_only["upload_limit"].as_u64()
        ),
        (Some(2 * 1024 * 1024), Some(0)),
        "{up_only}"
    );

    me.ok(&["recheck", short]);
    assert!(
        wait_until(
            Duration::from_secs(30),
            || me.ok(&["show", short])["progress"] == 1.0
                && me.ok(&["show", short])["state"] == "seeding"
        ),
        "a recheck finds every piece again"
    );
    me.ok(&["announce", short]);

    let second = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    me.ok(&["download", second]);
    let paused = me.ok(&["pause-all"]);
    let states: Vec<&str> = paused["transfers"]
        .as_array()
        .unwrap()
        .iter()
        .map(|t| t["state"].as_str().unwrap())
        .collect();
    assert_eq!(states, vec!["paused", "paused"], "{paused}");
    let resumed = me.ok(&["resume-all"]);
    assert!(
        resumed["transfers"]
            .as_array()
            .unwrap()
            .iter()
            .all(|t| t["state"] != "paused"),
        "{resumed}"
    );
    assert_eq!(me.err(&["recheck", "ffff"]).1, 4);
}

#[test]
fn the_ip_filter_blocks_a_peer_until_it_is_cleared() {
    let seed = seeder(100_000);
    let me = TestHome::new();
    me.start();
    let blocked = me.ok(&["ipfilter", "add", "127.0.0.1", "::1"]);
    assert_eq!(
        blocked["applied"], true,
        "the running engine applies it: {blocked}"
    );
    let peer = format!("127.0.0.1:{}", seed.port);
    let torrent = seed.torrent.to_str().unwrap();
    let (e, code) = me.err(&[
        "download",
        torrent,
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "4",
    ]);
    assert_eq!(code, 9, "the only peer is blocked, so it times out: {e}");
    assert_eq!(me.ok(&["show", &seed.id[..6]])["progress"], 0.0);

    let cleared = me.ok(&["ipfilter", "clear"]);
    assert_eq!(cleared["applied"], true);
    me.ok(&["stop"]);
    me.start();
    let (done, code) = me.json(&[
        "download",
        torrent,
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "120",
    ]);
    assert_eq!(
        code,
        0,
        "{done}\nfilter: {}\nmine: {}\nits peers: {}\nthe seed: {}\nits peers: {}",
        me.json(&["ipfilter", "list"]).0,
        me.json(&["show", &seed.id]).0,
        me.json(&["peers", &seed.id]).0,
        seed.home.json(&["show", &seed.id]).0,
        seed.home.json(&["peers", &seed.id]).0,
    );
    assert_eq!(done["data"]["transfer"]["progress"], 1.0, "{done}");
}

#[test]
fn peers_and_trackers_of_a_transfer() {
    let seed = seeder(2_000_000);
    let me = TestHome::new();
    me.start();
    let peer = format!("127.0.0.1:{}", seed.port);
    let short = &seed.id[..6];
    me.ok(&["download", seed.torrent.to_str().unwrap(), "--peer", &peer]);
    // Slow, so the peers stay connected while the test looks at them.
    me.ok(&["limit", short, "--down", "20K"]);
    assert!(
        wait_until(Duration::from_secs(30), || {
            me.ok(&["peers", short])["peers"]
                .as_array()
                .is_some_and(|p| {
                    p.iter()
                        .any(|p| p["address"] == peer.as_str() && p["seed"] == true)
                })
        }),
        "the downloader lists the seed"
    );
    let mine = me.ok(&["peers", short]);
    let theirs = &mine["peers"][0];
    assert_eq!(theirs["seed"], true, "{mine}");
    assert_eq!(theirs["kind"], "bittorrent");
    let at_seed = seed.home.ok(&["peers", short]);
    assert!(
        at_seed["peers"]
            .as_array()
            .unwrap()
            .iter()
            .any(|p| p["seed"] == false
                && p["sources"]
                    .as_array()
                    .unwrap()
                    .iter()
                    .any(|s| s == "incoming")),
        "the seed lists the downloader as an incoming peer: {at_seed}"
    );
    me.fw(&["peers", short])
        .assert()
        .success()
        .stdout(predicate::str::contains(peer.as_str()));

    let none = me.ok(&["trackers", short]);
    assert_eq!(none["trackers"], serde_json::json!([]), "{none}");
    let a = "udp://127.0.0.1:9/announce";
    let b = "http://127.0.0.1:9/announce";
    let added = me.ok(&["trackers", short, "--add", a, "--add", b, "--add", a]);
    let urls: Vec<&str> = added["trackers"]
        .as_array()
        .unwrap()
        .iter()
        .map(|t| t["url"].as_str().unwrap())
        .collect();
    assert_eq!(urls, vec![a, b], "{added}");
    assert_eq!(me.err(&["trackers", short, "--add", "ftp://x/"]).1, 5);
    assert_eq!(
        me.err(&["trackers", short, "--remove", "udp://nope:1/a"]).1,
        4
    );
    me.fw(&["trackers", short])
        .assert()
        .success()
        .stdout(predicate::str::contains("tier 0"));
    let left = me.ok(&["trackers", short, "--remove", a]);
    assert_eq!(left["trackers"].as_array().unwrap().len(), 1, "{left}");
    assert_eq!(left["trackers"][0]["url"], b);
    me.ok(&["stop"]);
    me.start();
    let kept = me.ok(&["trackers", short]);
    assert_eq!(
        kept["trackers"].as_array().unwrap().len(),
        1,
        "a restart keeps them: {kept}"
    );
    assert_eq!(me.err(&["peers", "ffffffff"]).1, 4);
}

fn assert_web_failure_falls_back_to_mesh(asker: &TestHome, seed: &Seeder) {
    let unavailable = asker
        .fw(&[
            "--json",
            "search",
            "-e",
            "icebridge,nyaa",
            "--timeout",
            "1",
            "album",
        ])
        .env("FW_SEARCH_NYAA_URL", "http://127.0.0.1:9")
        .output()
        .unwrap();
    let mixed: serde_json::Value = serde_json::from_slice(&unavailable.stdout).unwrap();
    assert_eq!(mixed["data"]["results"][0]["info_hash"], seed.id, "{mixed}");
}

#[test]
fn icebridge_forwarded_search_download_and_withdrawal() {
    let seed = seeder(500_000);
    let relay = TestHome::new();
    relay.start();
    let asker = TestHome::new();
    asker.start();
    relay.mesh_key(1);
    seed.home.mesh_key(2);
    asker.mesh_key(3);
    // This is about what is shared by hand.
    for home in [&seed.home, &relay, &asker] {
        home.ok(&["settings", "set", "icebridge.share_seeding", "off"]);
    }
    let reserve = || std::net::UdpSocket::bind("127.0.0.1:0").unwrap();
    let sockets = [reserve(), reserve(), reserve()];
    let [central, source, client] = sockets.each_ref().map(|s| s.local_addr().unwrap());
    drop(sockets);
    let addr = central.to_string();
    let launch = |home: &TestHome, port: u16| {
        home.ok(&[
            "icebridge",
            "start",
            "--local",
            "--peer",
            &addr,
            "--port",
            &port.to_string(),
        ]);
    };
    let status = ["icebridge", "status"];
    let search = ["search", "--engine", "icebridge", "--timeout", "1", "album"];
    asker.err(&search);
    relay.ok(&[
        "icebridge",
        "start",
        "--local",
        "--port",
        &central.port().to_string(),
        "--peer",
        &source.to_string(),
        "--peer",
        &client.to_string(),
    ]);
    launch(&seed.home, source.port());
    launch(&asker, client.port());
    assert!(wait_until(
        Duration::from_secs(12),
        || relay.ok(&status)["peers"] == 2
            && asker.ok(&status)["peers"] == 1
            && seed.home.ok(&status)["peers"] == 1
    ));
    assert_eq!(asker.ok(&status)["peers"], 1);
    assert_eq!(seed.home.ok(&status)["peers"], 1);
    assert_eq!(asker.ok(&search)["results"], serde_json::json!([]));
    let share = ["icebridge", "share", seed.torrent.to_str().unwrap()];
    let shared = seed.home.ok(&share);
    assert_eq!(seed.home.ok(&share)["shared"], shared["shared"]);
    assert_eq!(shared["shared"][0], seed.id);
    let result = asker.ok(&search);
    assert_eq!(result["results"][0]["info_hash"], seed.id, "{result}");
    assert_eq!(result["results"][0]["engine"], "icebridge");
    check_i2p_handoff(&relay, &result["results"][0]);
    assert_eq!(asker.ok(&status)["peers"], 1);
    let peer = format!("127.0.0.1:{}", seed.port);
    let got = asker.ok(&[
        "download",
        result["results"][0]["magnet"].as_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "60",
    ]);
    assert_eq!(got["transfer"]["progress"], 1.0);
    same_files(
        seed.content.path(),
        std::path::Path::new(got["transfer"]["save_path"].as_str().unwrap()),
    );
    asker.ok(&["settings", "set", "search.web", "off"]);
    assert_eq!(
        asker.ok(&["search", "album", "--timeout", "1"])["results"][0]["info_hash"],
        seed.id
    );
    assert_web_failure_falls_back_to_mesh(&asker, &seed);
    assert_eq!(seed.home.ok(&status)["shared"], shared["shared"]);
    assert_eq!(relay.ok(&search)["results"][0]["info_hash"], seed.id);
    seed.home.err(&["icebridge", "unshare", "bad"]);
    seed.home.ok(&["icebridge", "unshare", &seed.id]);
    assert_eq!(relay.ok(&search)["results"], serde_json::json!([]));
    assert_eq!(asker.ok(&search)["results"], serde_json::json!([]));
    seed.home.ok(&share);
    seed.home.ok(&["stop"]);
    seed.home.start();
    assert_eq!(seed.home.ok(&status)["shared"], shared["shared"]);
    assert_eq!(asker.ok(&["icebridge", "stop"])["running"], false);
    asker.err(&search);
}
#[test]
fn icebridge_disabled_and_private_by_default() {
    let home = TestHome::new();
    home.start();
    assert_eq!(home.ok(&["icebridge", "status"])["running"], false);
    home.mesh_key(1);
    home.err(&["icebridge", "start", "--local", "--peer", "192.0.2.1:9999"]);
    home.ok(&["icebridge", "start", "--local"]);
    home.err(&["icebridge", "start", "--local"]);
    let (error, _) = home.err(&["search", "-e", "icebridge", "query"]);
    assert!(error["hint"].as_str().unwrap().contains("icebridge status"));
    assert!(home.ok(&["icebridge", "status"])["dht"].is_null());
    let file = home.path().join("private.bin");
    write_payload(&file, 256, 1);
    let private = home.ok(&[
        "create-torrent",
        file.to_str().unwrap(),
        "--private",
        "--no-default-trackers",
    ]);
    let (error, _) = home.err(&[
        "icebridge",
        "share",
        private["created"]["torrent_file"].as_str().unwrap(),
    ]);
    assert!(
        error["message"].as_str().unwrap().contains("private"),
        "{error}"
    );
    assert_eq!(
        home.ok(&["icebridge", "status"])["shared"],
        serde_json::json!([])
    );
    home.ok(&["icebridge", "stop"]);
    home.ok(&["stop"]);
    home.start();
    assert_eq!(home.ok(&["icebridge", "status"])["running"], false);
}

#[test]
fn icebridge_discovers_peers_via_private_dht() {
    use icebridge::dht::Rendezvous;
    let settings = icebridge::dht::DhtSettings {
        restrict_routing_ips: false,
        restrict_search_ips: false,
        ignore_dark_internet: false,
        ..Default::default()
    };
    let bind = || Rendezvous::bind_with("127.0.0.1:0".parse().unwrap(), settings.clone()).unwrap();
    let router = bind();
    let addr = router.local_addr();
    let _network: Vec<_> = (0..4)
        .map(|_| {
            let d = bind();
            d.bootstrap_endpoints(vec![addr]).unwrap();
            d
        })
        .collect();
    let a = TestHome::new();
    let b = TestHome::new();
    a.start();
    b.start();
    a.mesh_key(1);
    b.mesh_key(2);
    let boot = addr.to_string();
    let args = ["icebridge", "start", "--local", "--bootstrap", &boot];
    a.err(&[
        "icebridge",
        "start",
        "--local",
        "--bootstrap",
        "192.0.2.1:1234",
    ]);
    let path = a.path().join("discovery.bin");
    write_payload(&path, 1024, 5);
    let torrent = a.ok(&[
        "create-torrent",
        path.to_str().unwrap(),
        "--no-default-trackers",
    ]);
    let advertised = a.ok(&args)["port"].as_u64().unwrap();
    a.ok(&[
        "icebridge",
        "share",
        torrent["created"]["torrent_file"].as_str().unwrap(),
    ]);
    // Make the publisher discoverable before the client probes it. Otherwise
    // both nodes can start their first handshake simultaneously on a busy runner.
    let topic = icebridge::rendezvous::TOPIC_PEERS;
    assert!(
        wait_until(Duration::from_secs(25), || {
            router
                .find(topic, Duration::from_secs(1))
                .iter()
                .any(|peer| u64::from(peer.port()) == advertised)
        }),
        "no publisher on the private DHT: {}",
        a.ok(&["icebridge", "status"])
    );
    let client_port = b.ok(&args)["port"].as_u64().unwrap();
    // Loopback peers must probe each other to enter both registries.
    // Publish the return route on the private bootstrap topic while b
    // completes its own announces. Neither client receives a direct peer.
    router
        .announce_bootstrap(client_port.try_into().unwrap())
        .unwrap();
    let status = ["icebridge", "status"];
    assert!(
        wait_until(Duration::from_secs(40), || a.ok(&status)["peers"] == 1
            && b.ok(&status)["peers"] == 1),
        "DHT peers not found: {} / {}",
        a.ok(&status),
        b.ok(&status)
    );
    let report = b.ok(&status);
    assert!(
        report["dht"]["routing_nodes"].as_u64().unwrap() > 0,
        "{report}"
    );
    assert!(report["packets_in"].as_u64().unwrap() > 0, "{report}");
    assert!(report["packets_out"].as_u64().unwrap() > 0, "{report}");
    b.fw(&status)
        .assert()
        .success()
        .stdout(predicates::str::contains("routing nodes"));
    let found = b.ok(&["search", "-e", "icebridge", "--timeout", "1", "discovery"]);
    assert_eq!(
        found["results"][0]["info_hash"], torrent["created"]["info"]["id"],
        "{found}"
    );
}

#[test]
fn icebridge_finds_a_peer_advertised_only_on_the_bootstrap_topic() {
    use icebridge::dht::{DhtSettings, Rendezvous};
    let bind = || {
        Rendezvous::bind_with(
            "127.0.0.1:0".parse().unwrap(),
            DhtSettings {
                restrict_routing_ips: false,
                restrict_search_ips: false,
                ignore_dark_internet: false,
                ..Default::default()
            },
        )
        .unwrap()
    };
    let router = bind();
    let addr = router.local_addr();
    let publisher = bind();
    publisher.bootstrap_endpoints(vec![addr]).unwrap();
    let seed = TestHome::new();
    let client = TestHome::new();
    seed.start();
    client.start();
    seed.mesh_key(1);
    client.mesh_key(2);
    let port = seed.ok(&["icebridge", "start", "--local"])["port"]
        .as_u64()
        .unwrap();
    publisher
        .announce_bootstrap(u16::try_from(port).unwrap())
        .unwrap();
    client.ok(&[
        "icebridge",
        "start",
        "--local",
        "--bootstrap",
        &addr.to_string(),
    ]);
    assert!(
        wait_until(Duration::from_secs(12), || {
            let r = client.ok(&["icebridge", "status"]);
            r["peers"] == 1 && r["dht"]["candidates"].as_u64().unwrap() > 0
        }),
        "no handshake with the bootstrap-only seed"
    );
}

#[test]
fn icebridge_rejects_corrupt_identity_and_weak_proof_and_recovers() {
    let home = TestHome::new();
    home.start();
    let key = home.path().join("identity.dat");
    let start = ["icebridge", "start", "--local"];
    std::fs::write(&key, b"broken").unwrap();
    home.err(&start);
    assert_eq!(std::fs::read(&key).unwrap(), b"broken");
    let weak = icebridge::identity_file::IdentityFile::new([7; 32], [9; 32]);
    std::fs::write(&key, weak.encode()).unwrap();
    let (err, _) = home.err(&start);
    assert!(err["message"].as_str().unwrap().contains("20-bit"));
    assert!(!home.path().join("icebridge.json").exists());
    home.mesh_key(2);
    home.ok(&start);
    home.err(&["icebridge", "share", key.to_str().unwrap()]);
    assert_eq!(
        home.ok(&["icebridge", "status"])["shared"],
        serde_json::json!([])
    );
    home.ok(&["stop"]);
    std::fs::write(home.path().join("icebridge.json"), b"broken").unwrap();
    home.start();
    assert_eq!(home.ok(&["icebridge", "status"])["running"], false);
    home.ok(&["icebridge", "stop"]);
    home.ok(&start);
}

/// libtorrent tries a port once. On a busy machine that left engines that nobody could reach.
#[test]
fn a_bittorrent_port_that_failed_is_tried_again() {
    let me = TestHome::new();
    // An address of documentation (RFC 5737), which no computer has.
    me.ok(&["settings", "set", "listen_interfaces", "192.0.2.1:0"]);
    me.start();
    let failures = || {
        std::fs::read_to_string(me.path().join("daemon.log"))
            .unwrap_or_default()
            .matches("no BitTorrent port: ")
            .count()
    };
    assert!(wait_until(Duration::from_secs(15), || failures() >= 2));
    assert_eq!(me.ok(&["status"])["engine"]["listen_port"], 0);
    // It listens once it can.
    me.ok(&["settings", "set", "listen_interfaces", "127.0.0.1:0"]);
    assert_ne!(me.listen_port(), 0);
}

#[test]
fn network_boundary_refuses_to_fetch_torrent_urls_over_http_for_i2p() {
    let me = TestHome::new();
    me.start();
    let server = HttpServer::start();
    let url = server.url("/album.torrent");
    let (_, explicit) = me.err(&["download", &url, "--network", "i2p", "--paused"]);
    me.ok(&["settings", "set", "i2p.default_network", "i2p"]);
    let (_, implicit) = me.err(&["download", &url]);
    assert!(server.hits.lock().unwrap().is_empty());
    assert_eq!((explicit, implicit), (5, 5));
    assert_eq!(me.err(&["download", &url, "--network", "clearnet"]).1, 6);
    assert_eq!(server.hits.lock().unwrap().len(), 1);
}

#[test]
fn network_boundary_rejects_conflicting_duplicate_downloads() {
    let me = TestHome::new();
    me.start();
    let id = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    me.ok(&["download", id, "--network", "clearnet", "--paused"]);
    for mode in ["i2p", "mixed"] {
        let (err, code) = me.err(&["download", id, "--network", mode]);
        assert_eq!(code, 5, "{err}");
        assert!(err["hint"].as_str().unwrap().contains("fw network"));
    }
    for args in [
        &["download", id][..],
        &["download", id, "--network", "clearnet"],
    ] {
        let result = me.ok(args);
        assert_eq!(result["added"], false);
        assert_eq!(result["transfer"]["network"], "clearnet_only");
    }
}

/// A search result carries a hash. The I2P tracker comes from the publisher separately.
/// Keep the transfer paused so this checks the handoff without touching a public network.
fn check_i2p_handoff(home: &TestHome, row: &serde_json::Value) {
    let id = row["info_hash"].as_str().unwrap();
    assert_eq!(row["magnet"], format!("magnet:?xt=urn:btih:{id}"));
    let tracker = "http://tracker.example.i2p/announce";
    let made = home.ok(&["magnet", "make", id, "--tracker", tracker]);
    let added = home.ok(&[
        "download",
        made["magnet"].as_str().unwrap(),
        "--network",
        "i2p",
        "--paused",
    ]);
    assert_eq!(added["transfer"]["id"], id);
    assert_eq!(added["transfer"]["network"], "i2p_only");
    assert_eq!(added["transfer"]["state"], "paused");
    let list = home.ok(&["trackers", id]);
    assert_eq!(list["trackers"][0]["url"], tracker, "{list}");
}

#[test]
fn magnet_text_stays_on_one_line() {
    let home = TestHome::new();
    home.start();
    let id = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
    let magnet = format!("magnet:?xt=urn:btih:{id}&dn=日%1B]52;c;aGk=%07%0Ax%C2%9Bz");
    let name = "日 ]52;c;aGk=  x z";
    for args in [
        &["download", &magnet, "--paused"][..],
        &["transfers"],
        &["show", id],
        &["files", id],
        &["trackers", id],
        &["magnet", "parse", &magnet],
    ] {
        let result = home.fw(args).assert().success().stderr("");
        let text = std::str::from_utf8(&result.get_output().stdout).unwrap();
        assert!(
            text.chars().all(|c| !c.is_control() || c == '\n'),
            "{text:?}"
        );
        assert!(text.contains(name), "{text:?}");
    }
    assert_eq!(home.ok(&["show", id])["name"], name);
    let parsed = home.ok(&["magnet", "parse", &magnet]);
    assert_eq!(parsed["magnet"], magnet);
    assert_eq!(parsed["parsed"]["name"], name);
}

#[test]
fn only_the_shown_addresses_and_paths_change() {
    use frostwire::{app, files::FilesReport, output::Style, peers};
    let url = "http://127.0.0.1:1/a\x1b[31m\n\u{9b}b";
    let entry = rlibtorrent::AnnounceEntry {
        url: url.into(),
        tracker_id: String::new(),
        tier: 0,
        fail_limit: 0,
        source: 1,
        verified: false,
        endpoints: vec![],
    };
    let trackers = peers::TrackersReport {
        id: String::new(),
        name: String::new(),
        trackers: vec![peers::TrackerState::from_entry(&entry)],
        web_seeds: vec![url.into()],
    };
    assert_eq!(trackers.trackers[0].url, url, "--remove compares it");
    let mut files = FilesReport::example();
    files.files[0].path = url.into();

    let plain = Style { color: false };
    let shown = "http://127.0.0.1:1/a [31m  b";
    let text = app::render_trackers(&trackers, plain);
    assert_eq!(text.matches(shown).count(), 2, "{text:?}");
    let text = app::render_files(&files, plain);
    assert!(text.contains(shown), "{text:?}");
}
