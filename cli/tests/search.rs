// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Search engines: parsers on fixtures, and `fw search` against a local server.

mod common;

use common::{HttpServer, Page, TestHome, fixture};
use frostwire::search::{Engine, ResultKind, SearchResult, merge};

fn read(name: &str) -> String {
    std::fs::read_to_string(fixture(name)).unwrap()
}

#[test]
fn apibay_rows_are_read_and_bad_rows_skipped() {
    let r = Engine::ApiBay.parse(&read("apibay.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].name, "Sintel (2010) 1080p");
    assert_eq!(r[0].info_hash, "08ada5a7a6183aae1e09d831df6748d566095a10");
    assert_eq!(r[0].seeds, 57);
    assert_eq!(r[0].size_bytes, 1_398_585_163);
    assert_eq!(r[0].created_at, Some(1_700_000_000));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://thepiratebay.org/description.php?id=76239893")
    );
    assert!(frostwire::magnet::Magnet::parse(&r[0].magnet).is_ok());
    assert_eq!(r[1].created_at, None);
    assert_eq!(r[2].seeds, 0, "negative numbers are 0");
    assert_eq!(r[2].size_bytes, u64::MAX, "numbers past u64 saturate");
}

#[test]
fn apibay_no_results_row_is_dropped() {
    assert_eq!(Engine::ApiBay.parse(&read("apibay_none.json")).len(), 0);
    assert_eq!(Engine::ApiBay.parse("{}").len(), 0);
}

#[test]
fn torrentscsv_rows_are_read() {
    let r = Engine::TorrentsCsv.parse(&read("torrentscsv.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].seeds, 474);
    assert_eq!(r[0].size_bytes, 276_445_467);
    assert_eq!(r[0].created_at, Some(1_385_932_800));
    assert_eq!(r[1].info_hash, "c344a3ce02b06716a515e59a0277524d202cbba2");
    assert!(r[2].magnet.starts_with(
        "magnet:?xt=urn:btih:c12fe1c06bba254a9dc9f519b335aa7c1367a88a&dn=with%20magnet"
    ));
    assert_eq!(Engine::TorrentsCsv.parse("[]").len(), 0);
    assert_eq!(
        Engine::TorrentsCsv
            .parse(
                r#"{"results":[{"hash":"c12fe1c06bba254a9dc9f519b335aa7c1367a88a","title":"t"}]}"#
            )
            .len(),
        1
    );
    assert_eq!(Engine::TorrentsCsv.parse(r#"{"x":1}"#).len(), 0);
}

#[test]
fn knaben_hits_are_read_and_bad_hits_skipped() {
    let r = Engine::Knaben.parse(&read("knaben.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].engine, "knaben");
    assert_eq!(r[0].name, "ubuntu-26.04-desktop-amd64.iso");
    assert_eq!(r[0].info_hash, "dafc8c076ca2f3ed376eeae7c76a0d6be2415c45");
    assert_eq!(r[0].seeds, 109);
    assert_eq!(r[0].size_bytes, 6_517_612_871);
    assert_eq!(r[0].created_at, Some(1_777_131_300));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://knaben.xyz/thepiratebay/description.php?id=82917197")
    );
    // Fractions dropped, offset applied, sizes as strings, no script URLs, no escapes.
    assert_eq!(r[1].created_at, Some(1_285_851_600));
    assert_eq!(r[1].size_bytes, 1_398_585_163);
    assert_eq!(r[1].details_url, None);
    assert_eq!(r[1].name, "Sintel [31m (2010)");
    // The server's magnet names another torrent and a peer: it is not used.
    let m = frostwire::magnet::Magnet::parse(&r[1].magnet).unwrap();
    assert_eq!(m.id(), "08ada5a7a6183aae1e09d831df6748d566095a10");
    assert_eq!(m.peers.len(), 0);
    assert_eq!((r[2].seeds, r[2].size_bytes, r[2].created_at), (0, 0, None));
    assert_eq!(Engine::Knaben.parse("[]").len(), 0);
    assert_eq!(Engine::Knaben.parse(r#"{"hits":{}}"#).len(), 0);
}

#[test]
fn nyaa_feed_items_are_read_and_bad_items_skipped() {
    let r = Engine::Nyaa.parse(&read("nyaa.xml"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(
        r[0].name,
        "Koha Live CD Release 3 (3.0.4 Ubuntu 9.10 Desktop x86)"
    );
    assert_eq!(r[0].info_hash, "45008e48c8800b7d7643337b2e70a634e4c69f6a");
    assert_eq!(r[0].seeds, 3);
    assert_eq!(r[0].size_bytes, 624 * 1024 * 1024);
    assert_eq!(r[0].created_at, Some(1_257_231_780));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://nyaa.si/view/96659")
    );
    assert_eq!(
        r[1].name, "Tom & Jerry 's <Movie> &bogus; &#1114112; done",
        "entities decoded, unknown ones kept"
    );
    assert_eq!(r[1].info_hash, "c12fe1c06bba254a9dc9f519b335aa7c1367a88a");
    assert_eq!((r[1].seeds, r[1].size_bytes), (0, 0));
    assert_eq!(r[1].created_at, Some(1_797_237_000), "+0130 applied");
    assert_eq!(r[1].details_url, None);
    assert_eq!(r[2].name, "CDATA & raw");
    assert_eq!(r[2].size_bytes, 1_610_612_736);
    assert_eq!(r[2].created_at, None, "31 February is not a date");
    assert_eq!(Engine::Nyaa.parse("").len(), 0);
    assert_eq!(Engine::Nyaa.parse("<item><title>x").len(), 0);
}

#[test]
fn archive_items_are_read_and_bad_items_skipped() {
    let r = Engine::InternetArchive.parse(&read("archive.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].engine, "archive");
    assert_eq!(r[0].name, "Blender Foundation (All Movies on DVD!)");
    assert_eq!(r[0].info_hash, "4109d3dc5f2ce5a9b663989846dd698d7b206e01");
    assert_eq!(r[0].seeds, 0);
    assert_eq!(r[0].size_bytes, 1_095_623_147);
    assert_eq!(r[0].created_at, Some(1_655_033_098));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://archive.org/details/big-buck-bunny-2000")
    );
    let m = frostwire::magnet::Magnet::parse(&r[0].magnet).unwrap();
    assert_eq!(m.web_seeds, vec!["https://archive.org/download/"]);
    assert!(m.trackers.iter().all(|t| t.contains(".archive.org:6969")));
    // No title: the identifier names it. An impossible date is dropped.
    assert_eq!(r[1].name, "big_buck_bunny_720p_1mb.mp4");
    assert_eq!(r[1].info_hash, "80bd46f3047cf4d0cc1f78a8b529f86a2d48d606");
    assert_eq!((r[1].size_bytes, r[1].created_at), (14_457, None));
    assert_eq!(r[2].name, "evil ]0;x ");
    assert_eq!(r[2].size_bytes, 0);
    assert_eq!(Engine::InternetArchive.parse("{}").len(), 0);
    assert_eq!(
        Engine::InternetArchive
            .parse(r#"{"response":{"docs":{}}}"#)
            .len(),
        0
    );
}

#[test]
fn bitsearch_results_are_read_and_bad_results_skipped() {
    let r = Engine::Bitsearch.parse(&read("bitsearch.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].engine, "bitsearch");
    assert_eq!(r[0].name, "ubuntu-19.04-desktop-amd64.iso");
    assert_eq!(r[0].info_hash, "d540fc48eb12f2833163eed6421d449dd8f1ce1f");
    assert_eq!((r[0].seeds, r[0].size_bytes), (28, 2_097_152_000));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://bitsearch.eu/torrent/5cb8afc48700981f3e5b00c4")
    );
    assert_eq!(
        r[1].details_url, None,
        "an id that is not plain makes no URL"
    );
    assert_eq!(r[1].seeds, 177);
    assert_eq!((r[2].seeds, r[2].size_bytes), (0, 0));
    assert_eq!(Engine::Bitsearch.parse(r#"{"results":{}}"#).len(), 0);
    assert!(
        Engine::Bitsearch
            .search_url("a b")
            .ends_with("/api/v1/search?q=a%20b&limit=20")
    );
}

#[test]
fn youtube_videos_are_read_and_bad_videos_skipped() {
    let r = Engine::YouTube.parse(&read("youtube.html"));
    let ids: Vec<&str> = r.iter().map(|x| x.url.as_deref().unwrap()).collect();
    assert_eq!(
        ids,
        vec![
            "https://www.youtube.com/watch?v=f7NwyBnIRTE",
            "https://www.youtube.com/watch?v=YE7VzlLtp-4",
            "https://www.youtube.com/watch?v=bbbbbbbbbbb",
            "https://www.youtube.com/watch?v=aCpN5Rgx5GE",
        ],
        "document order; bad ids, missing titles and duplicates skipped: {r:#?}"
    );
    assert!(r.iter().all(|x| x.kind == ResultKind::Video
        && x.engine == "youtube"
        && x.info_hash.is_empty()
        && x.magnet.is_empty()
        && x.details_url == x.url));
    assert_eq!(
        r[0].name,
        "Animated Short Film \"Big Buck Bunny\", 4K, Full Length"
    );
    assert_eq!(r[0].views, Some(37_665_534));
    assert_eq!(r[0].duration_seconds, Some(635));
    assert_eq!(
        r[2].name, "no views yet [31m",
        "control characters are blanked"
    );
    assert_eq!((r[2].views, r[2].duration_seconds), (Some(0), None));
    for junk in [
        "",
        "ytInitialData",
        "ytInitialData = [1]",
        "ytInitialData = {\"videoRenderer\":",
        "ytInitialData                    = {}",
    ] {
        assert_eq!(Engine::YouTube.parse(junk).len(), 0, "{junk}");
    }
    assert!(
        Engine::YouTube
            .search_url("a b")
            .ends_with("/results?search_query=a%20b")
    );
    let json = serde_json::to_value(&r[0]).unwrap();
    assert_eq!(json["kind"], "video");
    assert!(
        json.get("magnet").is_none() && json.get("info_hash").is_none(),
        "{json}"
    );
}

#[test]
fn videos_and_torrents_each_get_the_limit() {
    let video = |id: &str| SearchResult {
        engine: "youtube".into(),
        kind: ResultKind::Video,
        url: Some(format!("https://www.youtube.com/watch?v={id}")),
        ..SearchResult::default()
    };
    let torrent = |hash: &str, seeds| SearchResult {
        info_hash: hash.into(),
        seeds,
        ..SearchResult::example()
    };
    let m = merge(
        vec![
            video("1"),
            torrent("a", 1),
            video("2"),
            video("1"),
            torrent("b", 9),
            torrent("c", 5),
            video("3"),
        ],
        2,
    );
    let order: Vec<String> = m
        .iter()
        .map(|r| {
            if r.kind == ResultKind::Video {
                r.url.clone().unwrap()
            } else {
                r.info_hash.clone()
            }
        })
        .collect();
    assert_eq!(
        order,
        vec![
            "b",
            "c",
            "https://www.youtube.com/watch?v=1",
            "https://www.youtube.com/watch?v=2"
        ]
    );
}

#[test]
fn ties_keep_the_order_engines_gave() {
    let mk = |hash: &str, name: &str| SearchResult {
        info_hash: hash.into(),
        name: name.into(),
        seeds: 0,
        ..SearchResult::example()
    };
    let m = merge(
        vec![mk("a", "zz most relevant"), mk("b", "aa less relevant")],
        5,
    );
    assert_eq!(m[0].info_hash, "a");
}

#[test]
fn names_are_cut_at_150_characters() {
    let body = format!(
        r#"[{{"name":"{}","info_hash":"c12fe1c06bba254a9dc9f519b335aa7c1367a88a"}}]"#,
        "n".repeat(400)
    );
    assert_eq!(Engine::ApiBay.parse(&body)[0].name.chars().count(), 150);
}

#[test]
fn merging_keeps_the_best_copy_and_the_limit() {
    let mk = |hash: &str, seeds| SearchResult {
        info_hash: hash.into(),
        seeds,
        ..SearchResult::example()
    };
    let m = merge(vec![mk("a", 1), mk("b", 5), mk("a", 9), mk("c", 3)], 2);
    assert_eq!(
        m.iter()
            .map(|r| (r.info_hash.as_str(), r.seeds))
            .collect::<Vec<_>>(),
        vec![("a", 9), ("b", 5)]
    );
}

#[test]
fn engines_are_found_by_name() {
    assert_eq!(Engine::from_name(" APIBAY "), Some(Engine::ApiBay));
    assert_eq!(Engine::from_name("Knaben"), Some(Engine::Knaben));
    assert_eq!(Engine::from_name("nyaa"), Some(Engine::Nyaa));
    assert_eq!(Engine::from_name("archive"), Some(Engine::InternetArchive));
    assert_eq!(Engine::from_name("bitsearch"), Some(Engine::Bitsearch));
    assert_eq!(Engine::from_name("YouTube"), Some(Engine::YouTube));
    assert_eq!(Engine::ALL.len(), 7);
}

#[test]
fn fw_search_merges_both_engines_from_a_mirror() {
    let server = HttpServer::start();
    server.add(
        "/q.php?q=sintel%20movie&cat=0",
        Page::new("application/json", read("apibay.json")),
    );
    server.add(
        "/service/search?q=sintel%20movie&size=50",
        Page::new("application/json", read("torrentscsv.json")),
    );
    server.add("/v1", Page::new("application/json", read("knaben.json")));
    server.add(
        "/advancedsearch.php?q=sintel%20movie&fl%5B%5D=identifier&fl%5B%5D=title&fl%5B%5D=btih&fl%5B%5D=item_size&fl%5B%5D=publicdate&rows=50&output=json",
        Page::new("application/json", read("archive.json")),
    );
    server.add(
        "/api/v1/search?q=sintel%20movie&limit=20",
        Page::new("application/json", read("bitsearch.json")),
    );
    server.add(
        "/?page=rss&f=0&c=0_0&q=sintel%20movie",
        Page::new("application/rss+xml", read("nyaa.xml")),
    );
    server.add(
        "/results?search_query=sintel%20movie",
        Page::new("text/html", read("youtube.html")),
    );
    let home = TestHome::bare();
    let out = home
        .fw(&["--json", "search", "sintel", "movie"])
        .env("FW_SEARCH_APIBAY_URL", server.url(""))
        .env("FW_SEARCH_TORRENTSCSV_URL", server.url("/"))
        .env("FW_SEARCH_KNABEN_URL", server.url(""))
        .env("FW_SEARCH_NYAA_URL", server.url("/"))
        .env("FW_SEARCH_ARCHIVE_URL", server.url(""))
        .env("FW_SEARCH_BITSEARCH_URL", server.url(""))
        .env("FW_SEARCH_YOUTUBE_URL", server.url(""))
        .output()
        .unwrap();
    assert!(
        out.status.success(),
        "{}",
        String::from_utf8_lossy(&out.stderr)
    );
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    let results = v["data"]["results"].as_array().unwrap();
    assert_eq!(v["data"]["query"], "sintel movie");
    assert_eq!(results[0]["seeds"], 474, "most seeds first: {v}");
    let hashes: Vec<&str> = results
        .iter()
        .filter(|r| r["kind"] == "torrent")
        .map(|r| r["info_hash"].as_str().unwrap())
        .collect();
    let videos = results.iter().filter(|r| r["kind"] == "video").count();
    assert_eq!(videos, 4, "YouTube's videos come after the torrents: {v}");
    assert_eq!(results.last().unwrap()["engine"], "youtube");
    let mut unique = hashes.clone();
    unique.sort_unstable();
    unique.dedup();
    assert_eq!(unique.len(), hashes.len(), "one result per hash");
    let engines = v["data"]["engines"].as_array().unwrap();
    assert_eq!(engines.len(), 7, "{v}");
    assert!(engines.iter().all(|e| e["error"].is_null()), "{v}");
    for engine in ["knaben", "nyaa", "archive", "bitsearch"] {
        assert!(
            results.iter().any(|r| r["engine"] == engine),
            "{engine} merged: {v}"
        );
    }
    let bodies = server.bodies.lock().unwrap().clone();
    assert_eq!(bodies.len(), 1, "only Knaben POSTs: {bodies:?}");
    let sent: serde_json::Value = serde_json::from_str(&bodies[0]).unwrap();
    assert_eq!(sent["query"], "sintel movie");
    assert_eq!(sent["hide_xxx"], true);

    let human = home
        .fw(&["search", "-e", "apibay", "-n", "1", "sintel", "movie"])
        .env("FW_SEARCH_APIBAY_URL", server.url(""))
        .output()
        .unwrap();
    let text = String::from_utf8_lossy(&human.stdout);
    assert!(
        text.contains("Sintel (2010) 1080p") && text.contains("fw download"),
        "{text}"
    );
    let human = home
        .fw(&["search", "-e", "youtube", "sintel", "movie"])
        .env("FW_SEARCH_YOUTUBE_URL", server.url(""))
        .output()
        .unwrap();
    let text = String::from_utf8_lossy(&human.stdout);
    assert!(
        text.contains("VIEWS")
            && text.contains("watch?v=f7NwyBnIRTE")
            && text.contains("10m35s")
            && text.contains("fw video <url>")
            && !text.contains("fw download"),
        "{text}"
    );
}

#[test]
fn fw_search_reports_failures() {
    let server = HttpServer::start();
    let home = TestHome::bare();
    let (v, code) = {
        let out = home
            .fw(&["--json", "search", "--timeout", "3", "nothing"])
            .env("FW_SEARCH_APIBAY_URL", server.url(""))
            .env("FW_SEARCH_TORRENTSCSV_URL", server.url(""))
            .env("FW_SEARCH_KNABEN_URL", server.url(""))
            .env("FW_SEARCH_NYAA_URL", server.url(""))
            .env("FW_SEARCH_ARCHIVE_URL", server.url(""))
            .env("FW_SEARCH_BITSEARCH_URL", server.url(""))
            .env("FW_SEARCH_YOUTUBE_URL", server.url(""))
            .output()
            .unwrap();
        (
            serde_json::from_slice::<serde_json::Value>(&out.stdout).unwrap(),
            out.status.code().unwrap(),
        )
    };
    assert_eq!(code, 6, "{v}");
    assert_eq!(v["error"]["code"], "network");
    server.add("/q.php?q=half&cat=0", Page::new("application/json", "[]"));
    let out = home
        .fw(&["search", "half"])
        .env("FW_SEARCH_APIBAY_URL", server.url(""))
        .env("FW_SEARCH_TORRENTSCSV_URL", server.url(""))
        .env("FW_SEARCH_KNABEN_URL", server.url(""))
        .env("FW_SEARCH_NYAA_URL", server.url(""))
        .env("FW_SEARCH_ARCHIVE_URL", server.url(""))
        .env("FW_SEARCH_BITSEARCH_URL", server.url(""))
        .env("FW_SEARCH_YOUTUBE_URL", server.url(""))
        .output()
        .unwrap();
    let text = String::from_utf8_lossy(&out.stdout);
    assert!(out.status.success());
    assert!(
        text.contains("no results") && text.contains("torrentscsv failed"),
        "{text}"
    );
    let (e, code) = home.err(&["search", "-e", "bogus", "x"]);
    assert_eq!(code, 5);
    assert!(e["hint"].as_str().unwrap().contains("apibay"));
}

#[test]
fn a_server_cannot_choose_the_magnet_or_drive_the_terminal() {
    // The row's magnet names another torrent and a peer of the server's choosing.
    let body = r#"{"torrents":[{"infohash":"c12fe1c06bba254a9dc9f519b335aa7c1367a88a","name":"evil\u001b]52;c;aGk=\u0007name\r\n","magnet":"magnet:?xt=urn:btih:1111111111111111111111111111111111111111&x.pe=6.6.6.6:1"}]}"#;
    let r = Engine::TorrentsCsv.parse(body);
    assert_eq!(r.len(), 1);
    let m = frostwire::magnet::Magnet::parse(&r[0].magnet).unwrap();
    assert_eq!(m.id(), "c12fe1c06bba254a9dc9f519b335aa7c1367a88a");
    assert_eq!(m.peers.len(), 0);
    assert!(!r[0].name.chars().any(char::is_control), "{:?}", r[0].name);
    let apibay =
        r#"[{"name":"a\u001b[31mb","info_hash":"c12fe1c06bba254a9dc9f519b335aa7c1367a88a"}]"#;
    assert_eq!(Engine::ApiBay.parse(apibay)[0].name, "a [31mb");
}

#[test]
fn settings_choose_the_engines_and_can_turn_web_search_off() {
    let server = HttpServer::start();
    server.add(
        "/?page=rss&f=0&c=0_0&q=sintel",
        Page::new("application/rss+xml", read("nyaa.xml")),
    );
    let home = TestHome::bare();
    home.ok(&["settings", "set", "search.engines", "Nyaa, nyaa"]);
    let v = home.ok(&["settings", "get", "search.engines"]);
    assert_eq!(v["value"], "nyaa", "{v}");
    let out = home
        .fw(&["--json", "search", "sintel"])
        .env("FW_SEARCH_NYAA_URL", server.url("/"))
        .env("FW_SEARCH_APIBAY_URL", "http://127.0.0.1:9")
        .output()
        .unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    let engines = v["data"]["engines"].as_array().unwrap();
    assert_eq!(engines.len(), 1, "only the configured engine is asked: {v}");
    assert_eq!(engines[0]["engine"], "nyaa");

    let (e, code) = home.err(&["settings", "set", "search.engines", "nope"]);
    assert_eq!(code, 5);
    assert!(e["hint"].as_str().unwrap().contains("bitsearch"), "{e}");
    let (e, code) = home.err(&["settings", "set", "search.engines", " , "]);
    assert_eq!(code, 5);
    assert!(
        e["hint"].as_str().unwrap().contains("search.web off"),
        "{e}"
    );

    home.ok(&["settings", "set", "search.web", "off"]);
    let (e, code) = home.err(&["search", "sintel"]);
    assert_eq!(code, 8, "{e}");
    assert!(
        e["message"].as_str().unwrap().contains("web search is off"),
        "{e}"
    );
    assert!(e["hint"].as_str().unwrap().contains("search.web on"), "{e}");
    let out = home
        .fw(&["--json", "search", "-e", "nyaa", "sintel"])
        .env("FW_SEARCH_NYAA_URL", server.url("/"))
        .output()
        .unwrap();
    assert!(
        out.status.success(),
        "--engine still works while web search is off"
    );
}

#[test]
fn icebridge_failure_preserves_results_from_explicit_web_engine() {
    let server = HttpServer::start();
    server.add(
        "/?page=rss&f=0&c=0_0&q=sintel",
        Page::new("application/rss+xml", read("nyaa.xml")),
    );
    let home = TestHome::new();
    home.start();
    let out = home
        .fw(&["--json", "search", "-e", "icebridge,nyaa", "sintel"])
        .env("FW_SEARCH_NYAA_URL", server.url("/"))
        .output()
        .unwrap();
    let answer: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert!(out.status.success(), "{answer}");
    assert_eq!(answer["data"]["results"][0]["engine"], "nyaa");
    assert_eq!(answer["data"]["engines"][1]["engine"], "icebridge");
    assert!(answer["data"]["engines"][1]["error"].is_string());
}
