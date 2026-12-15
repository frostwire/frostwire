// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw logs` and the engine's log: timestamps, filters, rotation, clearing and following.

mod common;

use common::TestHome;
use std::io::{BufRead, BufReader, Write};

#[test]
fn the_engine_log_is_timestamped_and_can_be_filtered_and_cleared() {
    let home = TestHome::new();
    home.start();
    home.ok(&["stop"]);
    let r = home.ok(&["logs"]);
    let lines: Vec<&str> = r["lines"]
        .as_array()
        .unwrap()
        .iter()
        .map(|l| l.as_str().unwrap())
        .collect();
    let started = lines
        .iter()
        .find(|l| l.contains("fw daemon: engine"))
        .unwrap_or_else(|| panic!("{r}"));
    let stamp = started.split(' ').next().unwrap();
    assert_eq!(stamp.len(), 20, "{started}");
    assert!(stamp.starts_with("20") && stamp.ends_with('Z'), "{started}");
    assert!(r["size_bytes"].as_u64().unwrap() > 0);

    let none = home.ok(&["logs", "--grep", "no line has this"]);
    assert_eq!(none["lines"], serde_json::json!([]));
    let one = home.ok(&["logs", "-n", "1"]);
    assert_eq!(one["lines"].as_array().unwrap().len(), 1);
    home.fw(&["logs", "--grep", "ENGINE"])
        .assert()
        .success()
        .stdout(predicates::str::contains("fw daemon: engine"));

    let cleared = home.ok(&["logs", "--clear"]);
    assert_eq!(cleared["cleared"], true);
    assert_eq!(cleared["size_bytes"], 0);
    home.fw(&["logs"])
        .assert()
        .success()
        .stdout(predicates::str::contains("nothing in"));
    assert_eq!(
        home.err(&["logs", "--follow"]).1,
        5,
        "--follow has no --json"
    );
}

#[test]
fn follow_prints_new_lines_and_a_big_log_is_rotated() {
    let home = TestHome::bare();
    let log = home.path().join("daemon.log");
    std::fs::create_dir_all(home.path()).unwrap();
    std::fs::write(&log, "old line\n").unwrap();
    let mut child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .env_remove("FW_HOME")
        .env_remove("FW_JSON")
        .arg("--home")
        .arg(home.path())
        .args(["logs", "--follow", "--grep", "keep"])
        .stdout(std::process::Stdio::piped())
        .spawn()
        .unwrap();
    let mut out = BufReader::new(child.stdout.take().unwrap());
    std::thread::sleep(std::time::Duration::from_millis(700));
    let mut f = std::fs::OpenOptions::new().append(true).open(&log).unwrap();
    writeln!(f, "drop this\nkeep \u{1b}[31mthis").unwrap();
    drop(f);
    let mut line = String::new();
    out.read_line(&mut line).unwrap();
    child.kill().unwrap();
    let _ = child.wait();
    assert_eq!(
        line, "keep  [31mthis\n",
        "matching new lines, control characters blanked"
    );

    std::fs::write(
        &log,
        vec![b'x'; usize::try_from(frostwire::logs::MAX_LOG_BYTES).unwrap()],
    )
    .unwrap();
    frostwire::logs::rotate(&log);
    assert!(!log.exists() && home.path().join("daemon.log.1").exists());
    frostwire::logs::rotate(&log);
    home.ok(&["logs", "--clear"]);
    assert!(!home.path().join("daemon.log.1").exists());
}

#[test]
fn reading_the_end_of_a_big_log() {
    use frostwire::logs::{MAX_READ_BYTES, matching, read_end, utc_timestamp};
    let dir = tempfile::tempdir().unwrap();
    let log = dir.path().join("daemon.log");
    assert_eq!(read_end(&log).unwrap(), "", "no log yet");
    let mut f = std::fs::File::create(&log).unwrap();
    let line = format!("{}\n", "x".repeat(99));
    for _ in 0..(MAX_READ_BYTES / 100 + 10) {
        f.write_all(line.as_bytes()).unwrap();
    }
    writeln!(f, "last\u{7}\tline").unwrap();
    drop(f);
    let text = read_end(&log).unwrap();
    assert!(text.len() as u64 <= MAX_READ_BYTES);
    assert!(
        text.starts_with('x') && text.lines().next().unwrap().len() == 99,
        "starts on a whole line"
    );
    assert_eq!(matching(&text, Some("LAST"), 5), vec!["last \tline"]);
    assert_eq!(utc_timestamp(951_782_400), "2000-02-29T00:00:00Z");
    assert_eq!(utc_timestamp(4_107_542_399), "2100-02-28T23:59:59Z");
    #[cfg(unix)]
    {
        assert!(read_end(dir.path()).is_err(), "a folder is not a log");
    }
}
