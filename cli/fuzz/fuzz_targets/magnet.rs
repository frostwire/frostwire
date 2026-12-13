// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Magnet links from anywhere: parse never panics, and what parses round-trips.
#![no_main]

use frostwire::magnet::{Magnet, percent_decode};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let Ok(text) = std::str::from_utf8(data) else {
        return;
    };
    let _ = percent_decode(text);
    let _ = frostwire::magnet::parse_info_hash(text);
    if let Ok(m) = Magnet::parse(text) {
        let again = Magnet::parse(&m.to_uri()).expect("a parsed magnet re-parses");
        assert_eq!(again.id(), m.id());
    }
});
