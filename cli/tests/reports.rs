// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Anonymous crash and freeze reports: what is sent, what never is, and when nothing is. The
//! server is a local one; the faults are injected, which only builds from source allow.

mod common;

use common::{HttpServer, Page, TestHome, wait_until};
use frostwire::reports::{NOTICE, functions, panic_kind, source_file};
use proptest::prelude::*;
use serde_json::Value;
use std::time::Duration;

fn icebase() -> HttpServer {
    let server = HttpServer::start();
    for path in ["/", "/presence.php"] {
        server.add(path, Page::new("application/json", "{\"accepted\":true}"));
    }
    server
}

/// `fw` reporting to `server`, with `fault` injected.
fn fw(home: &TestHome, server: &HttpServer, fault: &str, args: &[&str]) -> assert_cmd::Command {
    let mut c = home.fw(args);
    c.env("FW_ICEBASE_URL", server.url("/"))
        .env_remove("DO_NOT_TRACK")
        .env("FW_TEST_FAULT", fault)
        .timeout(Duration::from_secs(60));
    c
}

fn received(server: &HttpServer, key: &str) -> Vec<Value> {
    server
        .bodies
        .lock()
        .unwrap()
        .iter()
        .map(|b| serde_json::from_str::<Value>(b).expect("JSON"))
        .filter(|v| v.get(key).is_some())
        .collect()
}

fn waiting(home: &TestHome) -> usize {
    std::fs::read_dir(home.path().join("reports"))
        .into_iter()
        .flatten()
        .flatten()
        .filter(|e| e.file_name().to_string_lossy().starts_with("report-"))
        .count()
}

fn text(out: &std::process::Output) -> String {
    format!(
        "{}{}",
        String::from_utf8_lossy(&out.stdout),
        String::from_utf8_lossy(&out.stderr)
    )
}

#[test]
fn test_a_crashing_request_is_answered_reported_and_leaves_the_engine_running() {
    let (home, server) = (TestHome::new(), icebase());
    let fault = "panic:request.list";
    let out = fw(&home, &server, fault, &["start"]).output().unwrap();
    assert!(
        text(&out).contains(NOTICE),
        "told at the first start: {}",
        text(&out)
    );

    // More crashes than the engine serves connections at once.
    for _ in 0..70 {
        let out = fw(&home, &server, "", &["--json", "transfers"])
            .output()
            .unwrap();
        let v: Value = serde_json::from_slice(&out.stdout).unwrap();
        assert_eq!(v["error"]["code"], "internal", "{v}");
    }
    assert_eq!(home.ok(&["status"])["running"], true);

    assert!(
        wait_until(Duration::from_secs(20), || {
            !received(&server, "panic_file").is_empty()
                && received(&server, "session_id")
                    .iter()
                    .any(|h| h["crash_reports"].as_u64() > Some(0))
        }),
        "the first crash goes out at once: {:?}",
        server.bodies.lock().unwrap()
    );
    let report = received(&server, "panic_file").remove(0);
    assert_eq!(report["platform"], "cli");
    assert_eq!(report["process"], "engine");
    assert_eq!(report["panic_kind"], "other");
    assert_eq!(report["panic_file"], "src/reports.rs");
    let frames = report["stack_frames"].to_string();
    assert!(frames.contains("frostwire::daemon::serve"), "{frames}");
    assert!(
        received(&server, "panic_file").len() <= 5,
        "at most five an hour"
    );
    let all = server.bodies.lock().unwrap().join("\n");
    assert!(
        !all.contains("secret-name"),
        "the message is never sent: {all}"
    );
    assert!(!all.contains(home.path().to_str().unwrap()), "{all}");

    fw(&home, &server, "", &["stop"]).assert().success();
    let again = fw(&home, &server, "", &["start"]).output().unwrap();
    assert!(!text(&again).contains(NOTICE), "told once");
}

#[test]
fn test_a_stuck_request_is_reported_as_a_stall() {
    let (home, server) = (TestHome::new(), icebase());
    fw(&home, &server, "hang:request.list", &["start"])
        .env("FW_TEST_STALL_MS", "1500")
        .assert()
        .success();
    fw(&home, &server, "", &["transfers"]).assert().success();
    assert!(wait_until(Duration::from_secs(15), || {
        !received(&server, "operation").is_empty()
    }));
    let stalls = received(&server, "operation");
    assert_eq!(stalls.len(), 1, "one report for one stall: {stalls:?}");
    assert_eq!(stalls[0]["operation"], "request.list");
    assert!(stalls[0]["stalled_ms"].as_u64() >= Some(1500), "{stalls:?}");
    assert!(
        received(&server, "session_id")
            .iter()
            .any(|h| h["stall_reports"] == 1 && h["crash_reports"] == 0)
    );
}

#[test]
fn test_the_vpn_check_goes_on_after_it_crashed() {
    let (home, server) = (TestHome::new(), icebase());
    fw(&home, &server, "panic:upkeep.vpn", &["start"])
        .assert()
        .success();
    assert!(
        wait_until(Duration::from_secs(25), || {
            std::fs::read_to_string(home.path().join("daemon.log"))
                .is_ok_and(|log| log.matches("injected fault").count() >= 3)
        }),
        "the engine's upkeep ended with its first crash"
    );
}

#[test]
fn test_bittorrent_is_held_back_again_when_the_first_try_failed() {
    if frostwire::vpn::detect().active {
        return;
    }
    let (home, server) = (TestHome::new(), icebase());
    fw(&home, &server, "panic:upkeep.vpn-apply", &["start"])
        .assert()
        .success();
    let _ = home.fw(&["settings", "set", "vpn_required", "on"]).output();
    assert!(
        wait_until(Duration::from_secs(25), || {
            std::fs::read_to_string(home.path().join("daemon.log"))
                .is_ok_and(|log| log.matches("injected fault").count() >= 5)
        }),
        "VPN-Drop protection gave up after a pause that failed"
    );
}

#[test]
fn test_an_engine_that_cannot_write_its_log_still_runs() {
    let home = TestHome::new();
    let mut child = std::process::Command::new(assert_cmd::cargo::cargo_bin("fw"))
        .arg("--home")
        .arg(home.path())
        .args(["start", "--foreground"])
        .stdout(std::process::Stdio::null())
        .stderr(std::process::Stdio::piped())
        .spawn()
        .unwrap();
    drop(child.stderr.take());
    let up = wait_until(Duration::from_secs(20), || {
        home.json(&["status"]).0["data"]["running"] == true
    });
    let _ = home.fw(&["stop"]).output();
    let _ = child.kill();
    let _ = child.wait();
    assert!(
        up,
        "a log line that could not be written stopped the engine"
    );
}

#[test]
fn test_a_crashing_command_tells_first_and_sends_the_next_time() {
    let (home, server) = (TestHome::bare(), icebase());
    let crash = || {
        fw(&home, &server, "panic:command.vpn", &["vpn"])
            .output()
            .unwrap()
    };
    let first = crash();
    assert_eq!(first.status.code(), Some(1), "{}", text(&first));
    assert!(text(&first).contains(NOTICE), "{}", text(&first));
    assert_eq!(server.hits.lock().unwrap().len(), 0, "nothing before that");
    assert_eq!(waiting(&home), 1);

    let second = crash();
    assert!(!text(&second).contains(NOTICE), "{}", text(&second));
    let sent = received(&server, "panic_file");
    assert_eq!(sent.len(), 2, "both went: {sent:?}");
    assert_eq!(sent[0]["process"], "command");
    assert_eq!(waiting(&home), 0);

    for _ in 0..6 {
        crash();
    }
    assert_eq!(
        received(&server, "panic_file").len(),
        5,
        "at most five an hour"
    );
}

#[test]
fn test_turning_reports_off_sends_nothing_and_deletes_what_waits() {
    let (home, server) = (TestHome::bare(), icebase());
    let crash = |c: &mut assert_cmd::Command| text(&c.output().unwrap());
    crash(&mut fw(&home, &server, "panic:command.vpn", &["vpn"]));
    assert_eq!(waiting(&home), 1);
    fw(&home, &server, "", &["settings", "set", "reports", "off"])
        .assert()
        .success();
    assert_eq!(waiting(&home), 0, "deleted unsent");
    let said = crash(&mut fw(&home, &server, "panic:command.vpn", &["vpn"]));
    assert!(!said.contains("anonymous"), "{said}");
    fw(&home, &server, "", &["start"]).assert().success();
    std::thread::sleep(Duration::from_secs(3));
    assert_eq!(waiting(&home), 0);
    assert_eq!(
        server.hits.lock().unwrap().len(),
        0,
        "no report, no heartbeat"
    );

    // Back on by a reset, not by asking for it: told again first.
    fw(&home, &server, "", &["stop"]).assert().success();
    fw(&home, &server, "", &["settings", "reset", "--all"])
        .assert()
        .success();
    let said = crash(&mut fw(&home, &server, "panic:command.vpn", &["vpn"]));
    assert!(said.contains(NOTICE), "{said}");
    assert_eq!(server.hits.lock().unwrap().len(), 0);

    let home = TestHome::bare();
    let said = crash(fw(&home, &server, "panic:command.vpn", &["vpn"]).env("DO_NOT_TRACK", "1"));
    assert!(!said.contains("anonymous"), "{said}");
    assert_eq!(waiting(&home), 0);
}

#[test]
fn test_reports_wait_for_the_vpn_that_the_person_requires() {
    if frostwire::vpn::detect().active {
        return;
    }
    let (home, server) = (TestHome::bare(), icebase());
    home.fw(&["settings", "set", "vpn_required", "on"])
        .assert()
        .success();
    for _ in 0..2 {
        let _ = fw(&home, &server, "panic:command.vpn", &["vpn"]).output();
    }
    assert_eq!(server.hits.lock().unwrap().len(), 0);
    assert_eq!(waiting(&home), 2, "kept for when there is one");
}

#[test]
fn test_a_build_from_source_reports_nothing_by_itself() {
    let home = TestHome::bare();
    let out = home
        .fw(&["vpn"])
        .env_remove("FW_ICEBASE_URL")
        .env("FW_TEST_FAULT", "panic:command.vpn")
        .output()
        .unwrap();
    assert!(!text(&out).contains("anonymous"), "{}", text(&out));
    assert!(!home.path().join("reports").exists());
}

proptest! {
    /// Whatever a panic says or wherever a file lay, only safe text comes out.
    #[test]
    fn test_reports_hold_no_paths(user in "[a-z]{3,9}", rest in "\\PC{0,40}") {
        for path in [
            format!("/home/{user}/{rest}.rs"), format!("C:\\Users\\{user}\\{rest}.rs"),
            format!("/home/{user}/.cargo/registry/src/{rest}/x.rs"), format!("src/../{rest}"), rest.clone(),
        ] {
            let file = source_file(&path);
            prop_assert!(!file.starts_with('/') && !file.contains("..") && !file.contains(':') && !file.contains('\\'), "{}", file);
            let home = format!("home/{user}");
            prop_assert!(!file.contains(&home) && !file.contains("Users"), "{}", file);
        }
        let kind = panic_kind(&rest);
        prop_assert!(kind.len() < 20);
        for name in functions(&format!("  3: {rest}\n     at /home/{user}/x.rs:1:2\n")) {
            prop_assert!(name.is_ascii() && !name.contains('/'), "{}", name);
        }
    }
}
