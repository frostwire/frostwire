// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Exercise the native resume reader and metadata access used during engine startup.
#![no_main]

use libfuzzer_sys::fuzz_target;
use rlibtorrent::AddTorrentParams;

fuzz_target!(|data: &[u8]| {
    if let Some(clean) = frostwire::i2p_tracker::saved_without(data) {
        assert_eq!(
            frostwire::i2p_tracker::saved_without(&clean).as_ref(),
            Some(&clean)
        );
    }
    if let Ok(params) = AddTorrentParams::from_resume_data(data) {
        let _ = params.info_hash();
        if let Some(info) = params.torrent_info() {
            let _ = info.info_hash();
        }
    }
});
