// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Transfer states and ids.

use frostwire::transfer::{IdMatch, Transfer, TransferState, derive_state, eta, resolve_id};
use rlibtorrent::TorrentState;

#[test]
fn every_libtorrent_state_maps_to_a_transfer_state() {
    let cases = [
        (TorrentState::CheckingFiles, TransferState::Checking),
        (TorrentState::CheckingResumeData, TransferState::Checking),
        (TorrentState::DownloadingMetadata, TransferState::Metadata),
        (TorrentState::Downloading, TransferState::Downloading),
        (TorrentState::Finished, TransferState::Finished),
        (TorrentState::Seeding, TransferState::Seeding),
        (TorrentState::Unknown(99), TransferState::Unknown),
    ];
    for (lt, want) in cases {
        assert_eq!(derive_state(lt, false, true, ""), want);
    }
}

#[test]
fn labels_and_completion() {
    for s in [
        TransferState::Checking,
        TransferState::Metadata,
        TransferState::Downloading,
        TransferState::Finished,
        TransferState::Seeding,
        TransferState::Paused,
        TransferState::Queued,
        TransferState::Error,
        TransferState::Unknown,
    ] {
        let json = serde_json::to_string(&s).unwrap();
        assert_eq!(json, format!("\"{}\"", s.label()));
        assert_eq!(
            s.is_complete(),
            matches!(s, TransferState::Finished | TransferState::Seeding)
        );
    }
}

#[test]
fn eta_rounds_up() {
    assert_eq!(eta(10, 0, 3), Some(4));
    assert_eq!(eta(0, 0, 3), None);
}

#[test]
fn ids_match_by_whole_id_or_unique_prefix() {
    let ids = ["abcdef01", "abcdef02", "12345678"];
    assert_eq!(resolve_id("abc", ids.into_iter()), IdMatch::TooShort);
    assert_eq!(
        resolve_id("abcdef01", ids.into_iter()),
        IdMatch::One("abcdef01".into())
    );
    assert!(
        matches!(resolve_id("abcdef0", ids.into_iter()), IdMatch::Ambiguous(v) if v.len() == 2)
    );
    assert_eq!(
        resolve_id("1234", ids.into_iter()),
        IdMatch::One("12345678".into())
    );
    assert_eq!(
        resolve_id("ab", ["ab"].into_iter()),
        IdMatch::One("ab".into())
    );
    assert_eq!(resolve_id("9999", ids.into_iter()), IdMatch::None);
}

#[test]
fn a_transfer_serializes_without_an_empty_error() {
    let t = Transfer::example();
    let v = serde_json::to_value(&t).unwrap();
    assert!(v.get("error").is_none());
    let back: Transfer = serde_json::from_value(v).unwrap();
    assert_eq!(back, t);
    let short = Transfer {
        id: "ab".into(),
        ..Transfer::example()
    };
    assert_eq!(short.short_id(), "ab");
}
