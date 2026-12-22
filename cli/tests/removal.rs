// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Listing transfers while one is being removed.

use frostwire::engine::Engine;
use frostwire::files::Selection;
use frostwire::paths::Home;
use frostwire::protocol::AddSource;
use frostwire::settings::Settings;
use frostwire::transfer::TransferState;
use std::sync::atomic::{AtomicBool, Ordering};

/// libtorrent clears a torrent's paused flag as the first step of removing it, so a listing that
/// lands between that step and the end of the removal saw a paused transfer running, and
/// `fw watch` printed a change of state that never happened.
#[test]
fn a_paused_transfer_never_looks_running_while_it_is_removed() {
    let dir = tempfile::tempdir().unwrap();
    let home = Home::at(dir.path());
    home.ensure().unwrap();
    let mut quiet = Settings {
        dht: false,
        lsd: false,
        upnp: false,
        natpmp: false,
        ..Default::default()
    };
    quiet.i2p.enabled = false;
    quiet.save(&home).unwrap();
    let engine = Engine::start(home).unwrap();
    let done = AtomicBool::new(false);
    std::thread::scope(|scope| {
        let listers: Vec<_> = (0..3)
            .map(|_| {
                scope.spawn(|| {
                    let mut wrong = Vec::new();
                    while !done.load(Ordering::Relaxed) {
                        wrong.extend(
                            engine
                                .list()
                                .expect("a removal must not fail a listing")
                                .into_iter()
                                .map(|t| t.state)
                                .filter(|s| *s != TransferState::Paused),
                        );
                    }
                    wrong
                })
            })
            .collect();
        for i in 1..=300 {
            let source = AddSource::Magnet(format!("magnet:?xt=urn:btih:{i:040x}"));
            let id = engine
                .add(&source, None, &[], true, &Selection::default())
                .unwrap()
                .transfer
                .id;
            engine.remove(&id, false, false).unwrap();
        }
        done.store(true, Ordering::Relaxed);
        for lister in listers {
            assert_eq!(lister.join().unwrap(), []);
        }
    });
}
