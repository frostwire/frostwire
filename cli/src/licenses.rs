// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! The licenses of the software inside this program, which many of them ask to come with every copy.
use schemars::JsonSchema;
use serde::Serialize;

/// Written by `make notices`.
const TEXT: &str = include_str!("../THIRD_PARTY.txt");

#[derive(Serialize, JsonSchema)]
pub(crate) struct LicensesReport {
    version: &'static str,
    pub(crate) text: &'static str,
}

pub(crate) fn report() -> LicensesReport {
    LicensesReport {
        version: env!("CARGO_PKG_VERSION"),
        text: TEXT,
    }
}
