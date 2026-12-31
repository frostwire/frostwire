// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Offline updater tests. All replacements target disposable files.
mod common;

use clap::Parser;
use frostwire::{
    app::command_name,
    cli::{Cli, Command},
    update::{asset_name, how_to_update, known, refresh_with, remind, update_with},
};
use serde_json::{Value, json};
use std::{
    env::consts::{ARCH, OS},
    fs,
    path::Path,
};

fn release(tag: &str) -> Value {
    json!({"tag_name":tag,"prerelease":false,"draft":false,"assets":[{
        "name":asset_name(OS,ARCH).unwrap(),"size":3,"digest":"sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    }]})
}

#[test]
fn explicit_only() {
    for alias in ["update", "upgrade"] {
        for flag in [true, false] {
            let mut args = vec!["fw", alias];
            if flag {
                args.push("--check");
            }
            let cmd = Cli::try_parse_from(args).unwrap().command;
            assert_eq!(command_name(&cmd), "update");
            assert!(matches!(cmd,Command::Update{check} if check==flag));
        }
    }
    assert!(Cli::try_parse_from(["fw", "--check"]).is_err());
    for (os, arch, name) in [
        ("windows", "x86_64", "fw.exe"),
        ("linux", "aarch64", "fw_linux.arm64"),
        ("linux", "x86_64", "fw_linux.x86_64"),
        ("macos", "x86_64", "fw_macos.x86_64"),
        ("macos", "aarch64", "fw_macos.arm64"),
    ] {
        assert_eq!(asset_name(os, arch), Some(name));
    }
    assert_eq!(asset_name("windows", "aarch64"), None);
}

#[test]
fn check_only_selects_stable_cli() {
    let mut draft = release("fw-v18.0.0");
    draft["draft"] = json!(true);
    let mut pre = release("fw-v17.0.0");
    pre["prerelease"] = json!(true);
    let mut calls = 0;
    let result = update_with(true, Path::new(""), |url, _| {
        calls += 1;
        assert!(url.starts_with("https://api.github.com/repos/frostwire/frostwire/releases?"));
        Ok(if calls == 1 {
            let mut first = vec![release("desktop-99"); 100];
            first[0] = release("fw-v9.8.1");
            serde_json::to_vec(&first).unwrap()
        } else {
            assert!(url.ends_with("page=2"));
            json!([
                draft,
                pre,
                release("fw-v19.0.0-rc.1"),
                release("fw-v9.10.0"),
                release("fw-v9.9.0")
            ])
            .to_string()
            .into_bytes()
        })
    })
    .unwrap();
    assert_eq!(calls, 2);
    assert_eq!(result.latest.as_deref(), Some("9.10.0"));
    assert!(result.update_available && !result.installed);
    assert!(result.to_string().contains("fw upgrade"));
}

#[test]
fn no_downgrade_or_reinstall() {
    for tag in [
        "fw-v0.0.1",
        concat!("fw-v", env!("CARGO_PKG_VERSION")),
        "desktop",
    ] {
        let result = update_with(false, Path::new(""), |_, _| {
            Ok(json!([release(tag)]).to_string().into_bytes())
        })
        .unwrap();
        assert!(!result.update_available && !result.installed);
        assert!(result.to_string().contains(if tag == "desktop" {
            "No stable"
        } else {
            "up to date"
        }));
    }
}

#[test]
fn verifies_before_replacement() {
    let dir = tempfile::tempdir().unwrap();
    let exe = dir.path().join("fw");
    fs::write(&exe, b"old").unwrap();
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        fs::set_permissions(&exe, fs::Permissions::from_mode(0o751)).unwrap();
    }
    let install = |r: &Value, data: &[u8]| {
        update_with(false, &exe, |url, limit| {
            if url.starts_with("https://api.github.com/") {
                return Ok(json!([r]).to_string().into_bytes());
            }
            assert_eq!(
                url,
                format!(
                    "https://github.com/frostwire/frostwire/releases/download/fw-v9.0.0/{}",
                    asset_name(OS, ARCH).unwrap()
                )
            );
            assert_eq!(limit, 3);
            Ok(data.to_vec())
        })
    };
    let good = release("fw-v9.0.0");
    let asset = &good["assets"][0];
    for assets in [
        json!([]),
        json!([asset, asset]),
        json!([{"name":"other","size":3}]),
    ] {
        let mut bad = good.clone();
        bad["assets"] = assets;
        assert!(install(&bad, b"abc").is_err());
    }
    for (field, value) in [
        ("digest", Value::Null),
        ("size", json!(0)),
        ("size", json!(200_000_000)),
    ] {
        let mut bad = good.clone();
        bad["assets"][0][field] = value;
        assert!(install(&bad, b"abc").is_err());
    }
    assert!(install(&good, b"abd").is_err());
    assert!(install(&good, b"ab").is_err());
    assert!(update_with(false, &exe, |_, _| Ok(vec![0])).is_err());
    assert_eq!(fs::read(&exe).unwrap(), b"old");
    let report = install(&good, b"abc").unwrap();
    assert!(report.installed && report.to_string().contains("Installed"));
    assert_eq!(fs::read(&exe).unwrap(), b"abc");
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        assert_eq!(exe.metadata().unwrap().permissions().mode() & 0o777, 0o751);
    }
}

#[test]
fn only_explicit_commands_contact_the_release_api() {
    use std::{
        io::{BufRead, BufReader, Write},
        net::TcpListener,
        time::Duration,
    };
    let dir = tempfile::tempdir().unwrap();
    let proxy = TcpListener::bind("127.0.0.1:0").unwrap();
    let address = format!("http://{}", proxy.local_addr().unwrap());
    let fw = |args: &[&str]| {
        let mut cmd = assert_cmd::Command::cargo_bin("fw").unwrap();
        cmd.arg("--home")
            .arg(dir.path())
            .arg("--json")
            .args(args)
            .env("ALL_PROXY", &address)
            .env_remove("NO_PROXY")
            .env_remove("no_proxy")
            .timeout(Duration::from_secs(10));
        cmd
    };
    proxy.set_nonblocking(true).unwrap();
    for args in [
        &["version"][..],
        &["status"],
        &["skill"],
        &["licenses"],
        &["schema", "upgrade"],
    ] {
        fw(args).assert().success().stderr("");
        assert_eq!(
            proxy.accept().unwrap_err().kind(),
            std::io::ErrorKind::WouldBlock
        );
    }
    for args in [&["upgrade", "--check"][..], &["update"]] {
        let listener = proxy.try_clone().unwrap();
        let server = std::thread::spawn(move || {
            for _ in 0..500 {
                if let Ok((mut stream, _)) = listener.accept() {
                    // On macOS it inherits the listener's non-blocking mode.
                    stream.set_nonblocking(false).unwrap();
                    stream
                        .set_read_timeout(Some(Duration::from_secs(3)))
                        .unwrap();
                    let mut line = String::new();
                    BufReader::new(&stream).read_line(&mut line).unwrap();
                    stream
                        .write_all(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n")
                        .unwrap();
                    return line;
                }
                std::thread::sleep(Duration::from_millis(10));
            }
            panic!("no update request");
        });
        let output = fw(args).assert().code(6).stderr("");
        let report: Value = serde_json::from_slice(&output.get_output().stdout).unwrap();
        assert_eq!(report["command"], "update");
        assert_eq!(report["error"]["code"], "network");
        assert!(
            server
                .join()
                .unwrap()
                .starts_with("CONNECT api.github.com:443 ")
        );
    }
}

#[test]
fn incomplete_listing_and_unwritable_destination_never_install() {
    let dir = tempfile::tempdir().unwrap();
    let missing = dir.path().join("absent/fw");
    let full = serde_json::to_vec(&vec![release("fw-v9.0.0"); 100]).unwrap();
    let mut calls = 0;
    assert!(
        update_with(false, &missing, |url, _| {
            assert!(url.starts_with("https://api.github.com/"));
            calls += 1;
            Ok(full.clone())
        })
        .is_err()
    );
    assert_eq!(calls, 10);
    let result = update_with(false, &missing, |url, _| {
        Ok(if url.starts_with("https://api.github.com/") {
            json!([release("fw-v9.0.0")]).to_string().into_bytes()
        } else {
            b"abc".to_vec()
        })
    });
    assert!(result.unwrap_err().to_string().contains("replace fw"));
    assert!(!missing.exists());
}

const DAY: u64 = 24 * 3600;

fn listing(tag: &str) -> Vec<u8> {
    json!([release(tag)]).to_string().into_bytes()
}

#[test]
fn a_background_check_runs_once_a_day_and_never_downloads() {
    let home = common::TestHome::new();
    let home = frostwire::paths::Home::at(home.path());
    let mut calls = 0;
    let mut ask = |now| {
        refresh_with(&home, now, |url, _| {
            assert!(url.starts_with("https://api.github.com/"), "{url}");
            calls += 1;
            Ok(listing("fw-v9.0.0"))
        })
    };
    assert!(ask(1_000_000));
    assert!(!ask(1_000_000 + DAY - 1), "not due yet");
    assert!(ask(1_000_000 + DAY));
    assert!(ask(500), "a clock set back does not stop the checks");
    assert_eq!(calls, 3);
    assert_eq!(known(&home).unwrap().latest, "9.0.0");
}

#[test]
fn a_failed_check_is_tried_again_an_hour_later_and_keeps_what_it_knew() {
    let home = common::TestHome::new();
    let home = frostwire::paths::Home::at(home.path());
    assert!(refresh_with(&home, 0, |_, _| Ok(listing("fw-v9.0.0"))));
    let fail = |_: &str, _: u64| Err(frostwire::error::FwError::invalid("offline"));
    assert!(refresh_with(&home, DAY, fail));
    assert!(!refresh_with(&home, DAY + 3599, fail));
    assert!(refresh_with(&home, DAY + 3600, fail));
    assert_eq!(known(&home).unwrap().latest, "9.0.0");
}

#[test]
fn no_check_when_turned_off_and_nothing_is_said() {
    let home = common::TestHome::new();
    let at = frostwire::paths::Home::at(home.path());
    assert!(refresh_with(&at, 0, |_, _| Ok(listing("fw-v9.0.0"))));
    home.ok(&["settings", "set", "update_check", "off"]);
    assert!(!refresh_with(&at, 9 * DAY, |_, _| panic!("asked GitHub")));
    assert!(known(&at).is_none());
    assert!(remind(&at, 9 * DAY).is_none());
    assert!(home.ok(&["status"]).get("update").is_none());
}

#[test]
fn a_person_is_reminded_once_a_day() {
    let home = common::TestHome::new();
    let home = frostwire::paths::Home::at(home.path());
    assert!(remind(&home, 0).is_none(), "nothing known yet");
    assert!(refresh_with(&home, 0, |_, _| Ok(listing("fw-v9.0.0"))));
    let text = remind(&home, 10).unwrap().to_string();
    for part in [
        "9.0.0",
        env!("CARGO_PKG_VERSION"),
        "fw upgrade",
        "fw stop",
        "/releases/tag/fw-v9.0.0",
    ] {
        assert!(text.contains(part), "{part}: {text}");
    }
    assert!(remind(&home, 10 + DAY - 1).is_none());
    assert!(refresh_with(&home, DAY, |_, _| Ok(listing("fw-v9.0.0"))));
    assert!(
        remind(&home, DAY + 1).is_none(),
        "a check does not repeat it"
    );
    assert!(remind(&home, 10 + DAY).is_some());
}

#[test]
fn the_running_or_an_older_version_is_not_an_update() {
    for tag in [concat!("fw-v", env!("CARGO_PKG_VERSION")), "fw-v0.0.1"] {
        let home = common::TestHome::new();
        let home = frostwire::paths::Home::at(home.path());
        assert!(refresh_with(&home, 0, |_, _| Ok(listing(tag))));
        assert!(known(&home).is_none(), "{tag}");
    }
}

#[test]
fn cargo_installs_are_told_to_use_cargo() {
    let dir = tempfile::tempdir().unwrap();
    std::fs::create_dir(dir.path().join("bin")).unwrap();
    let exe = dir.path().join("bin").join("fw");
    assert_eq!(how_to_update(&exe), "fw upgrade");
    std::fs::write(dir.path().join(".crates.toml"), "").unwrap();
    assert_eq!(how_to_update(&exe), "cargo install frostwire --locked");
}

#[test]
fn status_tells_people_and_agents_about_an_update() {
    let home = common::TestHome::new();
    assert!(home.ok(&["status"]).get("update").is_none());
    let at = frostwire::paths::Home::at(home.path());
    assert!(refresh_with(&at, 0, |_, _| Ok(listing("fw-v9.0.0"))));
    let update = &home.ok(&["status"])["update"];
    assert_eq!(update["latest"], "9.0.0");
    assert_eq!(update["current"], env!("CARGO_PKG_VERSION"));
    assert_eq!(update["command"], "fw upgrade");
    let out = home.fw(&["status"]).output().unwrap();
    let text = String::from_utf8(out.stdout).unwrap();
    assert!(
        text.contains("fw 9.0.0 is out") && text.contains("fw upgrade"),
        "{text}"
    );
    // A file that was damaged says nothing and breaks nothing.
    std::fs::write(
        home.path().join("update.json"),
        "{\"latest\":\"\\u001b[31m\"}",
    )
    .unwrap();
    assert!(home.ok(&["status"]).get("update").is_none());
}

#[test]
fn a_cached_upgrade_never_appends_to_redirected_commands() {
    let home = common::TestHome::new();
    let at = frostwire::paths::Home::at(home.path());
    assert!(refresh_with(&at, 0, |_, _| Ok(listing("fw-v9.0.0"))));
    for args in [
        &["help"][..],
        &["--version"],
        &["version"],
        &["--json", "version"],
    ] {
        let out = home.fw(args).output().unwrap();
        assert!(out.status.success() && out.stderr.is_empty());
        assert!(!String::from_utf8_lossy(&out.stdout).contains("9.0.0 is out"));
    }
}

#[cfg(unix)]
fn terminal(home: &common::TestHome, answers: &str, args: &[&str]) -> String {
    let out = assert_cmd::Command::new("python3")
        .args([
            "-c",
            include_str!("common/terminal.py"),
            answers,
            env!("CARGO_BIN_EXE_fw"),
        ])
        .args(args)
        .env("FW_HOME", home.path())
        .env_remove("FW_JSON")
        .env_remove("NO_COLOR")
        .timeout(std::time::Duration::from_secs(30))
        .output()
        .unwrap();
    assert!(out.status.success(), "{out:?}");
    String::from_utf8_lossy(&out.stdout).replace('\r', "")
}

#[cfg(unix)]
#[test]
fn interactive_choices_and_download_preview_agree_with_the_transfer() {
    let fresh = common::TestHome::bare();
    let welcome = terminal(&fresh, "2\nn\ns\n", &[]);
    assert!(
        welcome.contains("Your choices") && welcome.contains("Ratio 1.0 or 24 hours"),
        "{welcome}"
    );
    let settings =
        frostwire::settings::Settings::load(&frostwire::paths::Home::at(fresh.path())).unwrap();
    assert_eq!(settings.seed_ratio_limit.milli(), 1000);
    assert_eq!(settings.icebridge.share_seeding, Some(false));

    let home = common::TestHome::new();
    home.start();
    let id = "a".repeat(40);
    let text = terminal(
        &home,
        "",
        &[
            "download",
            &id,
            "--paused",
            "--seed-ratio",
            "2",
            "--seed-time",
            "6h",
            "--seed-bytes",
            "5G",
            "--no-publish",
        ],
    );
    for part in [
        "For a new download: ratio 2",
        "automatic listings off",
        "Pieces may upload",
        "Seeding:",
    ] {
        assert!(text.contains(part), "{part}: {text}");
    }
    let report = home.ok(&["show", &id]);
    assert_eq!(report["sharing"]["byte_limit"], 5_u64 << 30);
    assert_eq!(report["sharing"]["time_limit_seconds"], 21600);
    assert_eq!(report["sharing"]["automatic_listing"], false);
}

#[cfg(unix)]
#[test]
fn interactive_help_and_commands_repeat_the_cached_upgrade_on_a_terminal() {
    let home = common::TestHome::new();
    let at = frostwire::paths::Home::at(home.path());
    assert!(refresh_with(&at, frostwire::logs::now_secs(), |_, _| Ok(
        listing("fw-v9.0.0")
    )));
    let run = |args: &[&str]| terminal(&home, "", args);
    let path = home.path().to_str().unwrap();
    assert!(
        run(&["--home", path, "--color", "never", "help"])
            .trim_end()
            .ends_with("fw upgrade")
    );
    assert!(run(&[&format!("--home={path}"), "help"]).contains("9.0.0 is out"));
    for args in [
        &["help"][..],
        &["--help"],
        &["download", "--help"],
        &["--version"],
        &["version"],
        &["status"],
    ] {
        let text = run(args);
        assert_eq!(text.matches("9.0.0 is out").count(), 1, "{args:?} {text}");
        let footer = text.split("9.0.0 is out").last().unwrap();
        assert!(
            footer.contains("\x1b[") && footer.trim_end().ends_with("fw upgrade\x1b[0m"),
            "{footer}"
        );
    }
    assert!(
        run(&["--color=never", "help"])
            .trim_end()
            .ends_with("fw upgrade")
    );
    assert!(!run(&["--json", "version"]).contains("9.0.0 is out"));
    home.ok(&["settings", "set", "update_check", "off"]);
    assert!(!run(&["help"]).contains("9.0.0 is out"));
}

#[cfg(unix)]
#[test]
fn terminal_download_stops_at_completion_and_keeps_the_file_after_restart() {
    let home = common::TestHome::new();
    let folder = home.path().join("downloads");
    std::fs::create_dir_all(&folder).unwrap();
    let file = folder.join("installer.iso");
    std::fs::write(&file, b"local installer fixture").unwrap();
    let report = home.ok(&[
        "create-torrent",
        file.to_str().unwrap(),
        "--no-default-trackers",
    ]);
    let torrent = report["created"]["torrent_file"].as_str().unwrap();
    let id = report["created"]["info"]["id"].as_str().unwrap();
    home.start();
    let output = terminal(
        &home,
        "",
        &[
            "download",
            torrent,
            "--wait",
            "--timeout",
            "15",
            "--no-seed",
            "--no-publish",
        ],
    );
    assert!(
        output.contains("off (stops once complete)") && output.contains("automatic listings off"),
        "{output}"
    );
    assert!(common::wait_until(
        std::time::Duration::from_secs(10),
        || home.ok(&["show", id])["stop_reason"] == "no_seed"
    ));
    home.ok(&["stop"]);
    home.start();
    let state = home.ok(&["show", id]);
    assert_eq!(state["state"], "paused");
    assert_eq!(state["stop_reason"], "no_seed");
    assert_eq!(state["sharing"]["automatic_listing"], false);
    assert_eq!(std::fs::read(file).unwrap(), b"local installer fixture");
    assert!(terminal(&home, "", &["seeds", "--stopped"]).contains("installer.iso"));
    assert!(!terminal(&home, "", &["seeds", "--active"]).contains("installer.iso"));
}
