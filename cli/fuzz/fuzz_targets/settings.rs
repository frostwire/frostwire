// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! `fw settings set <key> <value>` and settings.json: any value is accepted or refused cleanly.
#![no_main]

use frostwire::settings::{KEYS, Settings};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let Some((&first, rest)) = data.split_first() else {
        return;
    };
    let value = String::from_utf8_lossy(rest);
    let key = KEYS[usize::from(first) % KEYS.len()].name;
    let mut s = Settings::default();
    if s.set(key, &value).is_ok() {
        let _ = s.get(key).expect("a key that was set reads back");
    }
    let _ = serde_json::from_slice::<Settings>(rest);
    let _ = frostwire::units::parse_bool(&value);
    let _ = frostwire::settings::parse_budget(&value);
    let _ = serde_json::from_slice::<frostwire::engine::accounting::Ledger>(rest);
});
