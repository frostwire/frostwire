// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Search engine replies are untrusted JSON: every engine's parser handles any body.
#![no_main]

use frostwire::search::{Engine, merge};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let mut all = Vec::new();
    for e in Engine::ALL {
        for r in e.parse(&text) {
            assert!(r.name.chars().count() <= 150);
            assert_eq!(r.info_hash.len(), 40);
            all.push(r);
        }
    }
    let _ = merge(all, 20);
});
