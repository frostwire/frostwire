// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The I2P SAM probe against fake bridges, and `fw i2p`.

mod common;

use common::{TestHome, fake_sam, free_port};
use frostwire::i2p::{Outcome, probe, probe_with_console};
use std::time::Duration;

const T: Duration = Duration::from_secs(2);

#[test]
fn a_sam_bridge_is_recognized_with_its_version() {
    let port = fake_sam("HELLO REPLY RESULT=OK VERSION=3.1\n");
    let r = probe("127.0.0.1", port, T);
    assert!(r.ok());
    assert_eq!(r.sam_version, "3.1");
}

#[test]
fn something_else_is_not_sam() {
    let port = fake_sam("SSH-2.0-OpenSSH_9.6\r\n");
    assert_eq!(probe("127.0.0.1", port, T).outcome, Outcome::NotSam);
    let silent = fake_sam("");
    assert_eq!(probe("127.0.0.1", silent, T).outcome, Outcome::NotSam);
}

#[test]
fn closed_ports_and_an_open_console() {
    let sam = free_port();
    let console = free_port();
    assert_eq!(
        probe_with_console("127.0.0.1", sam, console, T).outcome,
        Outcome::Closed
    );
    let console = fake_sam("HTTP/1.1 200 OK\r\n\r\n");
    assert_eq!(
        probe_with_console("127.0.0.1", sam, console, T).outcome,
        Outcome::SamOffConsoleUp
    );
}

#[test]
fn unresolvable_hosts_are_unreachable() {
    let r = probe("no-such-host.invalid", 7656, T);
    assert_eq!(r.outcome, Outcome::Unreachable);
    for o in [
        Outcome::SamOk,
        Outcome::SamOffConsoleUp,
        Outcome::Closed,
        Outcome::NotSam,
        Outcome::Unreachable,
    ] {
        assert_ne!(o.advice(), "");
    }
}

#[test]
fn fw_i2p_start_refuses_without_a_router_and_works_with_one() {
    let home = TestHome::new();
    let closed = free_port().to_string();
    let (e, code) = home.err(&["i2p", "start", "--port", &closed]);
    assert_eq!(e["code"], "i2p_unavailable");
    assert_eq!(code, 11);
    assert_eq!(home.ok(&["settings", "get", "i2p.enabled"])["value"], false);

    let forced = home.ok(&["i2p", "start", "--port", &closed, "--force"]);
    assert_eq!(forced["enabled"], true);
    assert_eq!(forced["engine_running"], false);

    let port = fake_sam("HELLO REPLY RESULT=OK VERSION=3.3\n").to_string();
    let on = home.ok(&["i2p", "start", "--host", "127.0.0.1", "--port", &port]);
    assert_eq!(on["probe"]["outcome"], "sam_ok");
    assert_eq!(on["probe"]["sam_version"], "3.3");
    let status = home.ok(&["i2p", "status"]);
    assert_eq!(status["enabled"], true);
    let off = home.ok(&["i2p", "stop"]);
    assert_eq!(off["enabled"], false);
    home.fw(&["i2p", "status"])
        .assert()
        .success()
        .stdout(predicates::str::contains("I2P off"));
}

/// Windows reports a refused loopback connect as a timeout after about two seconds; Unix
/// refuses at once. Both mean the port is closed, but a timeout on another host does not.
#[test]
fn a_loopback_timeout_counts_as_a_closed_port() {
    use std::io::ErrorKind::{ConnectionRefused, TimedOut};
    assert!(frostwire::i2p::is_closed_port(false, ConnectionRefused));
    assert!(frostwire::i2p::is_closed_port(true, TimedOut));
    assert!(!frostwire::i2p::is_closed_port(false, TimedOut));
    assert!(!frostwire::i2p::is_closed_port(
        true,
        std::io::ErrorKind::PermissionDenied
    ));
}
