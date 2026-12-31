// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Search engine replies are untrusted (JSON, RSS or HTML): every engine's parser handles any
//! body.
#![no_main]

use frostwire::search::{Engine, MAX_NAME_CHARS, ResultKind, rank};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let mut all = Vec::new();
    for e in Engine::ALL {
        for r in e.parse(&text) {
            assert!(r.name.chars().count() <= MAX_NAME_CHARS);
            assert!(!r.name.chars().any(char::is_control));
            match r.kind {
                ResultKind::Torrent => {
                    assert_eq!(r.info_hash.len(), 40);
                    assert!(
                        r.info_hash
                            .bytes()
                            .all(|b| matches!(b, b'0'..=b'9' | b'a'..=b'f'))
                    );
                    assert!(r.magnet.contains(&r.info_hash));
                    // Pages a result points to are the real site's, whatever the body said.
                    assert!(
                        r.details_url
                            .as_deref()
                            .is_none_or(|u| u.starts_with("https://"))
                    );
                }
                ResultKind::Video => {
                    let url = r.url.as_deref().unwrap();
                    assert!(url.starts_with("https://www.youtube.com/watch?v="));
                    assert_eq!(url.len(), "https://www.youtube.com/watch?v=".len() + 11);
                    assert!(r.magnet.is_empty() && r.info_hash.is_empty());
                }
            }
            all.push(r);
        }
    }
    let query: String = text.chars().take(MAX_NAME_CHARS).collect();
    let ranked = rank(&query, all, 20);
    assert!(ranked.len() <= 40);
});
