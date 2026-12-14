// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! File paths come from untrusted torrents and patterns from people: the glob matcher and
//! target resolution must handle any of them, quickly.
#![no_main]

use frostwire::files::{glob_match, resolve_targets, select};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let mut parts = text.splitn(2, '\n');
    let pattern = parts.next().unwrap_or_default().to_string();
    let paths: Vec<&str> = parts.next().unwrap_or_default().split('\n').collect();
    for p in &paths {
        let _ = glob_match(&pattern, p);
    }
    let priorities = select(std::slice::from_ref(&pattern), &paths);
    assert_eq!(priorities.len(), paths.len());
    let usable = vec![true; paths.len()];
    if let Ok(chosen) = resolve_targets(std::slice::from_ref(&pattern), &paths, &usable) {
        assert!(chosen.iter().all(|&i| i < paths.len()));
        assert!(chosen.windows(2).all(|w| w[0] < w[1]));
    }
});
