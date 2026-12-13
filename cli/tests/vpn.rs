// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: GPL-3.0-or-later

//! VPN detection, including every case of desktop's `DesktopVPNMonitorWindowsTest`.

use frostwire::vpn::{
    PosixInterface, WindowsAdapter, default_route_interfaces, detect, ip_route_has_vpn,
    is_connected_windows_vpn_adapter, pia_kill_switch_route, posix_interface_is_vpn,
    posix_netstat_has_vpn, windows_vpn_active,
};

const NO_VPN_ROUTES: &str = "IPv4 Route Table\r\nNetwork Destination        Netmask          Gateway       Interface  Metric\r\n          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n        127.0.0.0        255.0.0.0         On-link         127.0.0.1    331\r\n";
const VPN_IP: &str = "172.20.0.2";
const VPN_DEFAULT_ROUTE: &str = "IPv4 Route Table\r\nNetwork Destination        Netmask          Gateway       Interface  Metric\r\n          0.0.0.0          0.0.0.0        172.20.0.1        172.20.0.2      5\r\n          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n";

fn up(display: &str) -> WindowsAdapter {
    WindowsAdapter::new("ethernet_32768", display, true, true, vec![VPN_IP.into()])
}

#[test]
fn a_connected_wireguard_based_adapter_is_a_vpn_even_without_the_half_default_routes() {
    for display in [
        "NordLynx Tunnel",
        "WireGuard Tunnel",
        "Wintun Userspace Tunnel",
        "TAP-Windows Adapter V9",
        "Mullvad VPN Tunnel",
        "ProtonVPN TUN",
        "Surfshark WireGuard Tunnel",
        "Private Internet Access Network Adapter",
        "Cisco AnyConnect Secure Mobility Client Virtual Miniport Adapter",
    ] {
        assert!(
            windows_vpn_active(VPN_DEFAULT_ROUTE, &[up(display)]),
            "{display}"
        );
    }
}

#[test]
fn a_vpn_adapter_that_is_down_or_has_no_address_is_not_a_connected_vpn() {
    assert!(!is_connected_windows_vpn_adapter(&WindowsAdapter::new(
        "net1",
        "TAP-Windows Adapter V9",
        false,
        true,
        vec![]
    )));
    assert!(!is_connected_windows_vpn_adapter(&WindowsAdapter::new(
        "net1",
        "WireGuard Tunnel",
        true,
        false,
        vec![]
    )));
}

#[test]
fn ordinary_and_virtual_machine_adapters_are_not_vpns() {
    for display in [
        "Intel(R) Ethernet Connection (7) I219-V",
        "Realtek PCIe GbE Family Controller",
        "Intel(R) Wi-Fi 6 AX201 160MHz",
        "VMware Virtual Ethernet Adapter for VMnet8",
        "Hyper-V Virtual Ethernet Adapter",
        "VirtualBox Host-Only Ethernet Adapter",
        "Microsoft Wi-Fi Direct Virtual Adapter #2",
        "Bluetooth Device (Personal Area Network)",
        "Tailscale Tunnel",
        "ZeroTier Virtual Port",
    ] {
        assert!(
            !windows_vpn_active(VPN_DEFAULT_ROUTE, &[up(display)]),
            "{display}"
        );
    }
}

#[test]
fn the_route_checks_still_work_without_any_adapter() {
    let open_vpn = format!(
        "{NO_VPN_ROUTES}          0.0.0.0        128.0.0.0       10.8.0.5       10.8.0.6     20\r\n"
    );
    assert!(windows_vpn_active(&open_vpn, &[]));
    assert!(!windows_vpn_active(NO_VPN_ROUTES, &[]));
}

#[test]
fn missing_inputs_are_no_vpn_not_an_error() {
    assert!(!windows_vpn_active("", &[]));
    assert!(!is_connected_windows_vpn_adapter(&WindowsAdapter::new(
        "",
        "",
        true,
        true,
        vec![]
    )));
}

#[test]
fn a_vpn_adapter_that_does_not_own_the_default_route_is_not_a_vpn() {
    for display in [
        "Wintun Userspace Tunnel",
        "WireGuard Tunnel",
        "Cloudflare WARP Interface Tunnel",
        "Cisco AnyConnect Secure Mobility Client Virtual Miniport Adapter",
        "Juniper Network Connect Virtual Adapter",
        "Check Point Virtual Network Adapter",
    ] {
        assert!(
            !windows_vpn_active(NO_VPN_ROUTES, &[up(display)]),
            "{display}"
        );
    }
}

#[test]
fn the_adapter_of_a_worse_default_route_does_not_count_but_the_lowest_metric_one_does() {
    let vpn_slower = "          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n          0.0.0.0          0.0.0.0        172.20.0.1        172.20.0.2     50\r\n";
    assert!(!windows_vpn_active(vpn_slower, &[up("WireGuard Tunnel")]));
    assert!(windows_vpn_active(
        VPN_DEFAULT_ROUTE,
        &[up("WireGuard Tunnel")]
    ));
}

#[test]
fn default_route_interfaces_reads_half_defaults_and_the_lowest_metric_default() {
    let table = "          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n          0.0.0.0          0.0.0.0        172.20.0.1        172.20.0.2      5\r\n        127.0.0.0        255.0.0.0         On-link         127.0.0.1    331\r\n";
    assert_eq!(
        default_route_interfaces(table)
            .into_iter()
            .collect::<Vec<_>>(),
        vec!["172.20.0.2"]
    );
    assert!(default_route_interfaces("garbage\r\n 1 2 3\r\n").is_empty());
    assert!(default_route_interfaces("").is_empty());
    let halves = "0.0.0.0 128.0.0.0 10.8.0.5 10.8.0.6 20\n128.0.0.0 128.0.0.0 10.8.0.5 10.8.0.7 20\n0.0.0.0 0.0.0.0 1.1.1.1 1.2.3.4 x\n";
    assert_eq!(default_route_interfaces(halves).len(), 2);
}

#[test]
fn the_pia_kill_switch_route_is_recognized() {
    assert!(pia_kill_switch_route(
        "0.0.0.0 0.0.0.0 10.1.2.3 10.4.5.6 20"
    ));
    assert!(pia_kill_switch_route("x0.0.0.0y0.0.0.0z10...w10...v99"));
    assert!(!pia_kill_switch_route(
        "0.0.0.0 0.0.0.0 10.1.2.3 10.4.5.6 2"
    ));
    assert!(!pia_kill_switch_route("0.0.0.0 0.0.0.0 10.1.2.3 20"));
    assert!(!pia_kill_switch_route("0.0.0.0 10.1.2.3 10.4.5.6 20"));
    assert!(!pia_kill_switch_route(""));
    assert!(windows_vpn_active(
        "0.0.0.0 0.0.0.0 10.1.2.3 10.4.5.6 20\r\n",
        &[]
    ));
}

#[test]
fn posix_interfaces_routes_and_netstat() {
    let i = |name: &str, real: bool| PosixInterface {
        name: name.into(),
        up: true,
        loopback: false,
        real_ipv4: real,
    };
    assert!(posix_interface_is_vpn(&i("utun4", true)));
    assert!(!posix_interface_is_vpn(&i("utun4", false)));
    assert!(posix_interface_is_vpn(&i("ipsec0", false)));
    assert!(posix_interface_is_vpn(&i("myvpn", false)));
    assert!(!posix_interface_is_vpn(&PosixInterface {
        loopback: true,
        ..i("tun0", true)
    }));
    assert!(!posix_interface_is_vpn(&i("eth0", true)));
    assert!(ip_route_has_vpn("default dev wg0 scope link\n"));
    assert!(ip_route_has_vpn("default via 10.0.0.1 dev tap1\n"));
    assert!(!ip_route_has_vpn("10.8.0.0/24 dev tun0\n"));
    assert!(!posix_netstat_has_vpn("1.2.3.4 tun0\n"));
}

#[test]
fn detection_runs_on_this_machine() {
    let r = detect();
    assert!(matches!(
        r.method.as_str(),
        "interfaces" | "ip_route" | "netstat" | "windows_routes" | "windows_adapters" | "none"
    ));
    assert_eq!(r.active, r.method != "none");
}
