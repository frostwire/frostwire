// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! `fw`: FrostWire for the command line and for AI agents. See `fw --help`.

fn main() -> std::process::ExitCode {
    std::process::ExitCode::from(frostwire::main_with_args(std::env::args_os()))
}
