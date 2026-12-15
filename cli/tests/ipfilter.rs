// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The IP filter: block list formats, and `fw ipfilter` without an engine.

mod common;

use common::TestHome;
use frostwire::ipfilter::{IpRange, blocking, parse_line, parse_list};
use std::io::Write;

const LIST: &str = "\
# eMule .dat
001.002.003.000 - 001.002.003.255 , 000 , Some ISP
004.005.006.007 - 004.005.006.008 , 100
# P2P (PeerGuardian)
Bad, Inc.: networks:10.20.30.0-10.20.30.255
// another comment

192.168.0.0/16
2001:db8::/32
8.8.8.8
garbage line
9.9.9.9-1.1.1.1
1.1.1.1-::1
300.1.1.1
";

#[test]
fn block_lists_in_every_format_are_read() {
    let p = parse_list(LIST.as_bytes()).unwrap();
    let shown: Vec<(String, String, &str)> = p
        .ranges
        .iter()
        .map(|r| {
            (
                r.first.to_string(),
                r.last.to_string(),
                r.description.as_str(),
            )
        })
        .collect();
    assert_eq!(
        shown,
        vec![
            ("1.2.3.0".into(), "1.2.3.255".into(), "Some ISP"),
            ("4.5.6.7".into(), "4.5.6.8".into(), ""),
            (
                "10.20.30.0".into(),
                "10.20.30.255".into(),
                "Bad, Inc.: networks"
            ),
            ("192.168.0.0".into(), "192.168.255.255".into(), ""),
            (
                "2001:db8::".into(),
                "2001:db8:ffff:ffff:ffff:ffff:ffff:ffff".into(),
                ""
            ),
            ("8.8.8.8".into(), "8.8.8.8".into(), ""),
        ]
    );
    assert_eq!(p.skipped, 4, "garbage, reversed, mixed versions, 300.x");
    assert!(blocking(&p.ranges, "192.168.7.7".parse().unwrap()).is_some());
    assert!(blocking(&p.ranges, "2001:db9::1".parse().unwrap()).is_none());
}

#[test]
fn gzip_lists_and_odd_cidrs_are_read() {
    let mut gz = flate2::write::GzEncoder::new(Vec::new(), flate2::Compression::default());
    gz.write_all(LIST.as_bytes()).unwrap();
    let p = parse_list(&gz.finish().unwrap()).unwrap();
    assert_eq!(p.ranges.len(), 6);
    assert!(
        parse_list(&[0x1f, 0x8b, 0, 1, 2]).is_err(),
        "a broken gzip stream"
    );
    let all = parse_line("0.0.0.0/0").unwrap();
    assert_eq!(all.last.to_string(), "255.255.255.255");
    assert_eq!(
        parse_line("1.2.3.4/32").unwrap().first.to_string(),
        "1.2.3.4"
    );
    assert!(parse_line("1.2.3.4/33").is_none());
    assert!(parse_line("::/129").is_none());
    assert_eq!(
        parse_line("::/0").unwrap().last.to_string(),
        "ffff:ffff:ffff:ffff:ffff:ffff:ffff:ffff"
    );
    let r = parse_line("\u{feff}1.1.1.1 - 1.1.1.2 , 1 , a\u{1b}[31mb").unwrap();
    assert_eq!(r.description, "a [31mb", "control characters are blanked");
    assert!(
        IpRange::new(r.first, r.last, &"x".repeat(500))
            .unwrap()
            .description
            .len()
            <= 200
    );
}

#[test]
fn fw_ipfilter_adds_imports_checks_and_clears() {
    let home = TestHome::bare();
    let listed = home.ok(&["ipfilter", "list"]);
    assert_eq!(listed["total"], 0);

    let added = home.ok(&[
        "ipfilter",
        "add",
        "10.0.0.0/8",
        "1.2.3.4",
        "--description",
        "lab",
    ]);
    assert_eq!(
        (added["added"].as_u64(), added["total"].as_u64()),
        (Some(2), Some(2)),
        "{added}"
    );
    assert_eq!(added["applied"], false, "no engine runs");
    let again = home.ok(&["ipfilter", "add", "1.2.3.4"]);
    assert_eq!(again["added"], 0, "duplicates are dropped: {again}");
    let (e, code) = home.err(&["ipfilter", "add", "nonsense"]);
    assert_eq!(code, 5, "{e}");

    let check = home.ok(&["ipfilter", "check", "10.9.8.7"]);
    assert_eq!(check["blocked"], true);
    assert_eq!(check["range"]["description"], "lab");
    assert_eq!(
        home.ok(&["ipfilter", "check", "11.0.0.1"])["blocked"],
        false
    );
    assert_eq!(home.err(&["ipfilter", "check", "x"]).1, 5);

    let dir = tempfile::tempdir().unwrap();
    let file = dir.path().join("level1.dat");
    std::fs::write(&file, LIST).unwrap();
    let imported = home.ok(&["ipfilter", "import", file.to_str().unwrap()]);
    assert_eq!(imported["skipped"], 4, "{imported}");
    assert_eq!(imported["total"], 8, "{imported}");
    let replaced = home.ok(&["ipfilter", "import", file.to_str().unwrap(), "--replace"]);
    assert_eq!(replaced["total"], 6, "{replaced}");
    let empty = dir.path().join("empty.txt");
    std::fs::write(&empty, "# nothing\n").unwrap();
    assert_eq!(
        home.err(&["ipfilter", "import", empty.to_str().unwrap()]).1,
        5
    );
    assert_eq!(home.err(&["ipfilter", "import", "/no/such/list"]).1, 4);

    let few = home.ok(&["ipfilter", "list", "--limit", "2"]);
    assert_eq!(few["ranges"].as_array().unwrap().len(), 2);
    home.fw(&["ipfilter", "list", "--limit", "1"])
        .assert()
        .success()
        .stdout(predicates::str::contains("and 5 more"));
    home.fw(&["ipfilter", "check", "8.8.8.8"])
        .assert()
        .success()
        .stdout(predicates::str::contains("blocked"));
    home.ok(&["ipfilter", "clear"]);
    assert_eq!(home.ok(&["ipfilter", "list"])["total"], 0);
}
