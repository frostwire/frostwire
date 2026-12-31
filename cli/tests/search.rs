// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! Search engines: parsers on fixtures, and `fw search` against a local server.

mod common;

use common::{HttpServer, Page, TestHome, fixture};
use frostwire::search::{Engine, ResultKind, SearchResult, merge, parse_torrentdownload, rank};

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
    let m = rank(
        "Debian",
        vec![
            video("1"),
            torrent("a", 1),
            SearchResult {
                name: "Debian".into(),
                created_at: Some(2),
                ..video("2")
            },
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
    assert_eq!(Engine::ALL.len(), 11);
}

/// Serves every engine's recorded answer for the query `sintel movie`.
fn add_recorded_answers(server: &HttpServer) {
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
        "/get-posts/order:-se:keywords:sintel%20movie:paginate_by:50:format:json/",
        Page::new("application/json", read("therarbg.json")),
    );
    server.add(
        "/feed?q=sintel%20movie",
        Page::new("application/rss+xml", read("torrentdownload.xml")),
    );
    server.add(
        "/api/v2/list_movies.json?limit=50&query_term=sintel%20movie",
        Page::new("application/json", read("yts.json")),
    );
    server.add(
        "/torrents/?q=sintel%20movie",
        Page::new("text/html", read("linuxtracker.html")),
    );
    server.add(
        "/results?search_query=sintel%20movie",
        Page::new("text/html", read("youtube.html")),
    );
}

#[test]
fn fw_search_merges_both_engines_from_a_mirror() {
    let server = HttpServer::start();
    add_recorded_answers(&server);
    let home = TestHome::bare();
    let out = home
        .fw(&["--json", "search", "-n", "50", "sintel", "movie"])
        .env("FW_SEARCH_APIBAY_URL", server.url(""))
        .env("FW_SEARCH_TORRENTSCSV_URL", server.url("/"))
        .env("FW_SEARCH_KNABEN_URL", server.url(""))
        .env("FW_SEARCH_NYAA_URL", server.url("/"))
        .env("FW_SEARCH_ARCHIVE_URL", server.url(""))
        .env("FW_SEARCH_BITSEARCH_URL", server.url(""))
        .env("FW_SEARCH_THERARBG_URL", server.url(""))
        .env("FW_SEARCH_TORRENTDOWNLOAD_URL", server.url(""))
        .env("FW_SEARCH_YTS_URL", server.url(""))
        .env("FW_SEARCH_LINUXTRACKER_URL", server.url(""))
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
    assert!(
        results
            .iter()
            .filter(|r| r["engine"] == "torrentdownload")
            .all(|r| r["seeds"] == 0)
    );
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
    assert_eq!(engines.len(), 11, "{v}");
    assert!(engines.iter().all(|e| e["error"].is_null()), "{v}");
    for engine in [
        "knaben",
        "nyaa",
        "archive",
        "bitsearch",
        "therarbg",
        "torrentdownload",
        "yts",
        "linuxtracker",
    ] {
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
            .env("FW_SEARCH_THERARBG_URL", server.url(""))
            .env("FW_SEARCH_TORRENTDOWNLOAD_URL", server.url(""))
            .env("FW_SEARCH_YTS_URL", server.url(""))
            .env("FW_SEARCH_LINUXTRACKER_URL", server.url(""))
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
        .env("FW_SEARCH_THERARBG_URL", server.url(""))
        .env("FW_SEARCH_TORRENTDOWNLOAD_URL", server.url(""))
        .env("FW_SEARCH_YTS_URL", server.url(""))
        .env("FW_SEARCH_LINUXTRACKER_URL", server.url(""))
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

const HASH_A: &str = "4A3F5E08BCEF825718EDA30637230585E3330599";

#[test]
fn therarbg_search_url_puts_the_query_in_the_path() {
    assert_eq!(
        Engine::TheRarbg.search_url("ubuntu desktop"),
        "https://therarbg.to/get-posts/order:-se:keywords:ubuntu%20desktop:paginate_by:50:format:json/"
    );
    assert!(
        Engine::TheRarbg
            .search_url("a/b+c")
            .contains("keywords:a%2Fb%2Bc:"),
        "a slash must not end the path segment"
    );
    assert!(Engine::TheRarbg.request_body("x").is_none());
}

#[test]
fn therarbg_searches_a_colon_as_a_space() {
    // The site splits the path on ':' after decoding it: "star wars: andor" searched "star wars".
    let url = Engine::TheRarbg.search_url("star wars: andor:format:html");
    assert!(
        url.ends_with(
            "/get-posts/order:-se:keywords:star%20wars%20%20andor%20format%20html:paginate_by:50:format:json/"
        ),
        "{url}"
    );
}

#[test]
fn bitsearch_falls_back_to_its_second_address() {
    let urls = Engine::Bitsearch.search_urls("x");
    assert!(urls[0].starts_with("https://bitsearch.eu/api/v1/search?q=x"));
    assert!(urls[1].starts_with("https://solidtorrents.eu/api/v1/search?q=x"));

    let dead = HttpServer::start(); // answers 404 to everything
    let alive = HttpServer::start();
    add_recorded_answers(&alive);
    let out = TestHome::bare()
        .fw(&["--json", "search", "-e", "bitsearch", "sintel", "movie"])
        .env(
            "FW_SEARCH_BITSEARCH_URL",
            format!("{}, {}", dead.url(""), alive.url("/")),
        )
        .output()
        .unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert!(out.status.success(), "{v}");
    assert!(v.to_string().contains("bitsearch"), "{v}");
}

#[test]
fn a_huge_title_full_of_entity_starts_does_not_tie_up_the_search() {
    let body = format!(
        "<item><title>{};</title><description>Hash: {HASH_A}</description></item>",
        "&".repeat(4_000_000)
    );
    let start = std::time::Instant::now();
    assert_eq!(Engine::TorrentDownload.parse(&body).len(), 1);
    assert!(start.elapsed().as_secs() < 10, "{:?}", start.elapsed());
}

#[test]
fn yts_pages_off_yts_hosts_are_not_used() {
    let page = |url: &str, imdb: &str| {
        let body = format!(
            r#"{{"data":{{"movies":[{{"title_long":"A","url":"{url}","imdb_code":"{imdb}","torrents":[{{"hash":"{HASH_A}"}}]}}]}}}}"#
        );
        Engine::Yts.parse(&body)[0].details_url.clone().unwrap()
    };
    let imdb = "https://www.imdb.com/title/tt0063350/";
    for ok in ["https://yts.pw/movies/a", "https://img.yts.mx/a"] {
        assert_eq!(page(ok, "tt0063350"), ok);
    }
    for bad in [
        "https://192.168.1.1/admin",
        "http://yts.pw/a",
        "https://yts.pw.evil.example/a",
        "https://notyts.pw/a",
        "https://user@yts.pw/a",
        "https://yts.pw:8443/a",
        "https://evil.example#.yts.pw/a",
    ] {
        assert_eq!(page(bad, "tt0063350"), imdb, "{bad}");
    }
    assert_eq!(page("", "tt1/../x"), "https://movies-api.accel.li/");
}

#[test]
fn therarbg_recorded_answer_is_read() {
    let r = Engine::TheRarbg.parse(&read("therarbg.json"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].engine, "therarbg");
    assert_eq!(r[0].name, "ubuntu-24.04.1-desktop-amd64.iso");
    assert_eq!(r[0].size_bytes, 6_203_355_136);
    assert_eq!(r[0].seeds, 55);
    assert_eq!(r[0].created_at, Some(1_776_949_010));
    assert_eq!(r[0].info_hash, "4a3f5e08bcef825718eda30637230585e3330599");
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://therarbg.to/post-detail/8a6ee9/ubuntu-24.04.1-desktop-amd64.iso/")
    );
    assert!(r[0].magnet.starts_with(
        "magnet:?xt=urn:btih:4a3f5e08bcef825718eda30637230585e3330599&dn=ubuntu-24.04.1"
    ));
    assert!(r[0].magnet.contains("&tr="), "{}", r[0].magnet);
    assert_eq!(
        r[1].details_url.as_deref(),
        Some(
            "https://therarbg.to/post-detail/810de9/ubuntu-linux-bible-11e-by-david-clinton-epub-nonfiction/"
        )
    );
}

#[test]
fn therarbg_no_results_and_hostile_rows() {
    assert_eq!(Engine::TheRarbg.parse(&read("therarbg_none.json")).len(), 0);
    let good = format!(r#"{{"pk":"1","n":"good","h":"{HASH_A}"}}"#);
    let no_name = format!(r#"{{"pk":"2","h":"{HASH_A}"}}"#);
    let short = r#"{"pk":"3","n":"short","h":"4A3F5E08"}"#;
    let not_hex = r#"{"pk":"4","n":"nothex","h":"ZZ3F5E08BCEF825718EDA30637230585E3330599"}"#;
    let zeros = format!(r#"{{"n":"zeros","h":"{}"}}"#, "0".repeat(40));
    let body = format!(r#"{{"results":[{good},{no_name},{short},{not_hex},{zeros},7,null]}}"#);
    let r = Engine::TheRarbg.parse(&body);
    assert_eq!(r.len(), 1, "{r:#?}");
    assert_eq!(r[0].name, "good");
}

#[test]
fn therarbg_odd_numbers_become_zero_and_an_id_is_encoded() {
    let row = format!(r#"{{"n":"odd","h":"{HASH_A}","s":"big","se":-5,"a":1.5}}"#);
    let r = Engine::TheRarbg.parse(&format!(r#"{{"results":[{row}]}}"#));
    assert_eq!(r[0].size_bytes, 0);
    assert_eq!(r[0].seeds, 0);
    assert_eq!(r[0].created_at, None);
    assert_eq!(r[0].details_url.as_deref(), Some("https://therarbg.to/"));
    let row = format!(r#"{{"pk":"a/b c","n":"X Y","h":"{HASH_A}"}}"#);
    let r = Engine::TheRarbg.parse(&format!(r#"{{"results":[{row}]}}"#));
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://therarbg.to/post-detail/a%2Fb%20c/x-y/")
    );
}

#[test]
fn therarbg_non_matching_bodies_give_nothing() {
    for body in [
        "",
        "<html>Just a moment...</html>",
        "[]",
        r#"{"results":{}}"#,
    ] {
        assert_eq!(Engine::TheRarbg.parse(body).len(), 0, "{body}");
    }
}

fn td_item(title: &str, link: &str, date: &str, description: &str) -> String {
    format!(
        "<item><title>{title}</title><link>{link}</link><pubDate>{date}</pubDate><description>{description}</description></item>"
    )
}

#[test]
fn torrentdownload_search_url_asks_for_the_feed() {
    assert_eq!(
        Engine::TorrentDownload.search_url("ubuntu desktop"),
        "https://www.torrentdownload.info/feed?q=ubuntu%20desktop"
    );
}

#[test]
fn torrentdownload_recorded_feed_is_read() {
    let r = parse_torrentdownload(&read("torrentdownload.xml"), DEC_31_2026);
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[0].engine, "torrentdownload");
    assert_eq!(r[0].name, "Ubuntu 10 04 LTS x64");
    assert_eq!(r[0].size_bytes, 731_455_160); // 697.57 MB
    assert_eq!(r[0].seeds, 0);
    assert_eq!(r[0].created_at, Some(1_301_597_489));
    assert_eq!(r[0].info_hash, "a1425e0d6630336cdd9fb320f3fff1030098975a");
    assert_eq!(
        r[0].details_url.as_deref(),
        Some(
            "https://www.torrentdownload.info/Ubuntu-10-04-LTS-x64/A1425E0D6630336CDD9FB320F3FFF1030098975A"
        )
    );
    assert!(r[0].magnet.starts_with(
        "magnet:?xt=urn:btih:a1425e0d6630336cdd9fb320f3fff1030098975a&dn=Ubuntu%2010"
    ));
    assert_eq!(r[1].size_bytes, 1_610_612_736); // 1.5 GB
}

#[test]
fn torrentdownload_no_results_and_hostile_items() {
    assert_eq!(
        Engine::TorrentDownload
            .parse(&read("torrentdownload_none.xml"))
            .len(),
        0
    );
    let no_hash = td_item(
        "a",
        "https://www.torrentdownload.info/a",
        "",
        "Size: 1 GB Seeds: 1",
    );
    let short = td_item(
        "b",
        "https://www.torrentdownload.info/b",
        "",
        "Seeds: 1 Hash: A1425E0D",
    );
    let no_title = format!("<item><description>Hash: {HASH_A}</description></item>");
    let blank = td_item("  ", "x", "", &format!("Hash: {HASH_A}"));
    let long_hex = td_item("c", "x", "", &format!("Hash: {HASH_A}00"));
    let r = Engine::TorrentDownload.parse(&(no_hash + &short + &no_title + &blank + &long_hex));
    assert_eq!(r.len(), 0, "{r:#?}");
}

#[test]
fn torrentdownload_decodes_titles_and_distrusts_links_dates_and_numbers() {
    let body = td_item(
        "Tom &amp; Jerry",
        "https://www.torrentdownload.info/x/y",
        "Thu, 31 Mar 2011 20:51:29 +0200",
        &format!("Size: 1 GB Seeds: 1,234 , Peers: 0 Hash: {HASH_A}"),
    );
    let r = parse_torrentdownload(&body, 1_301_597_489);
    assert_eq!(r[0].name, "Tom & Jerry");
    assert_eq!(r[0].created_at, Some(1_301_597_489), "a weekday may lead");
    assert_eq!(r[0].seeds, 1234);
    let body = td_item(
        "x",
        "https://evil.example/phish",
        "nonsense",
        &format!("Size: lots Seeds: many Hash: {HASH_A}"),
    );
    let r = Engine::TorrentDownload.parse(&body);
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://www.torrentdownload.info/")
    );
    assert_eq!((r[0].size_bytes, r[0].seeds, r[0].created_at), (0, 0, None));
}

#[test]
fn torrentdownload_non_matching_bodies_give_nothing() {
    for body in [
        "",
        "<html>Just a moment...</html>",
        "<item><title>never closed",
    ] {
        assert_eq!(Engine::TorrentDownload.parse(body).len(), 0, "{body}");
    }
}

#[test]
fn yts_search_url_queries_the_api() {
    assert_eq!(
        Engine::Yts.search_url("night of"),
        "https://movies-api.accel.li/api/v2/list_movies.json?limit=50&query_term=night%20of"
    );
}

#[test]
fn yts_every_torrent_of_every_movie_is_a_result() {
    let r = Engine::Yts.parse(&read("yts.json"));
    assert_eq!(r.len(), 4, "{r:#?}");
    assert_eq!(r[0].engine, "yts");
    assert_eq!(
        r[0].name,
        "Bocas vs Night of the Living Dead (2025) 720p web x264"
    );
    assert_eq!(r[0].size_bytes, 1_116_691_497);
    assert_eq!(r[0].seeds, 7);
    assert_eq!(r[0].created_at, Some(1_796_776_344));
    assert_eq!(r[0].info_hash, "ab3cce9b17ec1adb747994725fc31b06afed25a6");
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://yts.pw/movies/bocas-vs-night-of-the-living-dead-2025")
    );
    assert!(
        r[0].magnet
            .starts_with("magnet:?xt=urn:btih:ab3cce9b17ec1adb747994725fc31b06afed25a6")
    );
    assert_eq!(
        r[3].name,
        "Night of the Living Dead (2026) 1080p bluray x264"
    );
}

#[test]
fn yts_no_results_and_hostile_rows() {
    assert_eq!(Engine::Yts.parse(&read("yts_none.json")).len(), 0);
    let movies = |m: &str| format!(r#"{{"status":"ok","data":{{"movies":[{m}]}}}}"#);
    let hash = "AB3CCE9B17EC1ADB747994725FC31B06AFED25A6";
    let bad = r#"{"title_long":"A (2000)","torrents":[{"hash":"short"},{"quality":"720p"},7]}"#;
    let untitled = format!(r#"{{"torrents":[{{"hash":"{hash}"}}]}}"#);
    assert_eq!(
        Engine::Yts
            .parse(&movies(&format!("{bad},{untitled}")))
            .len(),
        0
    );
    let odd = format!(
        r#"{{"title_long":"A (2000)","url":"javascript:alert(1)","torrents":[{{"hash":"{hash}","quality":"{}","seeds":"many","size_bytes":-3,"date_uploaded_unix":1e300}}]}}"#,
        "x".repeat(21)
    );
    let r = Engine::Yts.parse(&movies(&odd));
    assert_eq!(r[0].name, "A (2000)", "an overlong detail is left out");
    assert_eq!(
        r[0].details_url.as_deref(),
        Some("https://movies-api.accel.li/")
    );
    assert_eq!((r[0].seeds, r[0].size_bytes, r[0].created_at), (0, 0, None));
}

#[test]
fn yts_non_matching_bodies_give_nothing() {
    for body in [
        "",
        " ",
        "<html>Just a moment...</html>",
        "[1,2]",
        r#"{"data":{"movies":{}}}"#,
    ] {
        assert_eq!(Engine::Yts.parse(body).len(), 0, "{body}");
    }
}

#[test]
fn yts_is_capped() {
    let torrents: Vec<String> = (0..40)
        .map(|i| format!(r#"{{"hash":"{i:040x}1"}}"#).replacen("1\"", "\"", 1))
        .map(|t| t.replace("\"hash\":\"0", "\"hash\":\"a"))
        .collect();
    let movie = format!(
        r#"{{"title_long":"M","torrents":[{}]}}"#,
        torrents.join(",")
    );
    let body = format!(r#"{{"data":{{"movies":[{}]}}}}"#, vec![movie; 10].join(","));
    assert!(Engine::Yts.parse(&body).len() <= 100);
}

#[test]
fn linuxtracker_search_url_queries_the_list() {
    assert_eq!(
        Engine::LinuxTracker.search_url("ubuntu server"),
        "https://linuxtracker.org/torrents/?q=ubuntu%20server"
    );
}

#[test]
fn linuxtracker_recorded_page_is_read() {
    let r = Engine::LinuxTracker.parse(&read("linuxtracker.html"));
    assert_eq!(r.len(), 3, "{r:#?}");
    assert_eq!(r[1].engine, "linuxtracker");
    assert_eq!(r[1].name, "ubuntu-26.04-desktop-amd64.iso");
    assert_eq!(r[1].size_bytes, 6_549_825_126); // 6.1 GB
    assert_eq!(r[1].created_at, Some(1_792_886_400)); // 2026-10-25 UTC
    assert_eq!(r[1].seeds, 11);
    assert_eq!(r[1].info_hash, "dafc8c076ca2f3ed376eeae7c76a0d6be2415c45");
    assert_eq!(
        r[1].details_url.as_deref(),
        Some("https://linuxtracker.org/torrents/dafc8c076ca2f3ed376eeae7c76a0d6be2415c45/")
    );
    assert!(r[1].magnet.starts_with(
        "magnet:?xt=urn:btih:dafc8c076ca2f3ed376eeae7c76a0d6be2415c45&dn=ubuntu-26.04"
    ));
    assert_eq!(r[0].seeds, 3);
    assert_eq!(r[2].seeds, 6);
}

#[test]
fn linuxtracker_unavailable_page_and_hostile_rows() {
    assert_eq!(
        Engine::LinuxTracker
            .parse(&read("linuxtracker_none.html"))
            .len(),
        0
    );
    let row = |name: &str, date: &str, size: &str, seeds: &str| {
        format!(
            "<tbody><tr><td class=\"torrent-name-cell\">{name}</td><td class=\"muted-cell\">{date}</td><td class=\"numeric muted-cell\">{size}</td><td class=\"numeric seeds stat-stack\"><strong>{seeds}</strong></td></tr></tbody>"
        )
    };
    let hash = "dafc8c076ca2f3ed376eeae7c76a0d6be2415c45";
    let header = "<tbody><tr><th>Torrent</th></tr>";
    let other = row("<a href=\"/torrents/top/\">Top</a>", "", "", "1");
    let short = row("<a href=\"/torrents/dafc8c07/\">x</a>", "", "", "1");
    assert_eq!(
        Engine::LinuxTracker
            .parse(&format!("{header}{other}{short}"))
            .len(),
        0
    );
    let odd = row(
        &format!(
            "<a class=\"torrent-name\" href=\"/torrents/{}/\">Tom &amp; Jerry OS</a>",
            hash.to_uppercase()
        ),
        "Smarch 99, 2026",
        "lots",
        "99999999999",
    );
    let r = Engine::LinuxTracker.parse(&odd);
    assert_eq!(r[0].name, "Tom & Jerry OS");
    assert_eq!(r[0].info_hash, hash);
    assert_eq!((r[0].size_bytes, r[0].created_at), (0, None));
    assert_eq!(r[0].seeds, 99_999_999_999);
}

#[test]
fn linuxtracker_non_matching_bodies_give_nothing() {
    for body in [
        "",
        "<html>Just a moment...</html>",
        "<tbody><tr><td>never closed",
    ] {
        assert_eq!(Engine::LinuxTracker.parse(body).len(), 0, "{body}");
    }
}

#[test]
fn the_new_engines_are_found_by_name_and_listed() {
    assert_eq!(Engine::from_name("TheRARBG"), Some(Engine::TheRarbg));
    assert_eq!(
        Engine::from_name("torrentdownload"),
        Some(Engine::TorrentDownload)
    );
    assert_eq!(Engine::from_name("YTS"), Some(Engine::Yts));
    assert_eq!(
        Engine::from_name("linuxtracker"),
        Some(Engine::LinuxTracker)
    );
    assert_eq!(Engine::ALL.len(), 11);
}

const DEC_31_2026: u64 = 1_798_675_200;

/// A stale count cannot hide the live counts for the same Ubuntu release.
#[test]
fn ubuntu_counts_follow_the_best_current_source() {
    // The recorded feed reports 1,905 seeds for Ubuntu 16.04.1.
    let old = parse_torrentdownload(&read("torrentdownload.xml"), DEC_31_2026).remove(2);
    assert!(old.name.contains("16-04-1"));
    let feed = td_item(
        "Ubuntu 26.04.1",
        "",
        "01 Dec 2026 00:00:00 +0000",
        &format!("Seeds: 177 Hash: {HASH_A}"),
    );
    let recent = parse_torrentdownload(&feed, DEC_31_2026).remove(0);
    let copy = |row: &SearchResult, engine: &str, seeds| SearchResult {
        engine: engine.into(),
        seeds,
        ..row.clone()
    };
    let rows = vec![
        copy(&old, "apibay", 5),
        copy(&old, "knaben", 6),
        copy(&recent, "apibay", 172),
        old,
        recent,
    ];
    let ranked = rank("ubuntu", rows, 10);
    assert_eq!(
        ranked
            .iter()
            .map(|r| (r.engine.as_str(), r.seeds))
            .collect::<Vec<_>>(),
        [("torrentdownload", 177), ("knaben", 6)]
    );
}

/// Known dates break seed ties, even without query words.
#[test]
fn newest_first_on_equal_seeds() {
    let rows = [None, Some(1), Some(2)]
        .into_iter()
        .enumerate()
        .map(|(i, created_at)| SearchResult {
            info_hash: i.to_string(),
            created_at,
            ..SearchResult::example()
        })
        .collect();
    assert_eq!(
        merge(rows, 3)
            .iter()
            .map(|r| r.created_at)
            .collect::<Vec<_>>(),
        [Some(2), Some(1), None]
    );
}

/// The command applies all query words before the result limit.
#[test]
fn search_limits_after_matching_the_query() {
    let server = HttpServer::start();
    let body = format!(
        r#"[
        {{"name":"Linux","info_hash":"{HASH_A}","seeders":"172"}},
        {{"name":"LinuxMint-22","info_hash":"a1425e0d6630336cdd9fb320f3fff1030098975a","seeders":"6"}}
    ]"#
    );
    server.add(
        "/q.php?q=linux%20mint&cat=0",
        Page::new("application/json", body),
    );
    let home = TestHome::bare();
    let out = home
        .fw(&[
            "--json", "search", "-e", "apibay", "-n", "1", "linux", "mint",
        ])
        .env("FW_SEARCH_APIBAY_URL", server.url(""))
        .output()
        .unwrap();
    let v: serde_json::Value = serde_json::from_slice(&out.stdout).unwrap();
    assert!(out.status.success(), "{v}");
    assert_eq!(v["data"]["results"][0]["name"], "LinuxMint-22", "{v}");
}

/// The feed count expires just after 90 days and requires a publication date.
#[test]
fn torrentdownload_seed_expiry() {
    for (date, expected) in [
        ("02 Oct 2026 00:00:00 +0000", 177),
        ("01 Oct 2026 23:59:59 +0000", 0),
        ("", 0),
    ] {
        let body = td_item("Ubuntu", "", date, &format!("Seeds: 177 Hash: {HASH_A}"));
        assert_eq!(parse_torrentdownload(&body, DEC_31_2026)[0].seeds, expected);
    }
}

/// Copy selection precedes word matching, and partial matches stay in the list.
#[test]
fn all_words_come_first_even_with_fewer_seeds() {
    let row = |hash: &str, name: &str, seeds| SearchResult {
        info_hash: hash.into(),
        name: name.into(),
        seeds,
        ..SearchResult::default()
    };
    let rows = vec![
        row("a", "Linux", 172),
        row("a", "Linux Mint Édition", 5),
        row("b", "linuxmint-22 édition", 6),
        row("c", "Linux Mint Dition", 177),
    ];
    let ranked = rank("LINUX-Mint ÉDITION", rows, 3);
    assert_eq!(
        ranked.iter().map(|r| r.seeds).collect::<Vec<_>>(),
        [6, 177, 172]
    );
}
