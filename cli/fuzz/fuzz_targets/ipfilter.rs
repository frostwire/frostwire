// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Block lists come from the internet: any bytes give ranges that are sound, or an error.
#![no_main]

use frostwire::ipfilter::{MAX_DESCRIPTION_CHARS, parse_line, parse_list};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let Ok(parsed) = parse_list(data) else { return };
    for r in &parsed.ranges {
        assert_eq!(r.first.is_ipv4(), r.last.is_ipv4());
        assert!(r.first <= r.last);
        assert!(r.contains(r.first) && r.contains(r.last));
        assert!(r.description.chars().count() <= MAX_DESCRIPTION_CHARS);
        assert!(!r.description.chars().any(char::is_control));
        // What fw keeps reads back the same.
        assert_eq!(parse_line(&r.to_line()).as_ref(), Some(r));
    }
});
