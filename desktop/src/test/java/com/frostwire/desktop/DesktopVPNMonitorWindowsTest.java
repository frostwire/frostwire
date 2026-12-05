/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.desktop.DesktopVPNMonitor.AdapterInfo;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * On Windows the VPN check only knew the routes of OpenVPN style tunnels, so a connected WireGuard
 * based or single-route VPN read as "no VPN" and VPN-Drop protection held BitTorrent back for a
 * user who was protected (support report on the Discord, 2026-09-15). The connected adapters count
 * too.
 */
class DesktopVPNMonitorWindowsTest {
  private static final String NO_VPN_ROUTES =
      "IPv4 Route Table\r\n"
          + "Network Destination        Netmask          Gateway       Interface  Metric\r\n"
          + "          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     25\r\n"
          + "        127.0.0.0        255.0.0.0         On-link         127.0.0.1    331\r\n";

  private static AdapterInfo up(String display) {
    return new AdapterInfo("ethernet_32768", display, true, true);
  }

  @Test
  void aConnectedWireGuardBasedAdapterIsAVpnEvenWithoutTheHalfDefaultRoutes() {
    for (String display :
        new String[] {
          "NordLynx Tunnel",
          "WireGuard Tunnel",
          "Wintun Userspace Tunnel",
          "TAP-Windows Adapter V9",
          "Mullvad VPN Tunnel",
          "ProtonVPN TUN",
          "Surfshark WireGuard Tunnel",
          "Private Internet Access Network Adapter",
          "Cisco AnyConnect Secure Mobility Client Virtual Miniport Adapter"
        }) {
      assertTrue(
          DesktopVPNMonitor.isWindowsVPNActive(NO_VPN_ROUTES, List.of(up(display))),
          display + " is not recognized");
    }
  }

  @Test
  void aVpnAdapterThatIsDownOrHasNoAddressIsNotAConnectedVpn() {
    assertFalse(
        DesktopVPNMonitor.isConnectedWindowsVpnAdapter(
            new AdapterInfo("net1", "TAP-Windows Adapter V9", false, true)));
    assertFalse(
        DesktopVPNMonitor.isConnectedWindowsVpnAdapter(
            new AdapterInfo("net1", "WireGuard Tunnel", true, false)));
  }

  @Test
  void ordinaryAndVirtualMachineAdaptersAreNotVpns() {
    for (String display :
        new String[] {
          "Intel(R) Ethernet Connection (7) I219-V",
          "Realtek PCIe GbE Family Controller",
          "Intel(R) Wi-Fi 6 AX201 160MHz",
          "VMware Virtual Ethernet Adapter for VMnet8",
          "Hyper-V Virtual Ethernet Adapter",
          "VirtualBox Host-Only Ethernet Adapter",
          "Microsoft Wi-Fi Direct Virtual Adapter #2",
          "Bluetooth Device (Personal Area Network)",
          "Tailscale Tunnel",
          "ZeroTier Virtual Port"
        }) {
      assertFalse(
          DesktopVPNMonitor.isWindowsVPNActive(NO_VPN_ROUTES, List.of(up(display))),
          display + " is not a VPN");
    }
  }

  @Test
  void theRouteChecksStillWorkWithoutAnyAdapter() {
    String openVpnRoutes =
        NO_VPN_ROUTES
            + "          0.0.0.0        128.0.0.0       10.8.0.5       10.8.0.6     20\r\n";
    assertTrue(DesktopVPNMonitor.isWindowsVPNActive(openVpnRoutes, List.of()));
    assertFalse(DesktopVPNMonitor.isWindowsVPNActive(NO_VPN_ROUTES, List.of()));
  }

  @Test
  void missingInputsAreNoVpnNotAnError() {
    assertFalse(DesktopVPNMonitor.isWindowsVPNActive(null, null));
    assertFalse(DesktopVPNMonitor.isConnectedWindowsVpnAdapter(null));
    assertFalse(
        DesktopVPNMonitor.isConnectedWindowsVpnAdapter(new AdapterInfo(null, null, true, true)));
  }
}
