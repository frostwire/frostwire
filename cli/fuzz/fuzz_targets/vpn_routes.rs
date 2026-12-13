// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! Route tables and command output from the system: the VPN checks never panic.
#![no_main]

use frostwire::vpn::{
    WindowsAdapter, default_route_interfaces, ip_route_has_vpn, pia_kill_switch_route,
    posix_netstat_has_vpn, windows_vpn_active,
};
use libfuzzer_sys::fuzz_target;

fuzz_target!(|data: &[u8]| {
    let text = String::from_utf8_lossy(data);
    let _ = default_route_interfaces(&text);
    let _ = pia_kill_switch_route(&text);
    let _ = ip_route_has_vpn(&text);
    let _ = posix_netstat_has_vpn(&text);
    let adapter = WindowsAdapter::new("x", text.lines().next().unwrap_or(""), true, true, vec!["10.0.0.2".into()]);
    let _ = windows_vpn_active(&text, &[adapter]);
});
