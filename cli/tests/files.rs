// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! File selection: globs, `--only` priorities, `fw priority` targets and the report shapes.

use frostwire::files::{
    MAX_PATTERN_CHARS, MAX_PATTERNS, Priority, TransferFile, check_patterns, glob_match,
    matches_file, resolve_targets, select,
};

#[test]
fn globs_match_like_a_shell_but_across_folders() {
    assert!(glob_match("*", "anything/at/all"));
    assert!(glob_match("a*b*c", "a-x-b-y-c"));
    assert!(!glob_match("a*b*c", "a-x-c-y-b"));
    assert!(glob_match("*.TAR.gz", "x.tar.GZ"));
    assert!(glob_match("??", "ñé"), "one character, not one byte");
    assert!(!glob_match("?", ""));
    assert!(glob_match("**", ""));
    assert!(!glob_match("abc", "ab"));
    assert!(!glob_match("ab", "abc"));
    // A star retried at every position must still answer quickly.
    let long = "a".repeat(5_000);
    assert!(!glob_match(&format!("{}b", "*a".repeat(20)), &long));
}

#[test]
fn a_pattern_matches_the_path_or_the_name() {
    assert!(!matches_file("Season 1/*", "Show/Season 1/e1.mkv"));
    assert!(matches_file("*Season 1/*", "Show/Season 1/e1.mkv"));
    assert!(matches_file("e1.mkv", "Show/Season 1/e1.mkv"));
    assert!(matches_file("show/*", "Show/Season 1/e1.mkv"));
    assert!(!matches_file("e2.mkv", "Show/Season 1/e1.mkv"));
}

#[test]
fn windows_paths_become_portable_before_matching() {
    // libtorrent reports `\` separators on Windows (frostwire CI, af71d9a1f).
    let paths: Vec<String> = ["album\\one.bin", "album\\two.bin"]
        .iter()
        .map(|p| frostwire::files::portable_path(p))
        .collect();
    assert_eq!(select(&["two.*".into()], &paths), vec![0, 4]);
    assert_eq!(select(&["album/*".into()], &paths), vec![4, 4]);
}

#[test]
fn only_selects_matching_files_and_skips_the_rest() {
    let paths = ["A/one.bin", "A/two.bin", "A/notes.txt"];
    assert_eq!(select(&["*.bin".into()], &paths), vec![4, 4, 0]);
    assert_eq!(
        select(&["two.*".into(), "*.txt".into()], &paths),
        vec![0, 4, 4]
    );
    assert_eq!(select(&["*.mkv".into()], &paths), vec![0, 0, 0]);
    assert_eq!(select::<&str>(&["*".into()], &[]), Vec::<u8>::new());
}

#[test]
fn bad_patterns_are_refused() {
    assert!(check_patterns(&[]).is_ok());
    assert!(check_patterns(&[String::new()]).is_err());
    assert!(check_patterns(&["x".repeat(MAX_PATTERN_CHARS + 1)]).is_err());
    assert!(check_patterns(&["x".repeat(MAX_PATTERN_CHARS)]).is_ok());
    let many: Vec<String> = (0..=MAX_PATTERNS).map(|i| i.to_string()).collect();
    let e = check_patterns(&many).unwrap_err();
    assert!(e.message.contains("too many"), "{}", e.message);
}

#[test]
fn targets_are_numbers_or_patterns_and_never_pad_files() {
    let paths = ["A/x.mkv", "A/.pad/1", "A/y.mkv", "A/z.srt"];
    let usable = [true, false, true, true];
    assert_eq!(
        resolve_targets(&["*.mkv".into(), "3".into(), "0".into()], &paths, &usable).unwrap(),
        vec![0, 2, 3]
    );
    assert_eq!(
        resolve_targets(&["*".into()], &paths, &usable).unwrap(),
        vec![0, 2, 3],
        "a pad file is never chosen"
    );
    let e = resolve_targets(&["1".into()], &paths, &usable).unwrap_err();
    assert!(e.message.contains("no file number 1"), "{}", e.message);
    assert!(resolve_targets(&["99999999999999999999999".into()], &paths, &usable).is_err());
    let e = resolve_targets(&["*.avi".into()], &paths, &usable).unwrap_err();
    assert!(e.message.contains("matches no file"), "{}", e.message);
    assert!(resolve_targets(&[" ".into()], &paths, &usable).is_err());
}

#[test]
fn priorities_round_trip_through_names_and_levels() {
    for p in [
        Priority::Skip,
        Priority::Low,
        Priority::Normal,
        Priority::High,
    ] {
        assert_eq!(Priority::from_name(p.name()), Some(p));
        assert_eq!(Priority::from_level(p.level()), p);
        let json = serde_json::to_string(&p).unwrap();
        assert_eq!(json, format!("\"{}\"", p.name()));
    }
    assert_eq!(Priority::from_name(" Off "), Some(Priority::Skip));
    assert_eq!(Priority::from_name("top"), Some(Priority::High));
    assert_eq!(Priority::from_name("default"), Some(Priority::Normal));
    assert_eq!(Priority::from_name("urgent"), None);
}

#[test]
fn file_progress_is_clamped_and_empty_files_are_done() {
    let f = TransferFile::new(2, "a".into(), 10, 50, 0);
    assert_eq!((f.done_bytes, f.priority), (10, Priority::Skip));
    assert!((f.progress - 1.0).abs() < f64::EPSILON);
    let empty = TransferFile::new(0, "e".into(), 0, 0, 4);
    assert!((empty.progress - 1.0).abs() < f64::EPSILON);
    let negative = TransferFile::new(0, "n".into(), -5, -1, 7);
    assert_eq!((negative.size_bytes, negative.done_bytes), (0, 0));
    assert_eq!(negative.priority, Priority::High);
}

#[test]
fn records_without_selection_fields_still_load() {
    let old: frostwire::engine::Record = serde_json::from_str(
        r#"{"magnet":"magnet:?xt=urn:btih:00","save_dir":"/d","paused":true,"added_at":5}"#,
    )
    .unwrap();
    assert!(old.only.is_empty() && old.file_priorities.is_none() && !old.sequential);
    // Defaults are left out when saved, so records stay as they were.
    let text = serde_json::to_string(&old).unwrap();
    assert!(
        !text.contains("only") && !text.contains("sequential"),
        "{text}"
    );
}
