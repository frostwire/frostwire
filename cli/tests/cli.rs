// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The command line itself: help, versions, usage errors, JSON-only stdout.

mod common;

use assert_cmd::Command;
use common::TestHome;
use predicates::prelude::*;

fn fw() -> Command {
    let mut c = Command::cargo_bin("fw").unwrap();
    c.env_remove("FW_JSON").env("NO_COLOR", "1");
    c
}

/// The reminder shown with the help, `fw version` and `fw start`, never in JSON.
const SUPPORT: &str = "Support development: https://www.frostwire.com/give";

#[test]
fn root_help_points_agents_to_the_installed_guide_first() {
    let first =
        "AI agents: run `fw skill` first for this version's full instructions and best practices.";
    for arg in ["help", "--help", "-h"] {
        let out = fw().arg(arg).assert().success();
        let text = String::from_utf8_lossy(&out.get_output().stdout);
        assert_eq!(text.lines().next(), Some(first), "{arg}");
        assert_eq!(text.matches(first).count(), 1);
        assert!(text.contains("FrostWire for the command line"));
    }
}

#[test]
fn help_lists_every_command_with_examples() {
    let out = fw().arg("--help").assert().success();
    let text = String::from_utf8_lossy(&out.get_output().stdout).to_string();
    for cmd in [
        "start",
        "stop",
        "status",
        "download",
        "transfers",
        "show",
        "pause",
        "resume",
        "rmtransfer",
        "move",
        "network",
        "pause-all",
        "resume-all",
        "recheck",
        "announce",
        "limit",
        "files",
        "priority",
        "sequential",
        "watch",
        "search",
        "video",
        "create-torrent",
        "torrent-info",
        "magnet",
        "settings",
        "vpn",
        "i2p",
        "icebridge",
        "licenses",
        "skill",
        "schema",
        "version",
    ] {
        assert!(text.contains(cmd), "--help misses {cmd}");
    }
    assert!(text.contains("Examples:") && text.contains("Exit status"));
    assert!(text.trim_end().ends_with(SUPPORT), "{text}");
    assert!(!text.contains("daemon "), "the daemon command is hidden");
}

#[test]
fn every_subcommand_has_help() {
    for path in [
        vec!["skill"],
        vec!["start"],
        vec!["download"],
        vec!["files"],
        vec!["priority"],
        vec!["sequential"],
        vec!["watch"],
        vec!["search"],
        vec!["video"],
        vec!["create-torrent"],
        vec!["magnet", "make"],
        vec!["settings", "set"],
        vec!["i2p", "start"],
        vec!["icebridge", "identity"],
    ] {
        let mut args = path.clone();
        args.push("--help");
        fw().args(&args)
            .assert()
            .success()
            .stdout(predicate::str::contains("Usage: fw"));
    }
}

#[test]
fn version_flag_and_command() {
    fw().arg("--version")
        .assert()
        .success()
        .stdout(format!("fw {}\n", env!("CARGO_PKG_VERSION")));
    let home = TestHome::bare();
    let v = home.ok(&["version"]);
    assert_eq!(v["fw"], env!("CARGO_PKG_VERSION"));
    assert!(v["libtorrent"].as_str().unwrap().starts_with("2."));
    let output = home.fw(&["version"]).assert().success().stderr("");
    let text = std::str::from_utf8(&output.get_output().stdout).unwrap();
    assert!(text.contains(&format!("libtorrent {}", v["libtorrent"].as_str().unwrap())));
    assert!(text.trim_end().ends_with(SUPPORT), "{text}");
    assert!(!v.to_string().contains("frostwire.com/give"), "{v}");
    let schema = home.ok(&["schema", "version"]);
    for name in [
        "frostwire-rlibtorrent",
        "frostwire-dht",
        "icebridge-rs",
        "frostwire-i2p",
    ] {
        let field = name.replace('-', "_");
        let version = v[&field]
            .as_str()
            .unwrap_or_else(|| panic!("missing {field}"));
        assert!(
            include_str!("../Cargo.lock")
                .contains(&format!("name = \"{name}\"\nversion = \"{version}\"")),
            "unexpected {name} version {version}"
        );
        assert!(text.contains(&format!("{name} {version}")), "{text}");
        assert!(
            schema["$defs"]["VersionReport"]["properties"]
                .get(&field)
                .is_some()
        );
    }
}

#[test]
fn usage_errors_are_json_with_exit_2() {
    for args in [
        vec!["--json", "bogus"],
        vec!["--json", "pause"],
        vec!["--json", "download", "--timeout", "3", "x"],
    ] {
        let out = fw().args(&args).output().unwrap();
        assert_eq!(out.status.code(), Some(2), "{args:?}");
        let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
        assert_eq!(v["error"]["code"], "usage");
        assert_eq!(v["command"], "fw");
        assert!(out.stderr.is_empty(), "nothing on stderr in JSON mode");
    }
    for value in ["1", "on", "Y", "yes", "true"] {
        let out = fw().env("FW_JSON", value).arg("bogus").output().unwrap();
        assert_eq!(out.status.code(), Some(2));
        assert!(
            serde_json::from_slice::<serde_json::Value>(&out.stdout).is_ok(),
            "FW_JSON={value}"
        );
    }
}

#[test]
fn usage_errors_for_people_go_to_stderr() {
    fw().arg("bogus")
        .assert()
        .code(2)
        .stderr(predicate::str::contains("bogus"));
    fw().assert()
        .code(2)
        .stderr(predicate::str::contains("Usage"));
    let out = fw().arg("--json").output().unwrap();
    assert_eq!(out.status.code(), Some(2));
    assert!(serde_json::from_slice::<serde_json::Value>(&out.stdout).is_ok());
}

#[test]
fn commands_that_need_the_engine_say_how_to_start_it() {
    let home = TestHome::bare();
    for args in [
        vec!["transfers"],
        vec!["show", "abcd"],
        vec!["pause", "abcd"],
        vec!["resume", "abcd"],
        vec!["rmtransfer", "abcd"],
        vec!["move", "abcd", "--dir", "/tmp"],
        vec!["network", "abcd", "i2p"],
        vec!["pause-all"],
        vec!["resume-all"],
        vec!["recheck", "abcd"],
        vec!["announce", "abcd"],
        vec!["limit", "abcd", "--down", "1M"],
        vec!["magnet", "of", "abcd"],
        vec!["download", "c12fe1c06bba254a9dc9f519b335aa7c1367a88a"],
    ] {
        let (e, code) = home.err(&args);
        assert_eq!(code, 3, "{args:?}");
        assert_eq!(e["code"], "daemon_not_running");
        assert!(e["hint"].as_str().unwrap().contains("fw start"));
    }
    home.fw(&["transfers"])
        .assert()
        .code(3)
        .stderr(predicate::str::contains("error:").and(predicate::str::contains("hint: start it")));
    let s = home.ok(&["status"]);
    assert_eq!(s["running"], false);
    home.fw(&["status"])
        .assert()
        .success()
        .stdout(predicate::str::contains("not running"));
    let stop = home.ok(&["stop"]);
    assert_eq!(stop["was_running"], false);
    home.fw(&["stop"])
        .assert()
        .success()
        .stdout(predicate::str::contains("was not running"));
}

#[test]
fn colors_follow_the_flag() {
    let home = TestHome::bare();
    let out = home
        .fw(&[
            "--color",
            "always",
            "magnet",
            "parse",
            "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a",
        ])
        .output()
        .unwrap();
    assert!(String::from_utf8_lossy(&out.stdout).contains('\u{1b}'));
    let out = home
        .fw(&[
            "--color",
            "never",
            "magnet",
            "parse",
            "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a",
        ])
        .output()
        .unwrap();
    assert!(!String::from_utf8_lossy(&out.stdout).contains('\u{1b}'));
}

#[test]
fn schema_command() {
    let home = TestHome::bare();
    let all = home.ok(&["schema"]);
    assert!(all["transfers"].is_object());
    let one = home.ok(&["schema", "settings.get"]);
    assert_eq!(one["title"], "fw settings get --json");
    let (e, code) = home.err(&["schema", "nope"]);
    assert_eq!(code, 4);
    assert!(e["hint"].as_str().unwrap().contains("transfers"));
    home.fw(&["schema", "vpn"])
        .assert()
        .success()
        .stdout(predicate::str::contains("\"title\""));
}

#[test]
fn in_process_entry_point() {
    assert_eq!(frostwire::main_with_args(["fw", "--version"]), 0);
    assert_eq!(frostwire::main_with_args(["fw", "--json", "nope"]), 2);
    assert_eq!(frostwire::main_with_args(["fw", "nope"]), 2);
    assert_eq!(
        frostwire::main_with_args(["fw", "--json", "magnet", "parse", "x"]),
        5
    );
    assert_eq!(
        frostwire::main_with_args(["fw", "--color", "never", "magnet", "parse", "x"]),
        5
    );
    assert_eq!(
        frostwire::main_with_args([
            "fw",
            "--color",
            "never",
            "magnet",
            "make",
            "c12fe1c06bba254a9dc9f519b335aa7c1367a88a"
        ]),
        0
    );
}
#[test]
fn standalone_skill_is_the_exact_guide_in_markdown_and_json() {
    let empty = tempfile::tempdir().unwrap();
    let home = empty.path().join("unused");
    let expected = include_str!("../FROSTWIRE_CLI_SKILL.md");
    let mut command = Command::cargo_bin("fw").unwrap();
    command
        .current_dir(empty.path())
        .env("FW_HOME", &home)
        .env_remove("FW_JSON")
        .args(["--color", "always", "skill"])
        .assert()
        .success()
        .stderr("")
        .stdout(expected);
    let mut json = Command::cargo_bin("fw").unwrap();
    let result = json
        .current_dir(empty.path())
        .env("FW_HOME", &home)
        .args(["--json", "skill"])
        .assert()
        .success()
        .stderr("");
    let report: serde_json::Value = serde_json::from_slice(&result.get_output().stdout).unwrap();
    assert_eq!(report["command"], "skill");
    assert_eq!(report["data"]["markdown"], expected);
    assert_eq!(report["data"]["version"], env!("CARGO_PKG_VERSION"));
    assert!(!home.exists());
}
