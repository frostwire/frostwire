// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! The JSON interface is a committed contract: schemas/<command>.json must equal what the
//! types generate. After an intended change, `make schemas` (which runs this test with
//! `FW_UPDATE_SCHEMAS=1`) rewrites them.

use std::path::Path;

fn dir() -> std::path::PathBuf {
    Path::new(env!("CARGO_MANIFEST_DIR")).join("schemas")
}

#[test]
fn committed_schemas_match_the_generated_ones() {
    let all = frostwire::schema::schemas();
    if std::env::var_os("FW_UPDATE_SCHEMAS").is_some() {
        let _ = std::fs::remove_dir_all(dir());
        std::fs::create_dir_all(dir()).unwrap();
        for (name, schema) in &all {
            let text = format!("{}\n", serde_json::to_string_pretty(schema).unwrap());
            std::fs::write(dir().join(format!("{name}.json")), text).unwrap();
        }
    }
    let mut stale = Vec::new();
    for (name, schema) in &all {
        let path = dir().join(format!("{name}.json"));
        let want = format!("{}\n", serde_json::to_string_pretty(schema).unwrap());
        if std::fs::read_to_string(&path).ok().as_deref() != Some(want.as_str()) {
            stale.push(name.clone());
        }
    }
    let committed = std::fs::read_dir(dir()).unwrap().count();
    assert!(
        stale.is_empty(),
        "stale schemas (run `make schemas`): {stale:?}"
    );
    assert_eq!(
        committed,
        all.len(),
        "schemas/ has files for commands that do not exist"
    );
}

#[test]
fn every_command_has_a_schema_with_the_envelope_fields() {
    for (name, schema) in frostwire::schema::schemas() {
        let required: Vec<&str> = schema["required"]
            .as_array()
            .unwrap_or_else(|| panic!("{name}"))
            .iter()
            .filter_map(|v| v.as_str())
            .collect();
        assert!(required.contains(&"schema_version"), "{name}");
        assert!(required.contains(&"ok"), "{name}");
        assert!(required.contains(&"command"), "{name}");
        let payload = if name == "error" { "error" } else { "data" };
        assert!(required.contains(&payload), "{name}");
    }
}
