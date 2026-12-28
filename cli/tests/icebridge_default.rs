// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The IceBridge node is on by default, with a notice before anything is sent and an easy way
//! out. No test here reaches a public network: a build from source starts the default node only
//! on a private loopback DHT named in `FW_ICEBRIDGE_BOOTSTRAP`.

mod common;

use common::{HttpServer, Page, TestHome, fixture, wait_until};
use frostwire::icebridge::{NOTICE, Situation, Waiting};
use frostwire::network::NetworkMode;
use serde_json::Value;
use std::time::Duration;

/// A loopback address with no DHT behind it: the node runs, finds nobody.
const NOWHERE: &str = "127.0.0.1:9";

/// A home that keeps the engine on loopback but never chose about IceBridge.
fn undecided() -> TestHome {
    let home = TestHome::new();
    home.ok(&["settings", "reset", "icebridge.enabled"]);
    home
}

/// As [`undecided`], with the identity this version would mine on the first start.
fn undecided_with_identity() -> TestHome {
    let home = undecided();
    std::fs::write(home.path().join("icebridge.recorded"), b"").unwrap();
    home.mesh_key(1);
    home
}

fn run(home: &TestHome, args: &[&str]) -> Value {
    let mut all = vec!["--json"];
    all.extend_from_slice(args);
    let out = home
        .fw(&all)
        .env("FW_ICEBRIDGE_BOOTSTRAP", NOWHERE)
        .timeout(Duration::from_secs(120))
        .output()
        .unwrap();
    let v: Value = serde_json::from_slice(&out.stdout)
        .unwrap_or_else(|e| panic!("{args:?}: {e}: {}", String::from_utf8_lossy(&out.stderr)));
    assert_eq!(v["ok"], true, "{args:?}: {v}");
    v["data"].clone()
}

fn status(home: &TestHome) -> Value {
    home.ok(&["icebridge", "status"])
}

fn wait_running(home: &TestHome) -> Value {
    assert!(
        wait_until(Duration::from_secs(60), || status(home)["running"] == true),
        "never started: {}",
        status(home)
    );
    status(home)
}

fn assert_waits(home: &TestHome, why: &str) {
    std::thread::sleep(Duration::from_secs(2));
    let s = status(home);
    assert_eq!(
        (s["running"].as_bool(), s["waiting"].as_str()),
        (Some(false), Some(why)),
        "{s}"
    );
}

#[test]
fn it_is_on_by_default_after_saying_so_once() {
    let home = undecided_with_identity();
    let started = run(&home, &["start"]);
    assert!(
        started["notice"].as_str().unwrap().contains(NOTICE),
        "{started}"
    );
    assert!(NOTICE.contains("fw icebridge stop"));
    let s = wait_running(&home);
    assert_eq!(
        (s["local"].as_bool(), s["enabled"].as_bool()),
        (Some(true), Some(true)),
        "{s}"
    );
    assert_eq!(s["shared"], serde_json::json!([]));
    assert_eq!(run(&home, &["start"])["notice"], Value::Null);
    run(&home, &["stop"]);
    assert_eq!(run(&home, &["start"])["notice"], Value::Null);
    wait_running(&home);
    // A setting turns it off and on while the engine runs.
    home.ok(&["settings", "set", "icebridge.enabled", "off"]);
    assert!(wait_until(
        Duration::from_secs(20),
        || status(&home)["running"] == false
    ));
    assert_eq!(status(&home)["waiting"], "off");
    home.ok(&["settings", "set", "icebridge.enabled", "on"]);
    wait_running(&home);
}

#[test]
fn a_build_from_source_starts_no_public_node_by_itself() {
    let home = undecided();
    let started = home.ok(&["start"]);
    assert!(
        !started["notice"]
            .as_str()
            .unwrap_or_default()
            .contains("IceBridge"),
        "{started}"
    );
    assert_waits(&home, "source_build");
    assert!(!home.path().join("identity.dat").exists());
}

#[test]
fn stopping_it_before_the_first_start_is_remembered() {
    let home = undecided();
    let stopped = run(&home, &["icebridge", "stop"]);
    assert_eq!(stopped["running"], false);
    assert_eq!(
        home.ok(&["settings", "get", "icebridge.enabled"])["value"],
        false
    );
    let started = run(&home, &["start"]);
    assert_eq!(started["notice"], Value::Null, "{started}");
    assert_waits(&home, "off");
}

#[test]
fn an_identity_left_by_an_older_stop_keeps_it_off() {
    let home = undecided();
    // What 0.1.x leaves after `icebridge start` and then `stop`: the identity, no settings.
    home.ok(&["icebridge", "identity", "--create", "--bits", "8"]);
    std::fs::remove_file(home.path().join("icebridge.recorded")).unwrap();
    assert_eq!(
        home.ok(&["settings", "get", "icebridge.enabled"])["value"],
        false
    );
    run(&home, &["start"]);
    assert_waits(&home, "off");
}

#[test]
fn creating_an_identity_is_not_a_choice() {
    let home = undecided();
    home.ok(&["icebridge", "identity", "--create", "--bits", "8"]);
    assert_eq!(
        home.ok(&["settings", "get", "icebridge.enabled"])["value"],
        true
    );
}

#[test]
fn an_i2p_only_person_is_left_alone() {
    let home = undecided();
    home.ok(&["settings", "set", "i2p.default_network", "i2p"]);
    let started = run(&home, &["start"]);
    assert_eq!(started["notice"], Value::Null, "{started}");
    assert_waits(&home, "i2p_only");
}

#[test]
fn starting_by_hand_replaces_the_default_node() {
    let home = undecided_with_identity();
    run(&home, &["start"]);
    wait_running(&home);
    home.ok(&["icebridge", "start", "--local"]);
    assert!(home.path().join("icebridge.json").exists());
    home.err(&["icebridge", "start", "--local"]);
}

#[test]
fn vpn_drop_protection_holds_the_node() {
    if frostwire::vpn::detect().active {
        return;
    }
    let home = TestHome::new();
    home.mesh_key(1);
    home.ok(&["settings", "set", "vpn_required", "on"]);
    home.start();
    let (e, _) = home.err(&["icebridge", "start"]);
    assert_eq!(e["code"], "vpn_required", "{e}");
    // Loopback leaves no computer, so it may run.
    home.ok(&["icebridge", "start", "--local"]);
    home.ok(&["icebridge", "stop"]);
}

#[test]
fn what_keeps_the_node_waiting() {
    let free = Situation {
        setting: None,
        configured: false,
        may_default: true,
        default_network: NetworkMode::Mixed,
        told: true,
        vpn_blocked: false,
        local: false,
    };
    assert_eq!(free.waiting(), None);
    for (s, why) in [
        (
            Situation {
                setting: Some(false),
                configured: true,
                ..free
            },
            Waiting::Off,
        ),
        (
            Situation {
                may_default: false,
                ..free
            },
            Waiting::SourceBuild,
        ),
        (
            Situation {
                default_network: NetworkMode::I2pOnly,
                ..free
            },
            Waiting::I2pOnly,
        ),
        (
            Situation {
                told: false,
                ..free
            },
            Waiting::Notice,
        ),
        (
            Situation {
                vpn_blocked: true,
                ..free
            },
            Waiting::Vpn,
        ),
        (
            Situation {
                vpn_blocked: true,
                setting: Some(true),
                ..free
            },
            Waiting::Vpn,
        ),
    ] {
        assert_eq!(s.waiting(), Some(why), "{s:?}");
    }
    // A choice of the person's own needs no notice, and is kept with I2P only.
    for chosen in [
        Situation {
            setting: Some(true),
            ..free
        },
        Situation {
            configured: true,
            ..free
        },
    ] {
        let s = Situation {
            told: false,
            may_default: false,
            default_network: NetworkMode::I2pOnly,
            ..chosen
        };
        assert_eq!(s.waiting(), None, "{s:?}");
    }
    assert_eq!(
        Situation {
            vpn_blocked: true,
            local: true,
            ..free
        }
        .waiting(),
        None
    );
}

#[test]
fn search_is_not_disturbed_by_a_node_without_peers() {
    let server = HttpServer::start();
    server.add(
        "/?page=rss&f=0&c=0_0&q=sintel",
        Page::new(
            "application/rss+xml",
            std::fs::read(fixture("nyaa.xml")).unwrap(),
        ),
    );
    let home = undecided_with_identity();
    home.ok(&["settings", "set", "search.engines", "nyaa"]);
    let search = || {
        let out = home
            .fw(&["--json", "search", "sintel"])
            .env("FW_SEARCH_NYAA_URL", server.url("/"))
            .output()
            .unwrap();
        let v: Value = serde_json::from_slice(&out.stdout).unwrap();
        assert!(out.status.success(), "{v}");
        v["data"].clone()
    };
    // No engine at all, then an engine whose node has no peers.
    for _ in 0..2 {
        let v = search();
        assert_eq!(v["engines"].as_array().unwrap().len(), 1, "{v}");
        assert!(!v["results"].as_array().unwrap().is_empty(), "{v}");
        if !home.path().join("daemon.json").exists() {
            run(&home, &["start"]);
            wait_running(&home);
        }
    }
    home.ok(&["settings", "set", "search.web", "off"]);
    let (e, _) = home.err(&["search", "sintel"]);
    assert!(
        e["message"].as_str().unwrap().contains("web search is off"),
        "{e}"
    );
}
