// Created by Angel Leon (@gubatron)
// Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
// SPDX-License-Identifier: MIT

//! VPN detection, ported from FrostWire for Desktop (`DesktopVPNMonitor`).
//!
//! The decision functions are pure (they take the routing table text and the interface list),
//! so every platform's logic is tested on every platform; [`detect`] gathers the inputs from
//! the running system.
//!
//! * **macOS and Linux**: an interface that is up, not loopback, and whose name carries `tun`,
//!   `tap`, `wg`, `utun`, `ppp`, `ipsec` or `vpn` (a `utun` must also have a real IPv4
//!   address: macOS keeps dormant ones for system services); on Linux, an `ip route` default
//!   route through `tun`/`tap`/`wg`; last, `netstat -nr` lines that start with `0` and name a
//!   `tun`, or `default` routes through `ipsec`.
//! * **Windows**: the half default routes OpenVPN installs (`128.0.0.0`), the Private Internet
//!   Access kill-switch route, or a connected adapter with a known VPN signature that owns the
//!   default route.
//!
//! ```
//! use frostwire::vpn::{posix_interface_is_vpn, PosixInterface};
//! let wg = PosixInterface { name: "wg0".into(), up: true, loopback: false, real_ipv4: true };
//! assert!(posix_interface_is_vpn(&wg));
//! let en = PosixInterface { name: "en0".into(), up: true, loopback: false, real_ipv4: true };
//! assert!(!posix_interface_is_vpn(&en));
//! ```

use schemars::JsonSchema;
use serde::{Deserialize, Serialize};
use std::collections::BTreeSet;
use std::io::Read;
use std::net::IpAddr;
use std::process::{Command, Stdio};
use std::sync::mpsc::channel;
use std::time::Duration;

/// Substrings (lower case) of the adapter names Windows gives the virtual network cards of VPN
/// software (the same list as FrostWire for Desktop). Virtual machine, container, Wi-Fi Direct
/// and mesh-network adapters (Tailscale, `ZeroTier`) are deliberately absent.
pub const WINDOWS_VPN_ADAPTER_SIGNATURES: [&str; 37] = [
    "tap-windows",
    "wintun",
    "wireguard",
    "openvpn",
    "ovpn-dco",
    "nordlynx",
    "nordvpn",
    "mullvad",
    "protonvpn",
    "proton vpn",
    "expressvpn",
    "surfshark",
    "windscribe",
    "cyberghost",
    "ipvanish",
    "tunnelbear",
    "hotspot shield",
    "hotspotshield",
    "private internet access",
    "purevpn",
    "ivacy",
    "hide.me",
    "airvpn",
    "astrill",
    "cloudflare warp",
    "softether",
    "cisco anyconnect",
    "anyconnect",
    "fortinet",
    "forticlient",
    "pangp virtual",
    "globalprotect",
    "pulse secure",
    "juniper",
    "sonicwall",
    "checkpoint",
    "vpn client",
];

/// A network interface as the macOS/Linux check sees it.
///
/// ```
/// let i = frostwire::vpn::PosixInterface { name: "utun3".into(), up: true, loopback: false, real_ipv4: false };
/// assert!(!frostwire::vpn::posix_interface_is_vpn(&i)); // a dormant system utun
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct PosixInterface {
    /// The interface name (`utun3`, `wg0`, `en0`).
    pub name: String,
    /// Whether it is up.
    pub up: bool,
    /// Whether it is the loopback interface.
    pub loopback: bool,
    /// Whether it has an IPv4 address that is not link-local.
    pub real_ipv4: bool,
}

/// Whether one interface looks like a connected VPN tunnel (macOS and Linux).
///
/// ```
/// use frostwire::vpn::{posix_interface_is_vpn, PosixInterface};
/// let t = |name: &str| PosixInterface { name: name.into(), up: true, loopback: false, real_ipv4: true };
/// assert!(posix_interface_is_vpn(&t("tun0")));
/// assert!(posix_interface_is_vpn(&t("ppp0")));
/// assert!(!posix_interface_is_vpn(&PosixInterface { up: false, ..t("tun0") }));
/// ```
#[must_use]
pub fn posix_interface_is_vpn(i: &PosixInterface) -> bool {
    if !i.up || i.loopback {
        return false;
    }
    let lower = i.name.to_lowercase();
    let tunnel = ["tun", "tap", "wg", "utun", "ppp", "ipsec", "vpn"]
        .iter()
        .any(|s| lower.contains(s));
    if !tunnel {
        return false;
    }
    // macOS keeps utun interfaces for iCloud and other services; only one with a real IPv4
    // address is a VPN.
    !lower.contains("utun") || i.real_ipv4
}

/// Whether `ip route` output has a default route through a `tun`, `tap` or `wg` device (Linux).
///
/// ```
/// use frostwire::vpn::ip_route_has_vpn;
/// assert!(ip_route_has_vpn("default via 10.8.0.1 dev tun0 proto static\n"));
/// assert!(!ip_route_has_vpn("default via 192.168.1.1 dev eth0\n"));
/// ```
#[must_use]
pub fn ip_route_has_vpn(output: &str) -> bool {
    output.lines().any(|line| {
        line.contains("default")
            && (line.contains("tun") || line.contains("tap") || line.contains("wg"))
    })
}

/// Whether `netstat -nr` output (macOS, legacy Linux) shows a tunnel default route: a line that
/// starts with `0` and names a `tun`, or a `default` line through `ipsec`.
///
/// ```
/// use frostwire::vpn::posix_netstat_has_vpn;
/// assert!(posix_netstat_has_vpn("0/1                10.81.10.5         UGSc  5  0   utun1\n"));
/// assert!(posix_netstat_has_vpn("default            link#20            UCSI  ipsec0\n"));
/// assert!(!posix_netstat_has_vpn("default            192.168.1.1        UGScg   en0\n"));
/// ```
#[must_use]
pub fn posix_netstat_has_vpn(output: &str) -> bool {
    output.lines().any(|line| {
        (line.starts_with('0') && line.contains("tun"))
            || (line.starts_with("default") && line.contains("ipsec"))
    })
}

/// A network adapter as the Windows check sees it.
///
/// ```
/// let a = frostwire::vpn::WindowsAdapter::new("eth", "WireGuard Tunnel", true, true, vec!["10.0.0.2".into()]);
/// assert!(frostwire::vpn::is_connected_windows_vpn_adapter(&a));
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct WindowsAdapter {
    /// The interface name.
    pub name: String,
    /// The adapter description (`Wintun Userspace Tunnel`).
    pub display_name: String,
    /// Whether it is up.
    pub up: bool,
    /// Whether it has an address that is not link-local or loopback.
    pub has_address: bool,
    /// Its IPv4 addresses, dotted, to match the routing table's interface column.
    pub ipv4_addresses: Vec<String>,
}

impl WindowsAdapter {
    /// A Windows adapter description.
    ///
    /// ```
    /// let a = frostwire::vpn::WindowsAdapter::new("n", "d", false, false, vec![]);
    /// assert!(!a.up);
    /// ```
    pub fn new(
        name: impl Into<String>,
        display_name: impl Into<String>,
        up: bool,
        has_address: bool,
        ipv4_addresses: Vec<String>,
    ) -> Self {
        WindowsAdapter {
            name: name.into(),
            display_name: display_name.into(),
            up,
            has_address,
            ipv4_addresses,
        }
    }
}

/// Whether an adapter is up, has an address, and carries a known VPN signature.
///
/// ```
/// use frostwire::vpn::{is_connected_windows_vpn_adapter, WindowsAdapter};
/// assert!(!is_connected_windows_vpn_adapter(&WindowsAdapter::new("n", "TAP-Windows Adapter V9", false, true, vec![])));
/// assert!(!is_connected_windows_vpn_adapter(&WindowsAdapter::new("n", "Tailscale Tunnel", true, true, vec![])));
/// ```
#[must_use]
pub fn is_connected_windows_vpn_adapter(a: &WindowsAdapter) -> bool {
    if !a.up || !a.has_address {
        return false;
    }
    let text = format!("{} {}", a.display_name, a.name).to_lowercase();
    WINDOWS_VPN_ADAPTER_SIGNATURES
        .iter()
        .any(|s| text.contains(s))
}

fn is_ipv4(s: &str) -> bool {
    let parts: Vec<&str> = s.split('.').collect();
    parts.len() == 4
        && parts
            .iter()
            .all(|p| (1..=3).contains(&p.len()) && p.bytes().all(|b| b.is_ascii_digit()))
}

/// The interface addresses of the routes that carry the default traffic in the IPv4 table of
/// Windows `netstat -nr`: the half default routes (`0.0.0.0`/`128.0.0.0` with mask
/// `128.0.0.0`) and the default route(s) with the lowest metric.
///
/// ```
/// use frostwire::vpn::default_route_interfaces;
/// let table = "  0.0.0.0  0.0.0.0  192.168.1.1  192.168.1.50  25\r\n  0.0.0.0  0.0.0.0  172.20.0.1  172.20.0.2  5\r\n";
/// assert_eq!(default_route_interfaces(table).into_iter().collect::<Vec<_>>(), vec!["172.20.0.2"]);
/// ```
#[must_use]
pub fn default_route_interfaces(netstat: &str) -> BTreeSet<String> {
    let mut halves = BTreeSet::new();
    let mut defaults = BTreeSet::new();
    let mut best = u64::MAX;
    for line in netstat.lines() {
        let c: Vec<&str> = line.split_whitespace().collect();
        if c.len() < 5 || !is_ipv4(c[0]) || !is_ipv4(c[1]) || !is_ipv4(c[3]) {
            continue;
        }
        let Ok(metric) = c[4].parse::<u64>() else {
            continue;
        };
        if c[1] == "128.0.0.0" && (c[0] == "0.0.0.0" || c[0] == "128.0.0.0") {
            halves.insert(c[3].to_string());
        } else if c[0] == "0.0.0.0" && c[1] == "0.0.0.0" {
            if metric < best {
                best = metric;
                defaults.clear();
            }
            if metric == best {
                defaults.insert(c[3].to_string());
            }
        }
    }
    halves.extend(defaults);
    halves
}

/// Finds `10.` followed by `\d*\.\d*\.` at or after `from`; returns the index after the match.
fn find_ten_quad(line: &[u8], from: usize) -> Option<usize> {
    let mut start = from;
    while start + 3 <= line.len() {
        let pos = start + find_bytes(&line[start..], b"10.")?;
        let mut i = pos + 3;
        let mut dots = 0;
        while i < line.len() && dots < 2 {
            match line[i] {
                b'.' => dots += 1,
                b if b.is_ascii_digit() => {}
                _ => break,
            }
            i += 1;
        }
        if dots == 2 {
            return Some(i);
        }
        start = pos + 1;
    }
    None
}

fn find_bytes(hay: &[u8], needle: &[u8]) -> Option<usize> {
    hay.windows(needle.len()).position(|w| w == needle)
}

/// Whether a Windows route line is the one Private Internet Access adds with its kill switch
/// after a restart (`0.0.0.0 0.0.0.0 10.x.x.x 10.x.x.x NN`): desktop's regular expression
/// `.*?(0\.0\.0\.0).*?(0\.0\.0\.0).*?(10\.\d*\.\d*\.\d*).*(10\.\d*\.\d*\.\d*).*?(\d\d)`,
/// matched against the whole line.
///
/// ```
/// use frostwire::vpn::pia_kill_switch_route;
/// assert!(pia_kill_switch_route("  0.0.0.0  0.0.0.0  10.10.0.1  10.10.0.2  25"));
/// assert!(!pia_kill_switch_route("  0.0.0.0  0.0.0.0  192.168.1.1  192.168.1.50  25"));
/// ```
#[must_use]
pub fn pia_kill_switch_route(line: &str) -> bool {
    let b = line.as_bytes();
    let Some(p1) = find_bytes(b, b"0.0.0.0") else {
        return false;
    };
    let Some(p2) = b
        .get(p1 + 7..)
        .and_then(|rest| find_bytes(rest, b"0.0.0.0"))
        .map(|p| p + p1 + 14)
    else {
        return false;
    };
    let Some(p3) = find_ten_quad(b, p2) else {
        return false;
    };
    let Some(p4) = find_ten_quad(b, p3) else {
        return false;
    };
    // The line must end with two digits that start at or after the fourth group.
    b.len() >= 2
        && b.len() - 2 >= p4
        && b[b.len() - 2].is_ascii_digit()
        && b[b.len() - 1].is_ascii_digit()
}

/// The Windows decision: OpenVPN half routes, the PIA kill-switch route, or a connected VPN
/// adapter that owns the default route.
///
/// ```
/// use frostwire::vpn::{windows_vpn_active, WindowsAdapter};
/// let routes = "  0.0.0.0  0.0.0.0  172.20.0.1  172.20.0.2  5\r\n";
/// let wg = WindowsAdapter::new("e", "WireGuard Tunnel", true, true, vec!["172.20.0.2".into()]);
/// assert!(windows_vpn_active(routes, &[wg.clone()]));
/// assert!(!windows_vpn_active("  0.0.0.0  0.0.0.0  192.168.1.1  192.168.1.50  25\r\n", &[wg]));
/// ```
#[must_use]
pub fn windows_vpn_active(netstat: &str, adapters: &[WindowsAdapter]) -> bool {
    if netstat
        .lines()
        .any(|l| l.contains("128.0.0.0") || pia_kill_switch_route(l))
    {
        return true;
    }
    let carriers = default_route_interfaces(netstat);
    adapters.iter().any(|a| {
        is_connected_windows_vpn_adapter(a)
            && a.ipv4_addresses.iter().any(|ip| carriers.contains(ip))
    })
}

/// The answer of `fw vpn`.
///
/// ```
/// let r = frostwire::vpn::VpnReport { active: false, method: "none".into(), interfaces: vec![] };
/// assert!(!r.active);
/// ```
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize, JsonSchema)]
pub struct VpnReport {
    /// Whether the traffic goes through a VPN.
    pub active: bool,
    /// What found it: `interfaces`, `ip_route`, `netstat`, `windows_routes`,
    /// `windows_adapters`, or `none`.
    pub method: String,
    /// The interfaces that look like VPN tunnels.
    pub interfaces: Vec<String>,
}

/// How long `netstat` or `ip` may take. They normally end in a few milliseconds.
const COMMAND_LIMIT: Duration = Duration::from_secs(10);

/// What a command prints. One that has not ended after `limit` is killed and counts as one that
/// printed nothing: a check that never ends would leave VPN-Drop protection with the last answer.
fn run(cmd: &str, arg: &str, limit: Duration) -> String {
    let Ok(mut child) = Command::new(cmd)
        .arg(arg)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null())
        .spawn()
    else {
        return String::new();
    };
    let (tx, rx) = channel();
    if let Some(mut stdout) = child.stdout.take() {
        std::thread::spawn(move || {
            let mut text = Vec::new();
            if stdout.read_to_end(&mut text).is_ok() {
                let _ = tx.send(text);
            }
        });
    }
    let text = rx.recv_timeout(limit);
    let _ = child.kill();
    // One stuck in the kernel doesn't end when killed, so don't wait for it here.
    std::thread::spawn(move || child.wait());
    text.map_or_else(
        |e| {
            crate::daemon_log!("no VPN route read from {cmd} in {limit:?}: {e}");
            String::new()
        },
        |text| String::from_utf8_lossy(&text).into_owned(),
    )
}

fn is_real_v4(ip: IpAddr) -> bool {
    matches!(ip, IpAddr::V4(v4) if !v4.is_link_local() && !v4.is_loopback() && !v4.is_unspecified())
}

/// Detects a VPN on this machine with the platform's checks.
///
/// ```no_run
/// let report = frostwire::vpn::detect();
/// println!("VPN active: {}", report.active);
/// ```
#[must_use]
pub fn detect() -> VpnReport {
    let interfaces = if_addrs::get_if_addrs().unwrap_or_default();
    if cfg!(windows) {
        let netstat = run("netstat", "-nr", COMMAND_LIMIT);
        let mut adapters: Vec<WindowsAdapter> = Vec::new();
        for i in &interfaces {
            let real = !i.is_loopback() && !i.is_link_local();
            if let Some(a) = adapters.iter_mut().find(|a| a.name == i.name) {
                a.has_address |= real;
                if is_real_v4(i.ip()) {
                    a.ipv4_addresses.push(i.ip().to_string());
                }
            } else {
                let v4 = if is_real_v4(i.ip()) {
                    vec![i.ip().to_string()]
                } else {
                    vec![]
                };
                adapters.push(WindowsAdapter::new(
                    i.name.clone(),
                    i.name.clone(),
                    i.is_oper_up() || i.oper_status == if_addrs::IfOperStatus::Unknown,
                    real,
                    v4,
                ));
            }
        }
        let names: Vec<String> = adapters
            .iter()
            .filter(|a| is_connected_windows_vpn_adapter(a))
            .map(|a| a.name.clone())
            .collect();
        let routes = netstat
            .lines()
            .any(|l| l.contains("128.0.0.0") || pia_kill_switch_route(l));
        let active = windows_vpn_active(&netstat, &adapters);
        let method = match (active, routes) {
            (false, _) => "none",
            (true, true) => "windows_routes",
            (true, false) => "windows_adapters",
        };
        return VpnReport {
            active,
            method: method.into(),
            interfaces: names,
        };
    }
    let mut posix: Vec<PosixInterface> = Vec::new();
    for i in &interfaces {
        let up = i.is_oper_up() || i.oper_status == if_addrs::IfOperStatus::Unknown;
        if let Some(p) = posix.iter_mut().find(|p| p.name == i.name) {
            p.real_ipv4 |= is_real_v4(i.ip());
            p.loopback |= i.is_loopback();
        } else {
            posix.push(PosixInterface {
                name: i.name.clone(),
                up,
                loopback: i.is_loopback(),
                real_ipv4: is_real_v4(i.ip()),
            });
        }
    }
    let tunnels: Vec<String> = posix
        .iter()
        .filter(|p| posix_interface_is_vpn(p))
        .map(|p| p.name.clone())
        .collect();
    if !tunnels.is_empty() {
        return VpnReport {
            active: true,
            method: "interfaces".into(),
            interfaces: tunnels,
        };
    }
    if cfg!(target_os = "linux") && ip_route_has_vpn(&run("ip", "route", COMMAND_LIMIT)) {
        return VpnReport {
            active: true,
            method: "ip_route".into(),
            interfaces: vec![],
        };
    }
    let netstat = if std::path::Path::new("/usr/sbin/netstat").exists() {
        "/usr/sbin/netstat"
    } else {
        "netstat"
    };
    if posix_netstat_has_vpn(&run(netstat, "-nr", COMMAND_LIMIT)) {
        return VpnReport {
            active: true,
            method: "netstat".into(),
            interfaces: vec![],
        };
    }
    VpnReport {
        active: false,
        method: "none".into(),
        interfaces: vec![],
    }
}

#[cfg(all(test, unix))]
mod tests {
    use super::*;
    use std::time::Instant;

    fn script(dir: &tempfile::TempDir, body: &str) -> String {
        let path = dir.path().join("command.sh");
        std::fs::write(&path, body).unwrap();
        path.display().to_string()
    }

    /// A `netstat` that never ended kept the VPN check, and with it VPN-Drop protection, waiting.
    #[test]
    fn a_command_that_never_ends_is_killed_and_counts_as_no_output() {
        let dir = tempfile::tempdir().unwrap();
        let pid = dir.path().join("pid");
        let hangs = script(
            &dir,
            &format!(
                "echo '0/1 utun1'; echo $$ > '{}'; exec sleep 60",
                pid.display()
            ),
        );
        let start = Instant::now();
        assert_eq!(run("sh", &hangs, Duration::from_secs(2)), "");
        assert!(start.elapsed() < Duration::from_secs(20));
        let pid = std::fs::read_to_string(pid).unwrap();
        let alive = || {
            Command::new("kill")
                .args(["-0", pid.trim()])
                .stderr(Stdio::null())
                .status()
                .unwrap()
                .success()
        };
        while alive() {
            assert!(start.elapsed() < Duration::from_secs(20), "it still runs");
            std::thread::sleep(Duration::from_millis(50));
        }
    }

    #[test]
    fn a_command_that_ends_gives_its_whole_output() {
        let dir = tempfile::tempdir().unwrap();
        let prints = script(&dir, "echo one; echo two");
        assert_eq!(run("sh", &prints, Duration::from_secs(20)), "one\ntwo\n");
    }
}
