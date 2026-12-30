/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.desktop;

import com.frostwire.platform.VPNMonitor;
import com.frostwire.regex.Pattern;
import com.frostwire.util.Logger;
import com.frostwire.util.OSUtils;
import java.io.File;
import java.net.NetworkInterface;
import java.time.Duration;
import java.util.Enumeration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Collectors;

/**
 * @author gubatron
 * @author aldenml
 */
final class DesktopVPNMonitor implements VPNMonitor {
  private static final Logger LOG = Logger.getLogger(DesktopVPNMonitor.class);
  // PIA with kill switch after a restart adds 0.0.0.0 0.0.0.0 10.x.x.x.x 10.x.x.x.x NN as the first
  // route
  // when VPN is active
  private static final Pattern PIA_KILL_SWITCH_ROUTE_PATTERN =
      Pattern.compile(
          ".*?(0\\.0\\.0\\.0).*?(0\\.0\\.0\\.0).*?(10\\.\\d*\\.\\d*\\.\\d*).*(10\\.\\d*\\.\\d*\\.\\d*).*?(\\d\\d)");

  /** How long netstat or ip may take. They normally end in a few milliseconds. */
  private static final Duration COMMAND_LIMIT = Duration.ofSeconds(10);

  private volatile boolean active;

  DesktopVPNMonitor() {
    this.active = false;
  }

  /**
   * Substrings (lower case) of the adapter descriptions Windows gives the virtual network cards of
   * VPN software while a tunnel exists: the OpenVPN family (TAP-Windows, Wintun, Data Channel
   * Offload), WireGuard and the apps built on it (NordLynx, Mullvad, Proton, Surfshark,
   * Windscribe), and the adapters of the big commercial and corporate clients. Virtual machine,
   * container and Wi-Fi Direct adapters are deliberately not here, and neither are mesh networks
   * such as Tailscale or ZeroTier, which are not privacy VPNs.
   */
  private static final String[] WINDOWS_VPN_ADAPTER_SIGNATURES = {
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
    "vpn client"
  };

  /**
   * What the VPN check needs to know about one network interface; a plain value so the decision can
   * be tested without a Windows machine.
   *
   * @param name the interface name as Java reports it
   * @param displayName the adapter description, e.g. {@code "Wintun Userspace Tunnel"}
   * @param up whether the interface is up (a disconnected virtual adapter is not)
   * @param hasAddress whether it has at least one address that is not link-local or loopback
   * @param ipv4Addresses its IPv4 addresses in dotted form, to match the interface column of the
   *     routing table
   */
  record AdapterInfo(
      String name,
      String displayName,
      boolean up,
      boolean hasAddress,
      java.util.List<String> ipv4Addresses) {
    AdapterInfo(String name, String displayName, boolean up, boolean hasAddress) {
      this(name, displayName, up, hasAddress, java.util.List.of());
    }
  }

  /**
   * Whether an adapter looks like the virtual adapter of VPN software that is connected: it is up,
   * it has a real address, and its name or description carries a known VPN signature. A VPN client
   * that is installed but not connected leaves its adapter down or without an address, so it does
   * not count. The name alone is not enough, see {@link #isWindowsVPNActive(String, Iterable)}.
   *
   * @param adapter the interface to judge
   * @return true if it looks like a connected VPN adapter
   */
  static boolean isConnectedWindowsVpnAdapter(AdapterInfo adapter) {
    if (adapter == null || !adapter.up() || !adapter.hasAddress()) {
      return false;
    }
    String text =
        ((adapter.displayName() == null ? "" : adapter.displayName())
                + " "
                + (adapter.name() == null ? "" : adapter.name()))
            .toLowerCase(java.util.Locale.ROOT);
    for (String signature : WINDOWS_VPN_ADAPTER_SIGNATURES) {
      if (text.contains(signature)) {
        return true;
      }
    }
    return false;
  }

  /**
   * The interface addresses (the "Interface" column) of the routes that send the default traffic
   * through them in the IPv4 table of {@code netstat -nr}: the half default routes ({@code 0.0.0.0}
   * and {@code 128.0.0.0} with mask {@code 128.0.0.0}, which win over any default route because
   * they are more specific) and the default route(s) {@code 0.0.0.0/0.0.0.0} with the lowest
   * metric.
   *
   * @param netstatOutput the output of {@code netstat -nr}, lines separated by CR LF or LF
   * @return the interface addresses, empty when none is found
   */
  static java.util.Set<String> defaultRouteInterfaces(String netstatOutput) {
    java.util.Set<String> halves = new java.util.HashSet<>();
    java.util.Set<String> defaults = new java.util.HashSet<>();
    long best = Long.MAX_VALUE;
    if (netstatOutput == null) {
      return halves;
    }
    for (String line : netstatOutput.split("\\R")) {
      String[] c = line.trim().split("\\s+");
      if (c.length < 5 || !isIpv4(c[0]) || !isIpv4(c[1]) || !isIpv4(c[3])) {
        continue;
      }
      long metric;
      try {
        metric = Long.parseLong(c[4]);
      } catch (NumberFormatException notARoute) {
        continue;
      }
      boolean halfDefault =
          c[1].equals("128.0.0.0") && (c[0].equals("0.0.0.0") || c[0].equals("128.0.0.0"));
      if (halfDefault) {
        halves.add(c[3]);
      } else if (c[0].equals("0.0.0.0") && c[1].equals("0.0.0.0")) {
        if (metric < best) {
          best = metric;
          defaults.clear();
        }
        if (metric == best) {
          defaults.add(c[3]);
        }
      }
    }
    halves.addAll(defaults);
    return halves;
  }

  private static boolean isIpv4(String s) {
    return s.matches("\\d{1,3}(\\.\\d{1,3}){3}");
  }

  /**
   * Whether the routing table of {@code netstat -nr} or the adapters say a VPN is connected. The
   * route check finds OpenVPN style tunnels (two half default routes, one starting at {@code
   * 128.0.0.0}) and one Private Internet Access setting; most WireGuard based clients and the
   * clients that use a single default route through their own adapter leave neither, which used to
   * be reported as "no VPN" and held BitTorrent back under VPN-Drop protection, so a VPN adapter
   * that owns the default route counts too.
   *
   * @param netstatOutput the output of {@code netstat -nr}, lines separated by CR LF
   * @param adapters the network interfaces of this machine
   * @return true if either check finds a connected VPN
   */
  static boolean isWindowsVPNActive(String netstatOutput, Iterable<AdapterInfo> adapters) {
    if (netstatOutput != null) {
      for (String line : netstatOutput.split("\r\n")) {
        if (line.contains("128.0.0.0") || piaVPNWithKillSwitchOn(line)) {
          return true;
        }
      }
    }
    if (adapters != null && netstatOutput != null) {
      // A VPN adapter that is up is not a VPN that carries the traffic: Tailscale and WireGuard
      // profiles without a default route, Cloudflare WARP in DNS-only mode and a corporate client
      // that is idle all leave one behind while everything goes out the physical card, and
      // VPN-Drop protection must then hold BitTorrent back. Only an adapter that owns the route
      // the default traffic takes counts.
      java.util.Set<String> carriers = defaultRouteInterfaces(netstatOutput);
      for (AdapterInfo adapter : adapters) {
        if (isConnectedWindowsVpnAdapter(adapter)
            && adapter.ipv4Addresses() != null
            && adapter.ipv4Addresses().stream().anyMatch(carriers::contains)) {
          return true;
        }
      }
    }
    return false;
  }

  private static java.util.List<AdapterInfo> currentAdapters() {
    java.util.List<AdapterInfo> adapters = new java.util.ArrayList<>();
    try {
      Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
      while (interfaces != null && interfaces.hasMoreElements()) {
        NetworkInterface ni = interfaces.nextElement();
        boolean hasAddress = false;
        java.util.List<String> ipv4 = new java.util.ArrayList<>();
        Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
        while (addrs.hasMoreElements()) {
          java.net.InetAddress a = addrs.nextElement();
          if (!a.isLinkLocalAddress() && !a.isLoopbackAddress() && !a.isAnyLocalAddress()) {
            hasAddress = true;
            if (a instanceof java.net.Inet4Address) {
              ipv4.add(a.getHostAddress());
            }
          }
        }
        adapters.add(
            new AdapterInfo(ni.getName(), ni.getDisplayName(), ni.isUp(), hasAddress, ipv4));
      }
    } catch (Throwable e) {
      LOG.warn("Could not list the network adapters to detect a VPN: " + e.getMessage());
    }
    return adapters;
  }

  private static boolean isWindowsVPNActive() {
    try {
      return isWindowsVPNActive(readProcessOutput("netstat", "-nr", true), currentAdapters());
    } catch (Throwable e) {
      LOG.error("Error detecting VPN", e);
    }
    return false;
  }

  private static String readProcessOutput(String command, String arguments, boolean logErrors) {
    return readProcessOutput(command, arguments, logErrors, COMMAND_LIMIT);
  }

  /**
   * The lines a command prints, separated by "\r\n". A command that has not ended after the limit
   * is killed and counts as one that printed nothing: a VPN check that never ends would leave
   * VPN-Drop protection with the last answer, that the VPN is on.
   */
  static String readProcessOutput(
      String command, String arguments, boolean logErrors, Duration limit) {
    try {
      Process process = new ProcessBuilder(command, arguments).redirectErrorStream(true).start();
      // Not the shared background queue: this check runs on its only thread.
      CompletableFuture<String> output =
          CompletableFuture.supplyAsync(
              () -> process.inputReader().lines().collect(Collectors.joining("\r\n")),
              task -> Thread.ofPlatform().daemon().name("VPN-check-output").start(task));
      try {
        return output.get(limit.toMillis(), TimeUnit.MILLISECONDS);
      } catch (TimeoutException e) {
        LOG.warn(
            command + " did not end in " + limit.toSeconds() + " s, no VPN route read from it");
      } finally {
        process.destroyForcibly();
      }
    } catch (Throwable e) {
      if (logErrors) {
        LOG.error("Error reading the routing table with " + command, e);
      }
    }
    return "";
  }

  private static boolean piaVPNWithKillSwitchOn(String line) {
    return PIA_KILL_SWITCH_ROUTE_PATTERN.matcher(line).matches();
  }

  private static String netstatCmd() {
    String cmd = "netstat";
    if (OSUtils.isMacOSX() && new File("/usr/sbin/netstat").exists()) {
      cmd = "/usr/sbin/netstat";
    }
    return cmd;
  }

  @Override
  public boolean active() {
    return active;
  }

  @Override
  public void refresh() {
    if (OSUtils.isMacOSX() || OSUtils.isLinux()) {
      active = isPosixVPNActive();
    } else if (OSUtils.isWindows()) {
      active = isWindowsVPNActive();
    }
  }

  /**
   * <strong>VPN ON (Mac)</strong>
   *
   * <pre>Internet:
   * Destination        Gateway            Flags        Refs      Use   Netif Expire
   * 0/1                10.81.10.5         UGSc            5        0   utun1
   * ...</pre>
   *
   * <p><strong>VPN ON (Linux)</strong>
   *
   * <pre>Kernel IP routing table
   * Destination     Gateway         Genmask         Flags   MSS Window  irtt Iface
   * 0.0.0.0         10.31.10.5      128.0.0.0       UG        0 0          0 tun0
   * ...</pre>
   *
   * @return true if it finds a line that starts with "0" and contains "tun" in the output of
   *     "netstat -nr"
   */
  private boolean isPosixVPNActive() {
    // First try pure Java network interface enumeration (works without external commands)
    if (isVPNActiveViaNetworkInterfaces()) {
      return true;
    }

    // On Linux, try modern 'ip route' command before falling back to netstat
    if (OSUtils.isLinux()) {
      try {
        String[] output = readProcessOutput("ip", "route", false).split("\r\n");
        for (String line : output) {
          if (line.contains("default")
              && (line.contains("tun") || line.contains("tap") || line.contains("wg"))) {
            return true;
          }
        }
      } catch (Throwable ignored) {
      }
    }

    // Fallback to netstat for macOS and legacy Linux
    String netstat = netstatCmd();
    if (netstat.contains(File.separator) && !new File(netstat).exists()) {
      return false;
    }

    try {
      String[] output = readProcessOutput(netstat, "-nr", false).split("\r\n");
      for (String line : output) {
        boolean _0_0_0_0_tunnel_check = line.startsWith("0") && line.contains("tun");
        boolean default_ipsec0_check = line.startsWith("default") && line.contains("ipsec");
        if (_0_0_0_0_tunnel_check || default_ipsec0_check) {
          return true;
        }
      }
    } catch (Throwable e) {
      LOG.error("Error detecting VPN via netstat", e);
    }
    return false;
  }

  private static boolean isVPNActiveViaNetworkInterfaces() {
    try {
      Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
      if (interfaces != null) {
        while (interfaces.hasMoreElements()) {
          NetworkInterface ni = interfaces.nextElement();
          String name = ni.getName();
          if (name != null && ni.isUp() && !ni.isLoopback()) {
            String lower = name.toLowerCase();
            if (lower.contains("tun")
                || lower.contains("tap")
                || lower.contains("wg")
                || lower.contains("utun")
                || lower.contains("ppp")
                || lower.contains("ipsec")
                || lower.contains("vpn")) {
              // On macOS, utun* interfaces are used for both VPNs and system
              // services (iCloud, Back to My Mac). Verify the interface has
              // a real IPv4 address (not just fe80:: link-local) to avoid
              // false positives from dormant system tunnels.
              if (lower.contains("utun")) {
                boolean hasRealAddress = false;
                Enumeration<java.net.InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                  java.net.InetAddress addr = addrs.nextElement();
                  if (addr instanceof java.net.Inet4Address && !addr.isLinkLocalAddress()) {
                    hasRealAddress = true;
                    break;
                  }
                }
                if (!hasRealAddress) {
                  continue; // skip system utun interfaces with only link-local addresses
                }
              }
              return true;
            }
          }
        }
      }
    } catch (Throwable e) {
      // ignore - important, but no need to crash
    }
    return false;
  }
}
