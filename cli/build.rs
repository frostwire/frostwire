// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Record resolved component versions, including IceBridge's transitive DHT.
//! Only the version strings go into fw. Running it never needs Cargo or a checkout.

fn main() {
    println!("cargo::rerun-if-changed=Cargo.lock");
    println!("cargo::rerun-if-changed=Cargo.toml");
    // Release, install and fuzz builds are locked. A nested cargo tree here
    // would also resolve dev-dependencies missing from a clean fuzz runner.
    let packages = include_str!("Cargo.lock");
    for (name, key) in [
        ("frostwire-rlibtorrent", "FW_RLIBTORRENT_VERSION"),
        ("frostwire-dht", "FW_DHT_VERSION"),
        ("icebridge-rs", "FW_ICEBRIDGE_VERSION"),
        ("frostwire-i2p", "FW_I2P_VERSION"),
    ] {
        let header = format!("name = \"{name}\"");
        let mut versions = packages.split("[[package]]").filter_map(|record| {
            let mut lines = record.trim().lines();
            if lines.next()? != header {
                return None;
            }
            lines
                .next()?
                .strip_prefix("version = \"")?
                .strip_suffix('"')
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
