// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The IceBridge node lists the public torrents being seeded, once the person was told, and
//! nothing else they have. Every node here stays on loopback.

mod common;

use common::{TestHome, wait_until, write_payload};
use frostwire::icebridge::SHARING_NOTICE;
use icebridge::app::driver::{Client, ServiceApp};
use icebridge::app::service::{Event, LocalIndex, LocalTorrent, Service, ServiceConfig};
use icebridge::identity_file::IdentityFile;
use icebridge::registry::{PeerRecord, Role};
use icebridge::runtime::Handle;
use serde_json::{Value, json};
use std::time::{Duration, Instant};

const SOON: Duration = Duration::from_secs(30);

struct Nothing;
impl LocalIndex for Nothing {
    fn search(&self, _: &str, _: usize) -> Vec<LocalTorrent> {
        vec![]
    }
    fn list_all(&self) -> Vec<LocalTorrent> {
        vec![]
    }
    fn torrent_bytes(&self, _: &[u8; 20]) -> Option<Vec<u8>> {
        None
    }
}

fn identity(home: &TestHome) -> IdentityFile {
    IdentityFile::decode(&std::fs::read(home.path().join("identity.dat")).unwrap()).unwrap()
}

/// Another person's node, which browses what the first one lists.
struct Visitor {
    handle: Handle,
    client: Client<Nothing>,
}

impl Visitor {
    fn new() -> Self {
        let home = TestHome::new();
        home.mesh_key(3);
        let id = identity(&home);
        let service = Service::new(id.identity(), Nothing, ServiceConfig::default(), 7);
        let (app, client) = ServiceApp::new(service);
        let handle = icebridge::runtime::spawn(
            id.identity(),
            icebridge::node::Config::default(),
            "127.0.0.1:0".parse().unwrap(),
            app,
        )
        .unwrap();
        Visitor { handle, client }
    }

    fn address(&self) -> String {
        self.handle.local_addr().to_string()
    }

    /// The info hashes in the catalog of the node of `home`, `None` when it does not answer.
    fn browse(&self, home: &TestHome, port: u16) -> Option<Vec<String>> {
        let key = *identity(home).identity().public();
        let _ = self.handle.probe(([127, 0, 0, 1], port).into(), false);
        let _ = self.handle.register(PeerRecord::new(
            key,
            "127.0.0.1".into(),
            port,
            Role::Client,
            0,
            None,
        ));
        self.client.browse(&key, 2000);
        self.handle.poll();
        let end = Instant::now() + Duration::from_secs(2);
        while let Some(left) = end.checked_duration_since(Instant::now()) {
            for event in self.client.wait_events(left) {
                if let Event::Catalog { entries, .. } = event {
                    return Some(entries.iter().map(|e| e.info_hash_hex.clone()).collect());
                }
            }
        }
        None
    }
}

fn seed(home: &TestHome, folder: &std::path::Path, name: &str, more: &[&str]) -> String {
    let file = folder.join(name);
    write_payload(&file, 50_000, 5);
    let mut args = vec![
        "create-torrent",
        file.to_str().unwrap(),
        "--no-default-trackers",
        "--seed",
    ];
    args.extend_from_slice(more);
    let id = home.ok(&args)["created"]["info"]["id"]
        .as_str()
        .unwrap()
        .to_string();
    assert!(
        wait_until(SOON, || home.ok(&["show", &id])["state"] == "seeding"),
        "{name} never became a seed"
    );
    id
}

fn status(home: &TestHome) -> Value {
    home.ok(&["icebridge", "status"])
}

/// Waits until the node lists exactly `ids` because they are being seeded.
fn wait_listed(home: &TestHome, ids: &[&str]) {
    assert!(
        wait_until(SOON, || status(home)["seeding"] == json!(ids)),
        "expected {ids:?}: {}",
        status(home)
    );
}

fn legacy_home() -> TestHome {
    let home = TestHome::new();
    let path = frostwire::paths::Home::at(home.path());
    let mut s = frostwire::settings::Settings::load(&path).unwrap();
    s.icebridge.share_seeding = None;
    s.save(&path).unwrap();
    home
}

#[test]
fn public_seeds_are_listed_while_they_seed() {
    let visitor = Visitor::new();
    let home = legacy_home();
    home.start();
    home.mesh_key(1);
    let folder = tempfile::tempdir().unwrap();
    let public = seed(&home, folder.path(), "public.bin", &[]);
    let private = seed(&home, folder.path(), "a-private.bin", &["--private"]);
    let started = home.ok(&[
        "icebridge",
        "start",
        "--local",
        "--peer",
        &visitor.address(),
    ]);
    assert_eq!(started["notice"], SHARING_NOTICE);
    let port = u16::try_from(started["port"].as_u64().unwrap()).unwrap();
    wait_listed(&home, &[&public]);
    assert_eq!(status(&home)["shared"], json!([public]));
    assert!(
        wait_until(SOON, || visitor.browse(&home, port)
            == Some(vec![public.clone()])),
        "the catalog never showed the seed"
    );
    let (e, _) = home.err(&["icebridge", "unshare", &public]);
    assert!(
        e["hint"].as_str().unwrap().contains("share_seeding off"),
        "{e}"
    );

    home.ok(&["pause", &public]);
    wait_listed(&home, &[]);
    assert_ne!(visitor.browse(&home, port), Some(vec![public.clone()]));
    home.ok(&["resume", &public]);
    wait_listed(&home, &[&public]);

    home.ok(&["settings", "set", "icebridge.share_seeding", "off"]);
    wait_listed(&home, &[]);
    assert_eq!(status(&home)["shared"], json!([]));
    home.ok(&["limit", &public, "--publish"]);
    wait_listed(&home, &[&public]);
    home.ok(&["limit", &public, "--no-publish"]);
    wait_listed(&home, &[]);
    home.ok(&["settings", "set", "icebridge.share_seeding", "on"]);
    home.ok(&["limit", &public, "--publish"]);
    wait_listed(&home, &[&public]);

    home.ok(&["network", &public, "i2p"]);
    wait_listed(&home, &[]);
    assert_eq!(home.ok(&["show", &private])["state"], "seeding");
}

#[test]
fn nothing_is_listed_before_the_person_was_told() {
    let home = legacy_home();
    home.start();
    home.mesh_key(2);
    home.ok(&["icebridge", "start", "--local"]);
    let folder = tempfile::tempdir().unwrap();
    let id = seed(&home, folder.path(), "public.bin", &[]);
    wait_listed(&home, &[&id]);
    // What an fw that never said it leaves behind.
    std::fs::remove_file(home.path().join("icebridge.told-sharing")).unwrap();
    wait_listed(&home, &[]);
    assert_eq!(home.ok(&["start"])["notice"], SHARING_NOTICE);
    wait_listed(&home, &[&id]);
    assert_eq!(home.ok(&["start"])["notice"], Value::Null);
}
