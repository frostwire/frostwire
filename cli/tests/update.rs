// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Offline updater tests. All replacements target disposable files.
use clap::Parser;
use frostwire::{
    app::command_name,
    cli::{Cli, Command},
    update::{asset_name, update_with},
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
    assert!(result.to_string().contains("fw update"));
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
