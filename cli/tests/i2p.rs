// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The I2P SAM probe against fake bridges, `fw i2p`, and the built-in router. The router never
//! reseeds here, so it stays offline and never gets tunnels.

mod common;

use common::{TestHome, fake_sam};
use frostwire::i2p::{Outcome, probe, probe_with_console};
use frostwire::i2p_tracker::{FALLBACK, is_i2p, saved_without};
use frostwire::router::{Builtin, Phase, RETRY_AFTER, Want};
use std::time::{Duration, Instant};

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

// Hold the TCP port without listening. A released ephemeral port could be
// reused by a parallel fake SAM server before the probe connects.
fn closed_port() -> (socket2::Socket, u16) {
    let socket = socket2::Socket::new(socket2::Domain::IPV4, socket2::Type::STREAM, None).unwrap();
    socket
        .bind(&std::net::SocketAddr::from(([127, 0, 0, 1], 0)).into())
        .unwrap();
    let port = socket.local_addr().unwrap().as_socket().unwrap().port();
    (socket, port)
}

#[test]
fn closed_ports_and_an_open_console() {
    let (_sam_guard, sam) = closed_port();
    let (_console_guard, console) = closed_port();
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
    let (_guard, port) = closed_port();
    let closed = port.to_string();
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
    assert_eq!(on["router"], "external");
    assert!(on["builtin"].is_null(), "{on}");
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

/// Every address we ship is a whole destination, as the router reads them.
#[test]
fn the_shipped_tracker_addresses_are_valid() {
    let names: Vec<&str> = frostwire::router::TRACKERS
        .lines()
        .filter(|l| !l.starts_with('#'))
        .map(|l| {
            let (name, address) = l.split_once('=').expect(l);
            let to = ::i2p::data::Destination::from_base64(address);
            assert!(to.is_ok(), "{name}: {:?}", to.err());
            name
        })
        .collect();
    assert!(names.len() >= 5, "{names:?}");
    let unique: std::collections::HashSet<&&str> = names.iter().collect();
    assert_eq!(unique.len(), names.len());
}

/// Waits for the built-in router to reach `phase`, and returns the report.
fn wait_for_phase(home: &TestHome, phase: &str) -> serde_json::Value {
    let end = Instant::now() + Duration::from_secs(20);
    loop {
        let r = home.ok(&["i2p", "status"]);
        if r["builtin"]["phase"] == phase {
            return r;
        }
        assert!(Instant::now() < end, "never {phase}: {r}");
        std::thread::sleep(Duration::from_millis(100));
    }
}

#[test]
fn the_built_in_router_lives_and_dies_with_the_engine() {
    let home = TestHome::new();
    home.ok(&["settings", "set", "i2p.reseed", "off"]);

    // Without an engine the choice is saved, and the report says what is missing.
    let saved = home.ok(&["i2p", "start"]);
    assert_eq!(saved["router"], "builtin");
    assert_eq!(saved["enabled"], true);
    assert_eq!(saved["engine_running"], false);
    assert_eq!(saved["builtin"]["phase"], "off");
    assert!(saved["advice"].as_str().unwrap().contains("fw start"));

    home.start();
    let up = wait_for_phase(&home, "starting");
    // Without an address book, the router would find no I2P tracker by name.
    let book = std::fs::read_to_string(home.path().join("i2p/hosts.txt")).unwrap();
    assert!(book.contains("tracker2.postman.i2p="), "{book}");
    assert_eq!(up["probe"]["outcome"], "sam_ok", "{up}");
    let port = u16::try_from(up["port"].as_u64().unwrap()).unwrap();
    assert!(probe("127.0.0.1", port, T).ok());
    home.fw(&["i2p", "status"])
        .assert()
        .success()
        .stdout(predicates::str::contains("built-in router starting"));

    let off = home.ok(&["i2p", "stop"]);
    assert_eq!(off["builtin"]["phase"], "off");
    assert!(!probe("127.0.0.1", port, T).ok(), "its SAM bridge is gone");

    // An external router replaces it, and --builtin brings it back.
    home.ok(&["i2p", "start"]);
    wait_for_phase(&home, "starting");
    let sam = fake_sam("HELLO REPLY RESULT=OK VERSION=3.3\n").to_string();
    assert_eq!(
        home.ok(&["i2p", "start", "--port", &sam])["router"],
        "external"
    );
    home.ok(&["i2p", "start", "--builtin"]);
    let again = wait_for_phase(&home, "starting");
    let port = u16::try_from(again["port"].as_u64().unwrap()).unwrap();
    home.ok(&["stop"]);
    assert!(
        !probe("127.0.0.1", port, T).ok(),
        "it ended with the engine"
    );
}

/// The router talks to the internet by itself, so VPN-Drop protection must stop it as well.
#[test]
fn vpn_drop_protection_stops_the_built_in_router() {
    let home = TestHome::new();
    let root = frostwire::paths::Home::at(home.path());
    let mut s = frostwire::settings::Settings {
        listen_interfaces: "127.0.0.1:0".into(),
        dht: false,
        lsd: false,
        upnp: false,
        natpmp: false,
        vpn_required: true,
        ..Default::default()
    };
    s.i2p.enabled = true;
    s.i2p.reseed = false;
    s.save(&root).unwrap();
    let engine = frostwire::engine::Engine::start(root).unwrap();

    engine.vpn_tick(Some(false));
    let held = engine.router_status();
    assert_eq!(
        (held.phase, held.sam_address),
        (Phase::NoVpn, None),
        "{held:?}"
    );
    engine.vpn_tick(Some(true));
    let sam = engine.router_status().sam_address.expect("it runs");
    engine.vpn_tick(Some(false));
    assert_eq!(engine.router_status().phase, Phase::NoVpn);
    assert!(!probe("127.0.0.1", sam.port(), T).ok());
    engine.shutdown();
}

#[test]
fn a_router_that_cannot_start_says_why_and_is_not_retried_at_once() {
    let home = TestHome::new();
    let file = home.path().join("a-file");
    std::fs::write(&file, "x").unwrap();
    let router = Builtin::new(&file);
    let on = Want::On {
        reseed: false,
        share: 0,
        upnp: false,
    };
    assert_eq!(router.sync(on), None);
    let failed = router.status();
    assert_eq!(failed.phase, Phase::Failed);
    assert!(failed.last_error.is_some());
    std::fs::remove_file(&file).unwrap();
    assert_eq!(router.sync(on), None);
    assert_eq!(
        router.status().phase,
        Phase::Failed,
        "waits {RETRY_AFTER:?}"
    );
    // Turning it off and on again tries at once.
    router.sync(Want::Off);
    router.sync(on);
    assert_eq!(router.status().phase, Phase::Starting);
    router.sync(Want::Off);
    for p in [
        Phase::Off,
        Phase::Starting,
        Phase::Ready,
        Phase::NoVpn,
        Phase::Failed,
    ] {
        assert_ne!(p.advice(), "");
    }
}

/// Once the router is ready, libtorrent opens its I2P session there, and leaves with it.
#[test]
fn libtorrent_connects_to_the_router_when_it_is_ready() {
    let home = TestHome::new();
    let root = frostwire::paths::Home::at(home.path());
    let mut s = frostwire::settings::Settings::load(&root).unwrap();
    s.i2p.enabled = true;
    s.i2p.reseed = false;
    s.save(&root).unwrap();
    let engine = frostwire::engine::Engine::start(root).unwrap();
    let magnet = "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&tr=http://tracker2.postman.i2p/announce.php";
    engine
        .add(
            &frostwire::protocol::AddSource::Magnet(magnet.to_string()),
            None,
            &[],
            false,
            &frostwire::files::Selection::default(),
        )
        .unwrap();

    let sam = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    sam.set_nonblocking(true).unwrap();
    let address = sam.local_addr().unwrap();
    std::thread::sleep(Duration::from_millis(300));
    assert!(sam.accept().is_err(), "nobody told libtorrent yet");
    engine.set_router_address(Some(address));
    assert!(
        common::wait_until(Duration::from_secs(10), || sam.accept().is_ok()),
        "libtorrent opens its I2P session on the router"
    );
    engine.set_router_address(None);
    engine.shutdown();
}

/// The router shares bandwidth as set, and never asks the home router to open a port while
/// VPN-Drop protection is on: that would publish the address the VPN hides.
#[test]
fn the_router_shares_as_set_and_keeps_upnp_off_behind_a_vpn() {
    use frostwire::engine::router_want;
    let mut s = frostwire::settings::Settings::default();
    s.i2p.enabled = true;
    s.set("i2p.share", "128k").unwrap();
    assert_eq!(s.get("i2p.share").unwrap(), serde_json::json!(128 * 1024));
    let on = |reseed, share, upnp| Want::On {
        reseed,
        share,
        upnp,
    };
    assert_eq!(router_want(&s, false), on(true, 128 * 1024, true));
    s.upnp = false;
    assert_eq!(router_want(&s, false), on(true, 128 * 1024, false));
    s.upnp = true;
    s.vpn_required = true;
    assert_eq!(router_want(&s, false), on(true, 128 * 1024, false));
    s.set("i2p.share", "0").unwrap();
    assert_eq!(router_want(&s, false), on(true, 0, false));
    s.i2p.router = frostwire::router::RouterKind::External;
    assert_eq!(router_want(&s, false), Want::Off);
}

/// Changing what the router should do starts it again with the new settings.
#[test]
fn a_router_starts_again_when_its_settings_change() {
    let home = TestHome::new();
    let router = Builtin::new(home.path().join("i2p"));
    let quiet = Want::On {
        reseed: false,
        share: 0,
        upnp: false,
    };
    router.sync(quiet);
    assert_eq!(router.status().phase, Phase::Starting);
    router.sync(Want::On {
        reseed: false,
        share: 64 * 1024,
        upnp: false,
    });
    assert_eq!(
        router.status().phase,
        Phase::Starting,
        "running with the new share"
    );
    let status = router.status();
    assert_eq!(
        (
            status.transit_tunnels,
            status.transit_bytes,
            status.public_address
        ),
        (0, 0, None)
    );
    router.sync(Want::Off);
    assert_eq!(router.status().phase, Phase::Off);
}

const HASH: &str = "c12fe1c06bba254a9dc9f519b335aa7c1367a88a";
const OWN: &str = "http://tracker.example.i2p/announce";

/// The trackers `fw trackers` lists: URL and whether fw added it.
fn trackers(report: &serde_json::Value) -> Vec<(&str, bool)> {
    let list = report["trackers"].as_array().unwrap();
    list.iter()
        .map(|t| {
            (
                t["url"].as_str().unwrap(),
                t["fallback"].as_bool().unwrap_or(false),
            )
        })
        .collect()
}

/// An I2P only transfer without an I2P tracker gets the fallback one, and no other transfer.
#[test]
fn only_an_i2p_only_transfer_without_an_i2p_tracker_gets_the_fallback() {
    let home = TestHome::new();
    home.start();
    let clearnet = "udp://tracker.example:1337/announce";
    let magnet = |n: u8, tracker: &str| {
        let hash = format!("{n:02x}{}", &HASH[2..]);
        let tr = if tracker.is_empty() {
            String::new()
        } else {
            format!("&tr={tracker}")
        };
        (hash.clone(), format!("magnet:?xt=urn:btih:{hash}{tr}"))
    };
    for (n, network, tracker, expected) in [
        (1, "i2p", "", vec![(FALLBACK, true)]),
        (
            2,
            "i2p",
            clearnet,
            vec![(clearnet, false), (FALLBACK, true)],
        ),
        (3, "i2p", OWN, vec![(OWN, false)]),
        (4, "mixed", "", vec![]),
        (5, "clearnet", clearnet, vec![(clearnet, false)]),
        (6, "i2p", FALLBACK, vec![(FALLBACK, false)]),
    ] {
        let (hash, uri) = magnet(n, tracker);
        let added = home.ok(&["download", &uri, "--network", network, "--paused"]);
        let report = home.ok(&["trackers", &hash]);
        assert_eq!(trackers(&report), expected, "{network} {tracker}");
        let shown = added["transfer"]["magnet"].as_str().unwrap();
        assert_eq!(shown.contains("w7tpbz"), n == 6, "{shown}");
    }
}

/// The fallback leaves when the transfer gets an I2P tracker, comes back with its removal, and
/// cannot be removed by hand.
#[test]
fn the_fallback_gives_way_to_the_transfers_own_i2p_tracker() {
    let home = TestHome::new();
    home.start();
    home.ok(&["download", HASH, "--network", "i2p", "--paused"]);
    home.fw(&["trackers", HASH])
        .assert()
        .success()
        .stdout(predicates::str::contains("added by fw"));
    let (e, _) = home.err(&["trackers", HASH, "--remove", FALLBACK]);
    assert!(e["hint"].as_str().unwrap().contains("--add"), "{e}");
    let own = home.ok(&["trackers", HASH, "--add", OWN]);
    assert_eq!(trackers(&own), [(OWN, false)]);
    let back = home.ok(&["trackers", HASH, "--remove", OWN]);
    assert_eq!(trackers(&back), [(FALLBACK, true)]);
    // Added by a person it is theirs.
    let theirs = home.ok(&["trackers", HASH, "--add", FALLBACK]);
    assert_eq!(trackers(&theirs), [(FALLBACK, false)]);
}

/// Makes a torrent of one small file without trackers and adds it paused.
fn add_torrent(home: &TestHome, more: &[&str]) -> String {
    let dir = home.path().join("content");
    common::write_payload(&dir.join("one.bin"), 40_000, 7);
    let mut args = vec![
        "create-torrent",
        dir.to_str().unwrap(),
        "--no-default-trackers",
    ];
    args.extend_from_slice(more);
    let made = home.ok(&args);
    let file = made["created"]["torrent_file"].as_str().unwrap();
    home.ok(&["download", file, "--network", "i2p", "--paused"]);
    made["created"]["info"]["id"].as_str().unwrap().to_string()
}

/// A private torrent is only ever announced to its own trackers.
#[test]
fn a_private_torrent_gets_no_fallback() {
    let home = TestHome::new();
    home.start();
    let id = add_torrent(&home, &["--private"]);
    assert_eq!(trackers(&home.ok(&["trackers", &id])), []);
}

/// The fallback is never saved, so a transfer that leaves I2P leaves it behind too.
#[test]
fn the_fallback_is_not_saved_with_the_transfer() {
    let home = TestHome::new();
    home.start();
    let id = add_torrent(&home, &[]);
    assert_eq!(trackers(&home.ok(&["trackers", &id])), [(FALLBACK, true)]);
    home.ok(&["stop"]);
    let saved = home
        .path()
        .join("transfers")
        .join(format!("{id}.fastresume"));
    let data = std::fs::read(&saved).unwrap();
    assert!(!data.windows(6).any(|w| w == b"w7tpbz"), "saved with it");
    assert!(rlibtorrent::AddTorrentParams::from_resume_data(&data).is_ok());

    home.start();
    assert_eq!(trackers(&home.ok(&["trackers", &id])), [(FALLBACK, true)]);
    // As when a magnet's metadata arrives, the engine writes the .torrent itself.
    let torrent = saved.with_extension("torrent");
    std::fs::remove_file(&torrent).unwrap();
    home.ok(&["show", &id]);
    let data = std::fs::read(&torrent).unwrap();
    assert!(!data.windows(6).any(|w| w == b"w7tpbz"), "in its .torrent");
    assert!(rlibtorrent::AddTorrentParams::from_bytes(&data).is_ok());
    home.ok(&["network", &id, "mixed"]);
    assert_eq!(trackers(&home.ok(&["trackers", &id])), []);
    home.ok(&["network", &id, "i2p"]);
    assert_eq!(trackers(&home.ok(&["trackers", &id])), [(FALLBACK, true)]);
}

/// Only the tracker list of resume data changes; an info dictionary that is not in canonical
/// order keeps its bytes, and with them its hash.
#[test]
fn cleaning_resume_data_touches_nothing_else() {
    let n = FALLBACK.len();
    let info = "4:infod1:zi1e1:ai2ee";
    let own = format!("l{}:{OWN}e", OWN.len());
    let data = format!("d{info}8:trackersl{own}l{n}:{FALLBACK}e4:ruleee");
    let clean = saved_without(data.as_bytes());
    let expected = format!("d{info}8:trackersl{own}4:ruleee");
    assert_eq!(clean.map(|c| String::from_utf8(c).unwrap()), Some(expected));
    let torrent = format!("d8:announce{n}:{FALLBACK}{info}e");
    assert_eq!(
        saved_without(torrent.as_bytes()),
        Some(format!("d{info}e").into_bytes())
    );
    for bad in ["", "d", "le", "d1:a", "d8:trackersl"] {
        assert_eq!(saved_without(bad.as_bytes()), None, "{bad}");
    }
}

#[test]
fn i2p_tracker_hosts() {
    for yes in [OWN, FALLBACK, "udp://X.I2P:6969/a", "http://u:p@x.i2p"] {
        assert!(is_i2p(yes), "{yes}");
    }
    for no in ["", "x.i2p", "http://x.i2p.example/", "http://x/?y=.i2p"] {
        assert!(!is_i2p(no), "{no}");
    }
}
