// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Error codes, JSON envelopes, the engine protocol, colors and paths.

use frostwire::error::{ErrorCode, FwError};
use frostwire::output::{ColorChoice, Style, failure_json, fit, success_json};
use frostwire::paths::{Home, default_save_dir, write_atomic};
use frostwire::protocol::{AddSource, DaemonInfo, Envelope, Reply, Request};
use std::collections::HashSet;

#[test]
fn error_codes_have_unique_names_and_exit_statuses() {
    let mut names = HashSet::new();
    let mut exits = HashSet::new();
    for c in ErrorCode::ALL {
        assert!(names.insert(c.as_str()));
        assert!(exits.insert(c.exit_code()));
        assert_ne!(c.exit_code(), 0);
        assert_eq!(serde_json::to_value(c).unwrap(), c.as_str());
        let back: ErrorCode = serde_json::from_value(serde_json::json!(c.as_str())).unwrap();
        assert_eq!(back, c);
    }
}

#[test]
fn errors_convert_from_their_sources() {
    let io = std::io::Error::new(std::io::ErrorKind::PermissionDenied, "no");
    assert_eq!(FwError::io("x", &io).code, ErrorCode::Io);
    let json: FwError = serde_json::from_str::<u8>("x").unwrap_err().into();
    assert_eq!(json.code, ErrorCode::InvalidInput);
    let lt: FwError = rlibtorrent::Error::Libtorrent("boom".into()).into();
    assert_eq!(lt.code, ErrorCode::Engine);
    assert!(lt.to_string().contains("boom"));
    let e: Box<dyn std::error::Error> = Box::new(FwError::internal("i"));
    assert_eq!(e.to_string(), "i");
}

#[test]
fn envelopes_have_a_fixed_key_order() {
    let ok = success_json("vpn", serde_json::json!({"b": 1, "a": 2}));
    assert_eq!(
        ok.to_string(),
        r#"{"schema_version":1,"ok":true,"command":"vpn","data":{"b":1,"a":2}}"#
    );
    let err = failure_json("x", &FwError::invalid("m").with_hint("h"));
    assert_eq!(
        err.to_string(),
        r#"{"schema_version":1,"ok":false,"command":"x","error":{"code":"invalid_input","message":"m","hint":"h"}}"#
    );
}

#[test]
#[expect(clippy::too_many_lines, reason = "one of each request")]
fn the_protocol_round_trips() {
    let reqs = vec![
        Request::Status,
        Request::List,
        Request::Shutdown,
        Request::ReloadSettings,
        Request::Get { id: "a".into() },
        Request::Settle { id: "a".into() },
        Request::Resume { id: "a".into() },
        Request::Remove {
            id: "a".into(),
            delete_files: true,
            delete_torrent: true,
        },
        Request::Add {
            source: AddSource::TorrentFile("/x.torrent".into()),
            save_dir: Some("/d".into()),
            peers: vec!["1.2.3.4:5".into()],
            paused: true,
            only: vec!["*.mkv".into()],
            sequential: true,
            network: Some(frostwire::network::NetworkMode::I2pOnly),
            seeding: frostwire::seeding::SeedOptions {
                time: Some(frostwire::seeding::Choice::Set(60)),
                ..Default::default()
            },
            published: true,
        },
        Request::Files { id: "a".into() },
        Request::Prioritize {
            id: "a".into(),
            priority: frostwire::files::Priority::Skip,
            files: vec!["0".into(), "*.nfo".into()],
        },
        Request::Sequential {
            id: "a".into(),
            on: true,
        },
        Request::PauseAll,
        Request::ResumeAll,
        Request::Recheck { id: "a".into() },
        Request::Announce { id: "a".into() },
        Request::Peers { id: "a".into() },
        Request::Trackers {
            id: "a".into(),
            add: vec!["udp://t:1/a".into()],
            remove: vec![],
        },
        Request::Limit {
            id: "a".into(),
            download: Some(1),
            upload: None,
            seeding: frostwire::seeding::SeedOptions {
                ratio: Some(frostwire::seeding::Choice::Default),
                no_seed: Some(true),
                ..Default::default()
            },
        },
        Request::Network {
            id: "a".into(),
            mode: frostwire::network::NetworkMode::ClearnetOnly,
        },
        Request::Move {
            id: "a".into(),
            dir: "/d".into(),
            timeout_secs: 5,
        },
    ];
    for r in reqs {
        let e = Envelope {
            token: "t".into(),
            request: r,
        };
        let back: Envelope = serde_json::from_str(&serde_json::to_string(&e).unwrap()).unwrap();
        assert_eq!(back, e);
    }
    let minimal: Request =
        serde_json::from_str(r#"{"op":"add","source":{"magnet":"m"},"save_dir":null}"#).unwrap();
    assert!(matches!(
        minimal,
        Request::Add { paused: false, sequential: false, ref only, .. } if only.is_empty()
    ));
    let err = Reply::err(FwError::invalid("x"));
    let back: Reply = serde_json::from_str(&serde_json::to_string(&err).unwrap()).unwrap();
    assert_eq!(
        back.into_result().unwrap_err().code,
        ErrorCode::InvalidInput
    );
    assert!(
        serde_json::from_str::<Reply>(r#"{"ok":true,"error":{"code":"io","message":"m"}}"#)
            .is_err()
    );
    let d = DaemonInfo {
        pid: 1,
        port: 2,
        token: "t".into(),
        version: "v".into(),
        started_at: 3,
        locked: true,
    };
    assert_eq!(
        serde_json::from_value::<DaemonInfo>(serde_json::to_value(&d).unwrap()).unwrap(),
        d
    );
}

#[test]
fn styles_and_tables() {
    let on = Style { color: true };
    for (s, code) in [
        (on.bold("x"), "1"),
        (on.dim("x"), "2"),
        (on.red("x"), "31"),
        (on.green("x"), "32"),
        (on.yellow("x"), "33"),
        (on.cyan("x"), "36"),
    ] {
        check_splits(&s, &s);
        assert_eq!(s, format!("\u{1b}[{code}mx\u{1b}[0m"));
    }
    assert!(!ColorChoice::Never.enabled(false, true));
    let _ = Style::for_stream(ColorChoice::Never, true);
    assert_eq!(fit("", 0), "");
    assert_eq!(fit("abc", 3), "abc");
}

#[test]
fn homes_resolve_and_atomic_writes_replace() {
    let dir = tempfile::tempdir().unwrap();
    let explicit = Home::resolve(Some(dir.path())).unwrap();
    assert_eq!(explicit.root(), dir.path());
    for p in [
        explicit.log_file(),
        explicit.incoming_dir(),
        explicit.identity_file(),
        explicit.transfers_dir(),
    ] {
        assert!(p.starts_with(dir.path()));
    }
    assert!(Home::resolve(None).is_ok());
    assert!(default_save_dir().is_absolute() || default_save_dir().starts_with("."));
    let f = dir.path().join("f");
    write_atomic(&f, b"1", false).unwrap();
    write_atomic(&f, b"22", true).unwrap();
    assert_eq!(std::fs::read(&f).unwrap(), b"22");
    let e = write_atomic(&dir.path().join("missing/dir/f"), b"x", false).unwrap_err();
    assert_eq!(e.code, ErrorCode::NotFound);
}

#[test]
fn examples_and_defaults_serialize() {
    let s = serde_json::to_value(frostwire::engine::EngineStatus::example()).unwrap();
    assert_eq!(s["running"], true);
    let t = serde_json::to_value(frostwire::create::TorrentSummary::example()).unwrap();
    assert_eq!(t["files"], 1);
    let o = frostwire::create::CreateOptions::default();
    assert!(o.default_trackers && !o.private && o.piece_size == 0);
    let r = serde_json::to_value(frostwire::search::SearchResult::example()).unwrap();
    assert!(r["magnet"].as_str().unwrap().starts_with("magnet:"));
}

#[test]
fn the_home_comes_from_fw_home() {
    let dir = tempfile::tempdir().unwrap();
    let out = assert_cmd::Command::cargo_bin("fw")
        .unwrap()
        .env("FW_HOME", dir.path())
        .args(["--json", "settings", "path"])
        .output()
        .unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert!(
        v["data"]["path"]
            .as_str()
            .unwrap()
            .starts_with(dir.path().to_str().unwrap()),
        "{v}"
    );
}

#[test]
fn concurrent_atomic_writes_to_files_sharing_a_stem_do_not_mix() {
    let dir = tempfile::tempdir().unwrap();
    let json = dir.path().join("abcd.json");
    let torrent = dir.path().join("abcd.torrent");
    std::thread::scope(|s| {
        for _ in 0..4 {
            s.spawn(|| {
                for _ in 0..200 {
                    write_atomic(&json, br#"{"json":true}"#, true).unwrap();
                }
            });
            s.spawn(|| {
                for _ in 0..200 {
                    write_atomic(&torrent, &[b'd'; 4096], true).unwrap();
                }
            });
        }
    });
    assert_eq!(std::fs::read(&json).unwrap(), br#"{"json":true}"#);
    assert_eq!(std::fs::read(&torrent).unwrap(), vec![b'd'; 4096]);
    assert_eq!(
        std::fs::read_dir(dir.path()).unwrap().count(),
        2,
        "no temporary files left"
    );
}

#[cfg(unix)]
#[test]
fn an_existing_home_keeps_its_permissions() {
    use std::os::unix::fs::PermissionsExt;
    let dir = tempfile::tempdir().unwrap();
    std::fs::set_permissions(dir.path(), std::fs::Permissions::from_mode(0o755)).unwrap();
    Home::at(dir.path()).ensure().unwrap();
    let mode = std::fs::metadata(dir.path()).unwrap().permissions().mode();
    assert_eq!(mode & 0o777, 0o755);
    let fresh = dir.path().join("new-home");
    Home::at(&fresh).ensure().unwrap();
    let mode = std::fs::metadata(&fresh).unwrap().permissions().mode();
    assert_eq!(mode & 0o777, 0o700);
}

#[test]
fn private_home_with_stale_daemon_state() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    std::fs::write(home.daemon_file(), b"partial").unwrap();
    assert_eq!(
        frostwire::client::ping(&home).unwrap_err().code,
        ErrorCode::DaemonNotRunning
    );
    let error = frostwire::client::spawn(&home, &dir.path().join("missing-fw")).unwrap_err();
    assert_eq!(error.code, ErrorCode::NotFound);
    assert!(home.daemon_file().exists(), "only an engine deletes it");
}

#[test]
fn engine_reply_errors_distinguish_closed_invalid_and_timed_out_connections() {
    use std::io::{BufRead, BufReader, Write};
    use std::net::TcpListener;
    use std::time::Duration;

    for (reply, expected) in [
        (Some(""), ErrorCode::DaemonNotRunning),
        (Some("bad json\n"), ErrorCode::Internal),
        (None, ErrorCode::Timeout),
    ] {
        let listener = TcpListener::bind("127.0.0.1:0").unwrap();
        let info = DaemonInfo {
            pid: 0,
            port: listener.local_addr().unwrap().port(),
            token: "local".into(),
            version: "test".into(),
            started_at: 0,
            locked: true,
        };
        let (done, wait) = std::sync::mpsc::channel();
        let server = std::thread::spawn(move || {
            let (mut stream, _) = listener.accept().unwrap();
            let mut line = String::new();
            BufReader::new(&stream).read_line(&mut line).unwrap();
            assert_eq!(
                serde_json::from_str::<Envelope>(&line).unwrap().token,
                "local"
            );
            if let Some(text) = reply {
                stream.write_all(text.as_bytes()).unwrap();
            } else {
                let _ = wait.recv_timeout(Duration::from_secs(5));
            }
        });
        let timeout = if reply.is_some() {
            Duration::from_secs(5)
        } else {
            Duration::from_millis(100)
        };
        let result = frostwire::client::send(&info, &Request::Status, timeout);
        let _ = done.send(());
        server.join().unwrap();
        assert_eq!(result.unwrap_err().code, expected);
    }
}

fn check_splits(input: &str, expected: &str) {
    use std::io::Write;
    for at in 0..=input.len() {
        let mut out = Vec::new();
        let mut terminal = frostwire::output::Terminal::new(&mut out);
        let (a, b) = input.as_bytes().split_at(at);
        terminal.write_all(a).unwrap();
        terminal.write_all(b).unwrap();
        terminal.flush().unwrap();
        assert_eq!(out, expected.as_bytes(), "split at {at}");
    }
}

#[test]
fn terminal_keeps_only_layout_and_known_codes() {
    check_splits("\r\x1b[2K音\t楽\n", "\r\x1b[2K音\t楽\n");
    check_splits(
        "\x1b]52;c;aGk=\x07\x1b[2J\x1b[1;32m\x1b[",
        " ]52;c;aGk=  [2J [1;32m [",
    );
    let controls: String = ('\0'..='\u{9f}').filter(|c| c.is_control()).collect();
    assert_eq!(frostwire::output::single_line(&controls), " ".repeat(65));
    check_splits(
        &controls,
        &format!("{}\t\n  \r{}", " ".repeat(9), " ".repeat(51)),
    );
}
