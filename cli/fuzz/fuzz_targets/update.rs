// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Arbitrary GitHub metadata must never trigger an install during checks.
#![no_main]
use libfuzzer_sys::fuzz_target;
fuzz_target!(|data: &[u8]| {
    if let Ok(report) = frostwire::update::update_with(true, std::path::Path::new(""), |url, _| {
        assert!(url.starts_with("https://api.github.com/"));
        Ok(data.to_vec())
    }) {
        assert!(!report.installed);
    }
});
