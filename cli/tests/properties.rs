// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Property tests: round trips and "never panics on any input".

use frostwire::magnet::{Magnet, parse_info_hash, percent_decode, percent_encode};
use proptest::prelude::*;

fn hex40() -> impl Strategy<Value = String> {
    proptest::collection::vec(any::<u8>(), 20).prop_map(|b| frostwire::magnet::hex(&b))
}

proptest! {
    #[test]
    fn terminal_output_is_safe_at_any_write_boundary(bytes in proptest::collection::vec(any::<u8>(), 0..256), size in 1..32usize) {
        use std::io::Write;
        let mut out = Vec::new();
        let mut terminal = frostwire::output::Terminal::new(&mut out);
        for chunk in bytes.chunks(size) {
            terminal.write_all(chunk).unwrap();
        }
        terminal.flush().unwrap();
        let text = String::from_utf8(out).unwrap();
        for (i, _) in text.char_indices().filter(|(_,c)| c.is_control()) {
            let allowed = ["\n", "\r", "\t", "\x1b[2K", "\x1b[0m", "\x1b[1m", "\x1b[2m", "\x1b[31m", "\x1b[32m", "\x1b[33m", "\x1b[36m"];
            prop_assert!(allowed.iter().any(|code| text[i..].starts_with(code)));
        }
    }

    #[test]
    fn magnets_round_trip(hash in hex40(), name in "\\PC{0,40}", trackers in proptest::collection::vec("[a-z]{1,8}://[a-z.]{1,12}:[0-9]{1,5}", 0..4)) {
        let m = Magnet {
            info_hash_v1: Some(hash),
            name: (!name.is_empty()).then_some(name),
            trackers: { let mut t = trackers; t.dedup(); t.sort(); t.dedup(); t },
            ..Magnet::default()
        };
        prop_assert_eq!(Magnet::parse(&m.to_uri()).unwrap(), m);
    }

    #[test]
    fn percent_coding_round_trips(s in "\\PC{0,64}") {
        prop_assert_eq!(percent_decode(&percent_encode(&s)), s);
    }

    #[test]
    fn parsers_never_panic(s in "\\PC{0,200}") {
        let _ = Magnet::parse(&s);
        let _ = Magnet::parse(&format!("magnet:?{s}"));
        let _ = parse_info_hash(&s);
        let _ = frostwire::input::classify(&s);
        let _ = frostwire::input::parse_peer(&s);
        let _ = frostwire::units::parse_size(&s);
        let _ = frostwire::units::parse_bool(&s);
        let _ = frostwire::vpn::pia_kill_switch_route(&s);
        let _ = frostwire::vpn::default_route_interfaces(&s);
        let _ = frostwire::i2p::parse_hello_reply(&s);
        let _ = frostwire::video::saved_file_from_log(&s);
        for e in frostwire::search::Engine::ALL {
            let _ = e.parse(&s);
        }
    }

    #[test]
    fn sizes_round_trip_through_the_suffixes(n in 0u64..1_000_000) {
        prop_assert_eq!(frostwire::units::parse_size(&n.to_string()).unwrap(), n);
        prop_assert_eq!(frostwire::units::parse_size(&format!("{n}K")).unwrap(), n * 1024);
    }

    #[test]
    fn transfer_ids_resolve_to_themselves(ids in proptest::collection::hash_set(hex40(), 1..8)) {
        let ids: Vec<String> = ids.into_iter().collect();
        for id in &ids {
            prop_assert_eq!(
                frostwire::transfer::resolve_id(id, ids.iter().map(String::as_str)),
                frostwire::transfer::IdMatch::One(id.clone())
            );
        }
    }
}
