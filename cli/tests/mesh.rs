// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2027, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Public IceBridge bootstrap diagnostics with offline DNS answers.

use frostwire::icebridge::bootstrap_hint;
use std::net::SocketAddr;

#[test]
fn only_benchmark_addresses_trigger_the_hint() {
    for (ip, expected) in [
        ("198.17.255.255", false),
        ("198.18.0.0", true),
        ("198.19.255.255", true),
        ("198.20.0.0", false),
        ("::ffff:198.19.1.2", true),
        ("2001:db8::1", false),
    ] {
        let answer = SocketAddr::new(ip.parse().unwrap(), 6881);
        assert_eq!(
            bootstrap_hint(Some(0), &[("router.bittorrent.com", answer)]).is_some(),
            expected,
            "{ip}"
        );
    }
}

#[test]
fn empty_bootstrap_names_the_affected_router_and_guide() {
    let answers = [
        ("router.bittorrent.com", "192.0.2.1:6881".parse().unwrap()),
        ("dht.libtorrent.org", "198.18.2.3:25401".parse().unwrap()),
    ];
    assert_eq!(
        bootstrap_hint(Some(0), &answers).as_deref(),
        Some(
            "DNS returned the placeholder address 198.18.2.3 for dht.libtorrent.org, which can prevent DHT discovery (see `fw skill`)."
        )
    );
    assert_eq!(bootstrap_hint(Some(1), &answers), None);
    assert_eq!(bootstrap_hint(None, &answers), None);
    assert_eq!(bootstrap_hint(Some(0), &[]), None);
}
