// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Criterion benchmarks of the parsers that read untrusted input on hot paths: magnet links,
//! download sources, search engine answers, routing tables (VPN detection) and the I2P reply.
//! Run with `make bench`.

use std::fmt::Write as _;

use criterion::{Criterion, criterion_group, criterion_main};
use frostwire::input::classify;
use frostwire::magnet::Magnet;
use frostwire::search::{Engine, rank};
use frostwire::vpn::{default_route_interfaces, windows_vpn_active};
use std::hint::black_box;

const MAGNET: &str = "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=Sintel%20%282010%29&tr=udp%3A%2F%2Ftracker.opentrackr.org%3A1337%2Fannounce&tr=udp%3A%2F%2Fopen.stealth.si%3A80%2Fannounce&x.pe=127.0.0.1%3A6881";

fn apibay_body(rows: usize) -> String {
    let row = r#"{"id":"123","name":"Some Linux ISO 24.04 amd64","info_hash":"C12FE1C06BBA254A9DC9F519B335AA7C1367A88A","leechers":"3","seeders":"42","num_files":"1","size":"5000000000","username":"x","added":"1700000000","status":"vip","category":"303","imdb":""}"#;
    format!("[{}]", vec![row; rows].join(","))
}

fn routes(lines: usize) -> String {
    let mut s = String::from(
        "IPv4 Route Table\r\nNetwork Destination        Netmask          Gateway       Interface  Metric\r\n",
    );
    for i in 0..lines {
        let _ = write!(
            s,
            "          10.{}.0.0    255.255.0.0      On-link       192.168.1.50     {}\r\n",
            i % 250,
            i % 90 + 10
        );
    }
    s.push_str("          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n");
    s
}

fn benches(c: &mut Criterion) {
    c.bench_function("magnet_parse", |b| {
        b.iter(|| Magnet::parse(black_box(MAGNET)));
    });
    c.bench_function("classify_magnet", |b| {
        b.iter(|| classify(black_box(MAGNET)));
    });
    let body = apibay_body(100);
    c.bench_function("apibay_parse_100", |b| {
        b.iter(|| Engine::ApiBay.parse(black_box(&body)));
    });
    let mut rows = Engine::ApiBay.parse(&body);
    for (i, row) in rows.iter_mut().enumerate() {
        row.info_hash = format!("{i:040x}");
        row.seeds = i as u64 % 17;
    }
    c.bench_function("rank_100", |b| {
        b.iter_batched(
            || rows.clone(),
            |results| rank("linux 24", results, 20),
            criterion::BatchSize::SmallInput,
        );
    });
    let table = routes(200);
    c.bench_function("default_route_interfaces_200", |b| {
        b.iter(|| default_route_interfaces(black_box(&table)));
    });
    c.bench_function("windows_vpn_active_200", |b| {
        b.iter(|| windows_vpn_active(black_box(&table), &[]));
    });
}

/// The benchmark group lives in a private module: `criterion_group!` generates an
/// undocumented `pub fn`, and items of a private module need no docs.
mod group {
    use super::{benches, criterion_group};
    criterion_group!(parsers, benches);
}
use group::parsers;
criterion_main!(parsers);
