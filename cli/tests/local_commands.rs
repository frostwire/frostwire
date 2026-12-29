// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Commands that run without the engine: magnets, torrent creation, settings, VPN, IceBridge.

mod common;

use common::{TestHome, write_payload};
use predicates::prelude::*;

const V1: &str = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";

/// The programs contain other projects' code, whose licenses must come with every copy.
#[test]
fn licenses_of_the_software_inside_fw() {
    let home = TestHome::bare();
    let report = home.ok(&["licenses"]);
    let text = report["text"].as_str().unwrap();
    for part in [
        "Arvid Norberg",
        "Boost Software License - Version 1.0",
        "The OpenSSL Project Authors",
        "Rich Felker",
        "The Rust Project Developers",
        "Fabrice Bellard",
        "David Bonnet",
        "GCC",
        "Permission is hereby granted, free of charge",
        "Redistributions in binary form must reproduce",
        "TERMS AND CONDITIONS FOR USE, REPRODUCTION, AND DISTRIBUTION",
        "Mozilla Public License",
        "\nfrostwire-rlibtorrent-sys ",
    ] {
        assert!(text.contains(part), "{part} is missing");
    }
    home.fw(&["licenses"])
        .assert()
        .success()
        .stdout(text.to_string())
        .stderr("");
}

#[test]
fn magnet_parse_make_and_errors() {
    let home = TestHome::bare();
    let made = home.ok(&[
        "magnet",
        "make",
        V1,
        "--name",
        "My File",
        "-t",
        "udp://t:1",
        "--default-trackers",
    ]);
    let uri = made["magnet"].as_str().unwrap();
    assert!(uri.starts_with(&format!(
        "magnet:?xt=urn:btih:{V1}&dn=My%20File&tr=udp%3A%2F%2Ft%3A1"
    )));
    assert_eq!(made["parsed"]["trackers"].as_array().unwrap().len(), 21);
    let parsed = home.ok(&["magnet", "parse", uri]);
    assert_eq!(parsed["parsed"]["name"], "My File");
    let v2 = "72ead223f1b6c6f2821aadf399453dabc8f9e0e4d73e6c87544450f4abc006a2";
    let m2 = home.ok(&["magnet", "make", v2]);
    assert_eq!(m2["parsed"]["info_hash_v2"], v2);
    home.fw(&["magnet", "parse", m2["magnet"].as_str().unwrap()])
        .assert()
        .success()
        .stdout(predicate::str::contains("v2 hash").and(predicate::str::contains("(no name)")));
    let (e, code) = home.err(&["magnet", "make", "xyz"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("invalid_input", 5));
    let (e, _) = home.err(&["magnet", "parse", "http://x"]);
    assert!(e["hint"].as_str().unwrap().contains("magnet:?xt=urn:btih"));
}

#[test]
fn create_torrent_variants_and_torrent_info() {
    let home = TestHome::bare();
    let dir = tempfile::tempdir().unwrap();
    let album = dir.path().join("album");
    write_payload(&album.join("a.bin"), 100_000, 1);
    write_payload(&album.join("b.bin"), 50_000, 2);

    let hybrid = home.ok(&["create-torrent", album.to_str().unwrap()]);
    let file = hybrid["created"]["torrent_file"]
        .as_str()
        .unwrap()
        .to_string();
    assert_eq!(
        std::path::Path::new(&file),
        home.path().join("Downloads/Torrents/album.torrent")
    );
    assert!(hybrid["created"]["info"]["info_hash_v1"].is_string());
    assert!(hybrid["created"]["info"]["info_hash_v2"].is_string());
    assert_eq!(
        hybrid["created"]["info"]["trackers"]
            .as_array()
            .unwrap()
            .len(),
        20
    );
    assert!(hybrid["seeding"].is_null());

    let info = home.ok(&["torrent-info", &file]);
    assert_eq!(info["name"], "album");
    assert!(info["total_bytes"].as_u64().unwrap() >= 150_000);

    let out = dir.path().join("v1.torrent");
    let v1 = home.ok(&[
        "create-torrent",
        album.to_str().unwrap(),
        "-o",
        out.to_str().unwrap(),
        "--v1-only",
        "--no-default-trackers",
        "-t",
        "udp://a:1",
        "-t",
        "udp://a:1",
        "--web-seed",
        "http://w/",
        "--comment",
        "hi",
        "--piece-size",
        "16384",
    ]);
    assert!(v1["created"]["info"]["info_hash_v2"].is_null());
    assert_eq!(
        v1["created"]["info"]["trackers"],
        serde_json::json!(["udp://a:1"])
    );
    assert_eq!(v1["created"]["info"]["piece_size"], 16384);

    let v2 = home.ok(&[
        "create-torrent",
        album.join("a.bin").to_str().unwrap(),
        "--v2-only",
        "--private",
    ]);
    assert!(v2["created"]["info"]["info_hash_v1"].is_null());
    assert_eq!(
        v2["created"]["info"]["trackers"].as_array().unwrap().len(),
        0,
        "private: no default trackers"
    );

    home.fw(&[
        "create-torrent",
        album.to_str().unwrap(),
        "-o",
        out.to_str().unwrap(),
    ])
    .assert()
    .success()
    .stdout(predicate::str::contains("created:").and(predicate::str::contains("magnet")));
    home.fw(&["torrent-info", out.to_str().unwrap()])
        .assert()
        .success()
        .stdout(predicate::str::contains("v2 hash"));

    let (e, code) = home.err(&[
        "create-torrent",
        album.to_str().unwrap(),
        "--piece-size",
        "1000",
    ]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("invalid_input", 5));
    let (e, code) = home.err(&["create-torrent", "/no/such/thing"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
    let empty = dir.path().join("empty");
    std::fs::create_dir_all(&empty).unwrap();
    let (e, _) = home.err(&["create-torrent", empty.to_str().unwrap()]);
    assert_eq!(e["code"], "invalid_input");
    let bad = dir.path().join("bad.torrent");
    std::fs::write(&bad, b"not bencode").unwrap();
    let (e, _) = home.err(&["torrent-info", bad.to_str().unwrap()]);
    assert_eq!(e["code"], "invalid_input");
    let (e, _) = home.err(&["create-torrent", album.to_str().unwrap(), "--seed"]);
    assert_eq!(e["code"], "daemon_not_running");
}

#[test]
fn settings_through_the_command_line() {
    let home = TestHome::bare();
    let list = home.ok(&["settings", "list"]);
    assert_eq!(
        list["settings"].as_array().unwrap().len(),
        frostwire::settings::KEYS.len()
    );
    let set = home.ok(&["settings", "set", "download_limit", "2M"]);
    assert_eq!(set["changed"][0]["value"], 2 * 1024 * 1024);
    assert_eq!(set["applied_to_engine"], false);
    assert_eq!(
        home.ok(&["settings", "get", "download_limit"])["value"],
        2 * 1024 * 1024
    );
    let reset = home.ok(&["settings", "reset", "download_limit"]);
    assert_eq!(reset["changed"][0]["value"], 0);
    home.ok(&["settings", "set", "dht", "off"]);
    let all = home.ok(&["settings", "reset", "--all"]);
    assert_eq!(
        all["changed"].as_array().unwrap().len(),
        frostwire::settings::KEYS.len()
    );
    assert_eq!(home.ok(&["settings", "get", "dht"])["value"], true);
    let path = home.ok(&["settings", "path"]);
    assert!(path["path"].as_str().unwrap().ends_with("settings.json"));
    let (e, code) = home.err(&["settings", "get", "nope"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
    let (_, code) = home.err(&["settings", "set", "listen_port", "99999"]);
    assert_eq!(code, 5);
    home.fw(&["settings", "list"])
        .assert()
        .success()
        .stdout(predicate::str::contains("i2p.port"));
    home.fw(&["settings", "set", "listen_interfaces", ""])
        .assert()
        .success()
        .stdout(predicate::str::contains("(empty)"));
    home.fw(&["settings", "get", "save_dir"]).assert().success();
    home.fw(&["settings", "reset", "--all"]).assert().success();
    home.fw(&["settings", "path"]).assert().success();
    std::fs::write(home.path().join("settings.json"), "{oops").unwrap();
    let (e, _) = home.err(&["settings", "list"]);
    assert_eq!(e["code"], "invalid_input");
}

#[test]
fn vpn_reports_a_method() {
    let home = TestHome::bare();
    let v = home.ok(&["vpn"]);
    assert!(v["active"].is_boolean());
    assert!(v["method"].is_string());
    home.fw(&["vpn"])
        .assert()
        .success()
        .stdout(predicate::str::contains("VPN"));
}

#[test]
fn icebridge_identity_is_created_once_and_read_back() {
    let home = TestHome::bare();
    let (e, code) = home.err(&["icebridge", "identity"]);
    assert_eq!((e["code"].as_str().unwrap(), code), ("not_found", 4));
    let created = home.ok(&["icebridge", "identity", "--create", "--bits", "8"]);
    assert_eq!(created["created"], true);
    let bits = created["pow_bits"].as_u64().unwrap();
    assert!(bits >= 8);
    // Asking for 8 bits can still land on 20 or more (about 1 key in 4096): valid follows
    // the bits the key has, not the bits asked for.
    assert_eq!(
        created["valid"],
        bits >= 20,
        "valid means FrostWire's 20 bits: {created}"
    );
    let read = home.ok(&["icebridge", "identity", "--create"]);
    assert_eq!(
        read["created"], false,
        "an existing identity is never replaced"
    );
    assert_eq!(read["node_id"], created["node_id"]);
    home.fw(&["icebridge", "identity"])
        .assert()
        .success()
        .stdout(predicate::str::contains("node id"));
    let file = home.path().join("identity.dat");
    assert_eq!(std::fs::read(&file).unwrap().len(), 200);
    let junk = home.path().join("junk.dat");
    std::fs::write(&junk, b"junk").unwrap();
    let (e, _) = home.err(&["icebridge", "identity", "--file", junk.to_str().unwrap()]);
    assert_eq!(e["code"], "invalid_input");
    let err = frostwire::icebridge::create(&file, 8).unwrap_err();
    assert_eq!(err.code, frostwire::error::ErrorCode::Conflict);
    let too_many = frostwire::icebridge::create(&home.path().join("x/new.dat"), 65).unwrap_err();
    assert_eq!(too_many.code, frostwire::error::ErrorCode::InvalidInput);
}

#[test]
fn a_full_strength_identity_is_valid() {
    let dir = tempfile::tempdir().unwrap();
    let s =
        frostwire::icebridge::create(&dir.path().join("id.dat"), frostwire::icebridge::POW_BITS)
            .unwrap();
    assert!(s.valid);
    assert!(s.pow_bits >= 20);
}

#[cfg(unix)]
#[test]
fn default_private_home() {
    let dir = tempfile::tempdir().unwrap();
    for (xdg, root) in [
        ("", ".config"),
        ("relative", ".config"),
        (dir.path().to_str().unwrap(), ""),
    ] {
        let expected = dir.path().join(root).join("frostwire/settings.json");
        assert_cmd::Command::cargo_bin("fw")
            .unwrap()
            .env_remove("FW_HOME")
            .env_remove("FW_JSON")
            .env("HOME", dir.path())
            .env("XDG_CONFIG_HOME", xdg)
            .args(["settings", "path"])
            .assert()
            .success()
            .stdout(predicate::str::contains(
                expected.to_string_lossy().as_ref(),
            ));
    }
}

#[test]
fn json_escapes_controls_in_the_original_magnet() {
    let home = TestHome::bare();
    let uri = format!("magnet:?xt=urn:btih:{V1}&dn=a\u{9b}\x7fb");
    let result = home
        .fw(&["--json", "magnet", "parse", &uri])
        .assert()
        .success()
        .stderr("");
    let text = std::str::from_utf8(&result.get_output().stdout).unwrap();
    assert!(!text.trim_end().contains(char::is_control));
    let json: serde_json::Value = serde_json::from_str(text).unwrap();
    assert_eq!(json["data"]["magnet"], uri);
    assert_eq!(json["data"]["parsed"]["name"], "a  b");
}

#[test]
fn errors_keep_untrusted_text_on_one_line() {
    let home = TestHome::bare();
    let result = home
        .fw(&["magnet", "parse", "a\x1b[31m\nb"])
        .assert()
        .failure();
    let text = std::str::from_utf8(&result.get_output().stderr).unwrap();
    assert!(text.contains("a [31m b"), "{text:?}");
}
