// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! JSON Schemas of every command's `--json` output (`fw schema`).
//!
//! The schemas are generated from the Rust types the commands serialize, so they cannot drift
//! from the output. They are also committed under `schemas/` and a test fails when the
//! generated ones differ (`make schemas` rewrites them): a change to the JSON interface is
//! always a visible diff.
//!
//! ```
//! let all = frostwire::schema::schemas();
//! assert!(all.contains_key("transfers"));
//! assert!(all.contains_key("error"));
//! assert_eq!(all["transfers"]["title"], "fw transfers --json");
//! assert_eq!(all["error"]["title"], "fw --json (failure)");
//! ```

use crate::app::{
    CreateReport, DownloadReport, I2pReport, MagnetReport, PathReport, SettingValue,
    SettingsChange, SettingsList, StartReport, StatusReport, StopReport, TransfersReport,
    VersionReport,
};
use crate::create::TorrentSummary;
use crate::engine::RemoveResult;
use crate::files::FilesReport;
use crate::icebridge::IdentitySummary;
use crate::output::{Envelope, Failure};
use crate::search::SearchReport;
use crate::transfer::Transfer;
use crate::video::{VideoDownload, VideoInfo};
use crate::vpn::VpnReport;
use crate::watch::{WatchEvent, WatchReport};
use std::collections::BTreeMap;

fn of<T: schemars::JsonSchema>() -> serde_json::Value {
    serde_json::to_value(schemars::schema_for!(T)).unwrap_or(serde_json::Value::Null)
}

/// Every command's envelope schema by command name, plus `error` (the failure envelope).
#[must_use]
pub fn schemas() -> BTreeMap<String, serde_json::Value> {
    let entries: Vec<(&str, serde_json::Value)> = vec![
        ("error", of::<Failure>()),
        ("start", of::<Envelope<StartReport>>()),
        ("stop", of::<Envelope<StopReport>>()),
        ("status", of::<Envelope<StatusReport>>()),
        ("preserve", of::<Envelope<DownloadReport>>()),
        (
            "budget",
            of::<Envelope<crate::engine::accounting::Report>>(),
        ),
        ("stats", of::<Envelope<crate::engine::accounting::Report>>()),
        ("seeds", of::<Envelope<TransfersReport>>()),
        ("download", of::<Envelope<DownloadReport>>()),
        ("transfers", of::<Envelope<TransfersReport>>()),
        ("show", of::<Envelope<Transfer>>()),
        ("pause", of::<Envelope<Transfer>>()),
        ("resume", of::<Envelope<Transfer>>()),
        ("rmtransfer", of::<Envelope<RemoveResult>>()),
        ("move", of::<Envelope<crate::engine::MoveResult>>()),
        ("network", of::<Envelope<crate::transfer::Transfer>>()),
        ("pause-all", of::<Envelope<TransfersReport>>()),
        ("logs", of::<Envelope<crate::logs::LogsReport>>()),
        (
            "library.list",
            of::<Envelope<crate::library::LibraryReport>>(),
        ),
        (
            "library.search",
            of::<Envelope<crate::library::LibraryReport>>(),
        ),
        ("library.open", of::<Envelope<crate::library::Opened>>()),
        ("library.delete", of::<Envelope<crate::library::Deleted>>()),
        (
            "ipfilter.list",
            of::<Envelope<crate::ipfilter::IpFilterReport>>(),
        ),
        (
            "ipfilter.add",
            of::<Envelope<crate::ipfilter::IpFilterReport>>(),
        ),
        (
            "ipfilter.import",
            of::<Envelope<crate::ipfilter::IpFilterReport>>(),
        ),
        (
            "ipfilter.clear",
            of::<Envelope<crate::ipfilter::IpFilterReport>>(),
        ),
        ("ipfilter.check", of::<Envelope<crate::ipfilter::IpCheck>>()),
        ("resume-all", of::<Envelope<TransfersReport>>()),
        ("recheck", of::<Envelope<crate::transfer::Transfer>>()),
        ("announce", of::<Envelope<crate::transfer::Transfer>>()),
        ("peers", of::<Envelope<crate::peers::PeersReport>>()),
        ("get", of::<Envelope<crate::fetch::FetchReport>>()),
        ("trackers", of::<Envelope<crate::peers::TrackersReport>>()),
        ("limit", of::<Envelope<crate::transfer::Transfer>>()),
        ("files", of::<Envelope<FilesReport>>()),
        ("priority", of::<Envelope<FilesReport>>()),
        ("sequential", of::<Envelope<FilesReport>>()),
        ("watch", of::<Envelope<WatchReport>>()),
        ("watch.event", of::<Envelope<WatchEvent>>()),
        ("search", of::<Envelope<SearchReport>>()),
        ("video", of::<Envelope<VideoDownload>>()),
        ("video.info", of::<Envelope<VideoInfo>>()),
        ("create-torrent", of::<Envelope<CreateReport>>()),
        ("torrent-info", of::<Envelope<TorrentSummary>>()),
        ("magnet.parse", of::<Envelope<MagnetReport>>()),
        ("magnet.make", of::<Envelope<MagnetReport>>()),
        ("magnet.of", of::<Envelope<MagnetReport>>()),
        ("settings.list", of::<Envelope<SettingsList>>()),
        ("settings.get", of::<Envelope<SettingValue>>()),
        ("settings.set", of::<Envelope<SettingsChange>>()),
        ("settings.reset", of::<Envelope<SettingsChange>>()),
        ("settings.path", of::<Envelope<PathReport>>()),
        ("vpn", of::<Envelope<VpnReport>>()),
        ("i2p.status", of::<Envelope<I2pReport>>()),
        ("i2p.start", of::<Envelope<I2pReport>>()),
        ("i2p.stop", of::<Envelope<I2pReport>>()),
        ("icebridge.start", of::<Envelope<crate::mesh::Report>>()),
        ("icebridge.stop", of::<Envelope<crate::mesh::Report>>()),
        ("icebridge.status", of::<Envelope<crate::mesh::Report>>()),
        ("icebridge.share", of::<Envelope<crate::mesh::Report>>()),
        ("icebridge.unshare", of::<Envelope<crate::mesh::Report>>()),
        ("icebridge.identity", of::<Envelope<IdentitySummary>>()),
        (
            "licenses",
            of::<Envelope<crate::licenses::LicensesReport>>(),
        ),
        ("skill", of::<Envelope<crate::skill::SkillReport>>()),
        ("update", of::<Envelope<crate::update::UpdateReport>>()),
        ("version", of::<Envelope<VersionReport>>()),
    ];
    titled(entries)
}

fn titled(entries: Vec<(&str, serde_json::Value)>) -> BTreeMap<String, serde_json::Value> {
    entries
        .into_iter()
        .map(|(name, mut schema)| {
            let title = if name == "error" {
                "fw --json (failure)".to_string()
            } else {
                format!("fw {} --json", name.replace('.', " "))
            };
            if let Some(map) = schema.as_object_mut() {
                map.insert("title".into(), serde_json::Value::String(title));
            }
            (name.to_string(), schema)
        })
        .collect()
}
