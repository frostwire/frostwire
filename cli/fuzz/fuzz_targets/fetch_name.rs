// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw get` names files from URLs and Content-Disposition headers servers send: whatever
//! they say, the name stays one safe component inside the folder.
#![no_main]

use frostwire::fetch::{MAX_NAME_CHARS, file_name};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let (url, header) = text.split_once('\n').unwrap_or((&text, ""));
    for name in [file_name(url, None), file_name(url, Some(header))] {
        assert!(!name.is_empty());
        assert!(name.chars().count() <= MAX_NAME_CHARS);
        assert!(!name.starts_with('.'), "{name:?}");
        assert!(!name.ends_with(['.', ' ']), "{name:?}");
        assert!(!name.chars().any(|c| c.is_control() || "/\\<>:\"|?*".contains(c)), "{name:?}");
    }
});
