// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Exercise the native resume reader and metadata access used during engine startup.
#![no_main]

use libfuzzer_sys::fuzz_target;
use rlibtorrent::AddTorrentParams;

fuzz_target!(|data: &[u8]| {
    if let Ok(params) = AddTorrentParams::from_resume_data(data) {
        let _ = params.info_hash();
        if let Some(info) = params.torrent_info() {
            let _ = info.info_hash();
        }
    }
});
