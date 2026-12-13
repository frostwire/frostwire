// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The engine's command port reads JSON lines from local clients: requests and replies
//! deserialize or fail cleanly, and what deserializes re-serializes.
#![no_main]

use frostwire::protocol::{DaemonInfo, Envelope, Reply};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    if let Ok(e) = serde_json::from_slice::<Envelope>(data) {
        let text = serde_json::to_string(&e).expect("serializes");
        let back: Envelope = serde_json::from_str(&text).expect("round-trips");
        assert_eq!(back, e);
    }
    let _ = serde_json::from_slice::<Reply>(data).map(Reply::into_result);
    let _ = serde_json::from_slice::<DaemonInfo>(data);
});
