// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! What `fw download` and `--peer` accept: classification and peer parsing never panic.
#![no_main]

use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let Ok(text) = std::str::from_utf8(data) else {
        return;
    };
    let _ = frostwire::input::parse_peer(text);
    // Only texts that cannot name a file: classify looks at the file system.
    if text.starts_with("magnet:") || text.starts_with("http") || text.len() == 40 || text.len() == 64 {
        let _ = frostwire::input::classify(text);
    }
    let _ = frostwire::units::parse_size(text);
});
