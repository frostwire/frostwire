// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Seeding limits end to end: real engines on loopback, a real upload for the ratio, and an
//! engine driven with a clock of the test's own for the time limit.

mod common;

use common::{TestHome, wait_until, write_payload};
use frostwire::seeding::{
    Choice, Meter, Overrides, Policy, Ratio, SeedOptions, StopReason, verdict,
};
use frostwire::transfer::TransferState;
use frostwire::units::{parse_duration, parse_ratio};
use serde_json::Value;
use std::path::PathBuf;
use std::time::{Duration, Instant};

struct Published {
    home: TestHome,
    torrent: PathBuf,
    id: String,
    port: u16,
    content: tempfile::TempDir,
}

/// An engine publishing a torrent of `size` bytes with `create-torrent --seed`.
fn published(size: usize) -> Published {
    let home = TestHome::new();
    home.start();
    let content = tempfile::tempdir().unwrap();
    let file = content.path().join("song.bin");
    write_payload(&file, size, 3);
    let made = home.ok(&[
        "create-torrent",
        file.to_str().unwrap(),
        "--no-default-trackers",
        "--seed",
    ]);
    let id = made["created"]["info"]["id"].as_str().unwrap().to_string();
    let torrent = PathBuf::from(made["created"]["torrent_file"].as_str().unwrap());
    wait_state(&home, &id, "seeding");
    let port = home.listen_port();
    Published {
        home,
        torrent,
        id,
        port,
        content,
    }
}

fn show(home: &TestHome, id: &str) -> Value {
    home.ok(&["show", id])
}

fn wait_state(home: &TestHome, id: &str, state: &str) {
    assert!(
        wait_until(Duration::from_secs(40), || show(home, id)["state"] == state),
        "never {state}: {}",
        show(home, id)
    );
}

fn wait_stopped(home: &TestHome, id: &str, reason: &str) {
    assert!(
        wait_until(Duration::from_secs(30), || show(home, id)["stop_reason"]
            == reason),
        "never stopped for {reason}: {}",
        show(home, id)
    );
    assert_eq!(show(home, id)["state"], "paused");
}

/// Downloads `p` into `me` and waits, with `extra` arguments.
fn fetch(me: &TestHome, p: &Published, extra: &[&str]) -> Value {
    let peer = format!("127.0.0.1:{}", p.port);
    let mut args = vec![
        "download",
        p.torrent.to_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "60",
    ];
    args.extend_from_slice(extra);
    me.ok(&args)
}

#[test]
fn no_seed_survives_restarts_and_requires_an_explicit_override() {
    let p = published(300_000);
    let me = TestHome::new();
    me.start();
    let got = fetch(&me, &p, &["--no-seed"]);
    assert_eq!(got["transfer"]["progress"], 1.0, "{got}");
    wait_stopped(&me, &p.id, "no_seed");
    assert_eq!(show(&me, &p.id)["sharing"]["no_seed"], true);
    me.ok(&["stop"]);
    me.start();
    let back = show(&me, &p.id);
    assert_eq!(
        (back["state"].as_str(), back["stop_reason"].as_str()),
        (Some("paused"), Some("no_seed")),
        "{back}"
    );
    // Not resumed by resume-all, which is for what a person paused.
    me.ok(&["resume-all"]);
    assert_eq!(show(&me, &p.id)["stop_reason"], "no_seed");
    assert_eq!(me.err(&["resume", &p.id]).1, 8);
    assert_eq!(show(&me, &p.id)["stop_reason"], "no_seed");
    me.ok(&["resume", &p.id, "--unlimited"]);
    wait_state(&me, &p.id, "seeding");
    std::thread::sleep(Duration::from_secs(3));
    let t = show(&me, &p.id);
    assert_eq!(t["state"], "seeding", "{t}");
    assert!(t.get("stop_reason").is_none(), "{t}");
}

#[test]
fn the_global_switch_leaves_what_you_publish_and_a_transfer_can_override_it() {
    let p = published(200_000);
    p.home.ok(&["settings", "set", "seeding", "off"]);
    std::thread::sleep(Duration::from_secs(3));
    assert_eq!(show(&p.home, &p.id)["state"], "seeding");
    let me = TestHome::new();
    me.ok(&["settings", "set", "seeding", "off"]);
    me.start();
    fetch(&me, &p, &["--seed-ratio", "unlimited"]);
    wait_state(&me, &p.id, "seeding");
    me.ok(&["limit", &p.id, "--seed-ratio", "default"]);
    wait_stopped(&me, &p.id, "no_seed");
    // An explicit limit on what you publish does stop it.
    p.home.ok(&["limit", &p.id, "--no-seed"]);
    wait_stopped(&p.home, &p.id, "no_seed");
    p.home.ok(&["limit", &p.id, "--seed-defaults"]);
    wait_state(&p.home, &p.id, "seeding");
}

#[test]
fn data_already_on_disk_follows_the_same_rules() {
    let p = published(200_000);
    let me = TestHome::new();
    me.start();
    let dir = p.content.path().to_str().unwrap();
    let got = me.ok(&[
        "download",
        p.torrent.to_str().unwrap(),
        "--dir",
        dir,
        "--no-seed",
        "--wait",
        "--timeout",
        "30",
    ]);
    assert_eq!(got["transfer"]["progress"], 1.0, "{got}");
    wait_stopped(&me, &p.id, "no_seed");
    assert_eq!(show(&me, &p.id)["sharing"]["uploaded_bytes"], 0);
}

#[test]
fn a_ratio_limit_counts_what_was_uploaded_across_restarts() {
    let p = published(400_000);
    let me = TestHome::new();
    me.ok(&["settings", "set", "seed_ratio_limit", "5"]);
    me.start();
    fetch(&me, &p, &[]);
    wait_state(&me, &p.id, "seeding");
    // The publisher leaves: the next downloader can only get it from `me`.
    p.home.ok(&["stop"]);
    let other = TestHome::new();
    other.start();
    let peer = format!("127.0.0.1:{}", me.listen_port());
    other.ok(&[
        "download",
        p.torrent.to_str().unwrap(),
        "--peer",
        &peer,
        "--wait",
        "--timeout",
        "60",
    ]);
    assert!(wait_until(Duration::from_secs(30), || {
        show(&me, &p.id)["sharing"]["ratio"]
            .as_f64()
            .is_some_and(|r| r >= 0.99)
    }));
    let uploaded = show(&me, &p.id)["sharing"]["uploaded_bytes"]
        .as_u64()
        .unwrap();
    assert_eq!(show(&me, &p.id)["state"], "seeding");
    me.ok(&["stop"]);
    me.start();
    assert!(
        show(&me, &p.id)["sharing"]["uploaded_bytes"]
            .as_u64()
            .unwrap()
            >= uploaded,
        "the count survives a restart"
    );
    // A lower limit of its own is reached already.
    me.ok(&["limit", &p.id, "--seed-ratio", "1"]);
    wait_stopped(&me, &p.id, "ratio");
    assert_eq!(show(&me, &p.id)["sharing"]["ratio_limit"], 1.0);
    // Raising the limit of that transfer starts it again.
    me.ok(&["limit", &p.id, "--seed-ratio", "10"]);
    wait_state(&me, &p.id, "seeding");
}

#[test]
fn a_time_limit_stops_a_running_engine() {
    let p = published(100_000);
    let me = TestHome::new();
    me.start();
    fetch(&me, &p, &["--seed-time", "3s"]);
    wait_stopped(&me, &p.id, "time");
    assert!(
        show(&me, &p.id)["sharing"]["seeding_seconds"]
            .as_u64()
            .unwrap()
            >= 3
    );
}

#[test]
fn contradicting_or_bad_seeding_flags_are_refused() {
    let me = TestHome::new();
    for args in [
        ["download", "x", "--no-seed", "--seed-ratio", "1"].as_slice(),
        &["download", "x", "--no-seed", "--seed-time", "1h"],
        &["limit", "abcd", "--no-seed", "--seed"],
        &["download", "x", "--seed-ratio", "-1"],
        &["download", "x", "--seed-time", "soon"],
    ] {
        let out = me.fw(args).output().unwrap();
        assert_eq!(out.status.code(), Some(2), "{args:?}");
    }
    me.err(&["settings", "set", "seed_time_limit", "soon"]);
}

/// An engine in this process (no daemon thread ticking), seeding data already on disk.
fn engine_with_content() -> (
    frostwire::engine::Engine,
    frostwire::paths::Home,
    tempfile::TempDir,
    String,
) {
    let dir = tempfile::tempdir().unwrap();
    let home = frostwire::paths::Home::at(dir.path().join("home"));
    home.ensure().unwrap();
    let settings = frostwire::settings::Settings {
        listen_interfaces: "127.0.0.1:0".into(),
        dht: false,
        lsd: false,
        upnp: false,
        natpmp: false,
        save_dir: dir.path().to_path_buf(),
        ..Default::default()
    };
    settings.save(&home).unwrap();
    let file = dir.path().join("data.bin");
    write_payload(&file, 100_000, 11);
    let options = frostwire::create::CreateOptions {
        output: Some(dir.path().join("data.torrent")),
        default_trackers: false,
        ..Default::default()
    };
    let made = frostwire::create::create(&file, &options).unwrap();
    let engine = frostwire::engine::Engine::start(home.clone()).unwrap();
    let added = engine
        .add_seeding(
            &frostwire::protocol::AddSource::TorrentFile(made.torrent_file),
            None,
            &[],
            false,
            &frostwire::files::Selection::default(),
            &seed_time(100),
            false,
        )
        .unwrap();
    let id = added.transfer.id;
    assert!(wait_until(Duration::from_secs(30), || {
        engine.get(&id).unwrap().state == TransferState::Seeding
    }));
    (engine, home, dir, id)
}

fn seed_time(seconds: u64) -> SeedOptions {
    SeedOptions {
        time: Some(Choice::Set(seconds)),
        ..SeedOptions::default()
    }
}

/// Advances the engine's seeding clock by `seconds`, ten at a time.
fn pass(engine: &frostwire::engine::Engine, clock: &mut Instant, seconds: u64) {
    engine.seed_tick(*clock);
    for _ in 0..seconds / 10 {
        *clock += Duration::from_secs(10);
        engine.seed_tick(*clock);
    }
}

#[test]
fn seeding_time_counts_only_while_seeding_and_survives_a_restart() {
    let (engine, home, _dir, id) = engine_with_content();
    let mut clock = Instant::now();
    engine.seed_tick(clock);
    // What it really seeded before this clock took over; not zero on a busy machine.
    let before = engine.get(&id).unwrap().sharing.seeding_seconds;
    assert!(before < 10, "{before}");
    pass(&engine, &mut clock, 40);
    assert_eq!(
        engine.get(&id).unwrap().sharing.seeding_seconds,
        before + 40
    );
    // Paused time does not count, and neither does the time the engine is off.
    engine.pause(&id).unwrap();
    pass(&engine, &mut clock, 500);
    assert_eq!(
        engine.get(&id).unwrap().sharing.seeding_seconds,
        before + 40
    );
    engine.resume(&id).unwrap();
    engine.shutdown();
    clock += Duration::from_secs(3600);
    let engine = frostwire::engine::Engine::start(home).unwrap();
    assert!(wait_until(Duration::from_secs(30), || {
        engine.get(&id).unwrap().state == TransferState::Seeding
    }));
    pass(&engine, &mut clock, 50);
    let t = engine.get(&id).unwrap();
    assert_eq!(
        (t.sharing.seeding_seconds, t.stop_reason),
        (before + 90, None),
        "{t:?}"
    );
    pass(&engine, &mut clock, 10);
    let t = engine.get(&id).unwrap();
    assert_eq!(t.stop_reason, Some(StopReason::Time), "{t:?}");
    assert_eq!((t.state, t.is_complete()), (TransferState::Paused, true));
    assert!(engine.resume(&id).is_err());
    engine.set_seeding(&id, &seed_time(0)).unwrap();
    pass(&engine, &mut clock, 100);
    let t = engine.get(&id).unwrap();
    assert_eq!((t.stop_reason, t.sharing.time_limit_seconds), (None, None));
    let t = engine.set_seeding(&id, &seed_time(100)).unwrap();
    assert_eq!(t.stop_reason, Some(StopReason::Time), "{t:?}");
    engine.shutdown();
}

/// Seeding read and rewrote each transfer's record all the time: 100 of them kept a disk busy.
#[test]
fn seeding_leaves_the_record_file_alone_for_ten_minutes() {
    let (engine, home, _dir, id) = engine_with_content();
    engine.set_seeding(&id, &seed_time(700)).unwrap();
    let file = home.transfers_dir().join(format!("{id}.json"));
    let saved = || std::fs::read_to_string(&file).unwrap();
    let mut clock = Instant::now();
    engine.seed_tick(clock);
    let before = saved();
    pass(&engine, &mut clock, 540);
    assert_eq!(saved(), before);
    pass(&engine, &mut clock, 120);
    assert_ne!(saved(), before);
    // The limit is known without reading the file.
    std::fs::write(&file, "unreadable").unwrap();
    pass(&engine, &mut clock, 100);
    let t = engine.get(&id).unwrap();
    assert_eq!(t.stop_reason, Some(StopReason::Time), "{t:?}");
    assert!(saved().contains("seeded_ms"), "{}", saved());
    engine.shutdown();
}

/// Counters that could not be saved, for example on a full disk, are saved when the engine stops.
#[cfg(unix)]
#[test]
fn counters_that_could_not_be_saved_are_saved_at_shutdown() {
    use std::os::unix::fs::PermissionsExt;
    let (engine, home, _dir, id) = engine_with_content();
    let folder = home.transfers_dir();
    let allow = |mode| {
        std::fs::set_permissions(&folder, std::fs::Permissions::from_mode(mode)).unwrap();
    };
    let seeded = || {
        let bytes = std::fs::read(folder.join(format!("{id}.json"))).unwrap();
        let record: Value = serde_json::from_slice(&bytes).unwrap();
        record["seeded_ms"].as_u64().unwrap_or(0)
    };
    engine.set_seeding(&id, &seed_time(5000)).unwrap();
    let mut clock = Instant::now();
    engine.seed_tick(clock);
    allow(0o500);
    if std::fs::write(folder.join("probe"), "").is_ok() {
        allow(0o700);
        return; // root may write anywhere
    }
    pass(&engine, &mut clock, 610);
    assert!(seeded() < 600_000);
    engine.pause(&id).unwrap();
    allow(0o700);
    engine.shutdown();
    assert!(seeded() >= 600_000, "{}", seeded());
}

#[test]
fn a_transfer_added_again_starts_counting_from_zero() {
    let (engine, _home, dir, id) = engine_with_content();
    let mut clock = Instant::now();
    pass(&engine, &mut clock, 50);
    assert!(engine.get(&id).unwrap().sharing.seeding_seconds >= 50);
    engine.remove(&id, false, false).unwrap();
    let torrent = frostwire::protocol::AddSource::TorrentFile(dir.path().join("data.torrent"));
    let selection = frostwire::files::Selection::default();
    let own = SeedOptions::default();
    engine
        .add_seeding(&torrent, None, &[], false, &selection, &own, false)
        .unwrap();
    let t = engine.get(&id).unwrap();
    assert!(t.sharing.seeding_seconds < 10, "{t:?}");
    assert_eq!(t.sharing.time_limit_seconds, None);
    engine.shutdown();
}

#[test]
fn a_manual_resume_respects_a_lowered_limit() {
    let (engine, _home, _dir, id) = engine_with_content();
    let mut clock = Instant::now();
    pass(&engine, &mut clock, 40);
    engine.pause(&id).unwrap();
    engine.set_seeding(&id, &seed_time(10)).unwrap();
    // A manual pause stays a manual pause.
    assert_eq!(engine.get(&id).unwrap().stop_reason, None);
    assert!(engine.resume(&id).is_err());
    engine.set_seeding(&id, &seed_time(500)).unwrap();
    engine.resume(&id).unwrap();
    pass(&engine, &mut clock, 100);
    let t = engine.get(&id).unwrap();
    assert_eq!(
        (t.state, t.stop_reason),
        (TransferState::Seeding, None),
        "{t:?}"
    );
    engine.shutdown();
}

#[test]
fn resume_all_does_not_waive_and_recheck_keeps_the_count() {
    let (engine, _home, _dir, id) = engine_with_content();
    let mut clock = Instant::now();
    pass(&engine, &mut clock, 120);
    assert_eq!(engine.get(&id).unwrap().stop_reason, Some(StopReason::Time));
    engine.resume_all().unwrap();
    assert_eq!(engine.get(&id).unwrap().state, TransferState::Paused);
    let t = engine.recheck(&id).unwrap();
    assert_eq!(t.stop_reason, Some(StopReason::Time), "{t:?}");
    assert!(t.sharing.seeding_seconds >= 100);
    engine.shutdown();
}

#[test]
fn a_meter_counts_across_restarts_and_never_a_sleep() {
    let start = Instant::now();
    // libtorrent kept more than the record did: the larger one counts.
    let mut meter = Meter::new(10, Duration::from_secs(1), 50, Duration::from_secs(9));
    assert_eq!((meter.uploaded(), meter.seeded().as_secs()), (50, 9));
    meter.observe(80, start, true);
    meter.observe(80, start + Duration::from_hours(8), true);
    assert_eq!(meter.seeded().as_secs(), 9 + 10, "a sleeping computer");
    meter.observe(80, start + Duration::from_secs(8 * 3600 + 5), false);
    meter.observe(80, start + Duration::from_secs(8 * 3600 + 9), true);
    assert_eq!(meter.seeded().as_secs(), 19, "not while stopped");
    // A counter that went back (a transfer added again without resume data) adds nothing.
    meter.observe(0, start, false);
    meter.observe(u64::MAX, start, false);
    assert_eq!((meter.uploaded(), meter.seeded().as_secs()), (u64::MAX, 19));
}

#[test]
fn limits_resolve_and_decide_at_their_edges() {
    let none = Duration::ZERO;
    let mut global = frostwire::settings::Settings::default();
    assert_eq!(
        Policy::resolve(&global, Overrides::default(), false, false),
        Policy::default(),
        "no limit by default"
    );
    global.set("seed_ratio_limit", "2").unwrap();
    global.set("seed_time_limit", "1d").unwrap();
    global.set("seeding", "off").unwrap();
    let off = Policy::resolve(&global, Overrides::default(), false, false);
    assert_eq!(verdict(off, 1, 0, none), Some(StopReason::NoSeed));
    assert_eq!(verdict(off, 0, 0, none), None, "nothing selected");
    let mut own = Overrides::default();
    own.apply(&seed_time(0));
    let timeless = Policy::resolve(&global, own, false, false);
    assert_eq!(
        (timeless.no_seed, timeless.time_secs, timeless.ratio.milli()),
        (false, 0, 2000)
    );
    assert_eq!(
        Policy::resolve(&global, own, false, true),
        Policy::default()
    );
    let published = Policy::resolve(&global, own, true, false);
    assert_eq!(published.ratio, Ratio::UNLIMITED);
    own.apply(&SeedOptions {
        no_seed: Some(true),
        ..SeedOptions::default()
    });
    assert!(Policy::resolve(&global, own, true, false).no_seed);
    own.apply(&SeedOptions {
        time: Some(Choice::Default),
        ..SeedOptions::default()
    });
    assert_eq!(own.no_seed, Some(true), "a default keeps --no-seed");
    own.apply(&SeedOptions {
        defaults: true,
        ..SeedOptions::default()
    });
    assert_eq!(own, Overrides::default());
    let huge = Policy {
        no_seed: false,
        ratio: Ratio::from_milli(u64::MAX),
        time_secs: u64::MAX,
    };
    assert_eq!(
        verdict(huge, u64::MAX, u64::MAX, Duration::MAX),
        Some(StopReason::Time)
    );
}

#[test]
fn ratios_and_durations_are_read_or_refused() {
    for (text, milli) in [
        ("0", 0),
        ("none", 0),
        ("1", 1000),
        ("0.5", 500),
        (" 2.25 ", 2250),
    ] {
        assert_eq!(parse_ratio(text).unwrap().milli(), milli, "{text}");
    }
    for text in [
        "", "-1", "nan", "inf", "1e3", "0.0001", "2000000", "one", "1.2.3",
    ] {
        assert!(parse_ratio(text).is_err(), "{text}");
    }
    for (text, seconds) in [
        ("0", 0),
        ("45s", 45),
        ("30m", 1800),
        ("12H", 43_200),
        ("7d", 604_800),
        ("2w", 1_209_600),
        ("1h30m", 5400),
    ] {
        assert_eq!(parse_duration(text).unwrap(), seconds, "{text}");
    }
    for text in [
        "",
        "h",
        "-1h",
        "1.5h",
        "1x",
        "1h30",
        "99999999999999999999d",
        "18446744073709551615d",
    ] {
        assert!(parse_duration(text).is_err(), "{text}");
    }
    let ratio: Ratio = serde_json::from_str("1.5").unwrap();
    assert_eq!(ratio.milli(), 1500);
    assert!(serde_json::from_str::<Ratio>("-1").is_err());
}

#[test]
fn upload_thresholds_preserve_totals_and_stop_automatically() {
    let p = published(400_000);
    p.home.ok(&["limit", &p.id, "--seed-bytes", "1"]);
    let me = TestHome::new();
    me.start();
    fetch(&me, &p, &[]);
    wait_stopped(&p.home, &p.id, "bytes");
    let stopped = p.home.ok(&["seeds", "--stopped"]);
    assert_eq!(stopped["transfers"][0]["sharing"]["byte_limit"], 1);
    let sent = p.home.ok(&["stats"])["uploaded_bytes"].as_u64().unwrap();
    assert!(sent >= 1);
    p.home.ok(&["settings", "set", "upload_budget_daily", "1"]);
    assert_eq!(p.home.ok(&["budget"])["blocked"], true);
    p.home.ok(&["stop"]);
    p.home.start();
    assert_eq!(p.home.ok(&["budget"])["blocked"], true);
    p.home
        .ok(&["settings", "set", "upload_budget_daily", "unlimited"]);
    assert_eq!(p.home.ok(&["budget"])["blocked"], false);
    p.home.ok(&["rmtransfer", &p.id]);
    assert!(p.home.ok(&["stats"])["uploaded_bytes"].as_u64().unwrap() >= sent);
}

#[test]
fn scarcity_can_extend_a_ratio_but_never_a_time_byte_or_deadline_limit() {
    use frostwire::seeding::stopping_reason;
    let mut own = Overrides {
        min_seeds: Some(3),
        ..Overrides::default()
    };
    let ratio = Some(StopReason::Ratio);
    assert_eq!(stopping_reason(ratio, 10, 9, false, own, Some(2), 1), None);
    assert_eq!(
        stopping_reason(ratio, 10, 10, false, own, Some(2), 1),
        ratio
    );
    assert_eq!(stopping_reason(ratio, 10, 1, false, own, None, 1), ratio);
    assert_eq!(
        stopping_reason(ratio, 10, 1, true, own, Some(2), 1),
        Some(StopReason::Bytes)
    );
    own.deadline = Some(90);
    assert_eq!(
        stopping_reason(None, 0, 1, false, own, Some(3), 1),
        Some(StopReason::Swarm)
    );
    assert_eq!(stopping_reason(None, 0, 2, false, own, Some(2), 2), None);
    assert_eq!(
        stopping_reason(None, 0, 3, false, own, Some(2), 90),
        Some(StopReason::Deadline)
    );
}
