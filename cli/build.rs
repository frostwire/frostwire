// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Record resolved component versions, including IceBridge's transitive DHT.
//! Only the version strings go into fw. Running it never needs Cargo or a checkout.
use std::{env, process::Command};

fn main() {
    println!("cargo::rerun-if-changed=Cargo.lock");
    println!("cargo::rerun-if-changed=Cargo.toml");
    let tree = Command::new(env::var_os("CARGO").expect("Cargo executable"))
        .args([
            "tree", "--frozen", "--edges", "normal", "--prefix", "none", "--format", "{p}",
            "--target",
        ])
        .arg(env::var_os("TARGET").expect("target triple"))
        .output()
        .expect("read resolved fw dependencies");
    assert!(
        tree.status.success(),
        "cargo tree: {}",
        String::from_utf8_lossy(&tree.stderr)
    );
    let packages = String::from_utf8(tree.stdout).expect("Cargo package names and versions");
    for (name, key) in [
        ("frostwire-rlibtorrent", "FW_RLIBTORRENT_VERSION"),
        ("frostwire-dht", "FW_DHT_VERSION"),
        ("icebridge-rs", "FW_ICEBRIDGE_VERSION"),
        ("frostwire-i2p", "FW_I2P_VERSION"),
    ] {
        let mut versions = packages.lines().filter_map(|line| {
            let mut fields = line.split_whitespace();
            if fields.next()? != name {
                return None;
            }
            fields.next()?.strip_prefix('v')
        });
        let version = versions
            .next()
            .unwrap_or_else(|| panic!("missing {name} in fw dependencies"));
        assert!(
            versions.all(|v| v == version),
            "multiple versions of {name} in fw dependencies"
        );
        println!("cargo::rustc-env={key}={version}");
    }
}
