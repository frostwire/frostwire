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

package com.limegroup.gnutella.gui;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.desktop.DesktopPlatform;
import com.frostwire.jlibtorrent.EnumNet;
import com.frostwire.platform.Platforms;
import com.frostwire.util.OSUtils;
import java.util.List;
import java.util.Locale;

/**
 * Detects whether the computer is currently connected through a VPN, by looking for VPN network
 * adapters and default routes through them (tun or wg routes on macOS and Linux, known VPN adapter
 * names on Windows). Needs the BitTorrent engine, which provides the interface and route
 * enumeration.
 *
 * @author gubatron
 * @author aldenml
 */
public final class VPNs {
  /**
   * Reports whether a VPN is active, or false while the engine is not set up yet. It lists network
   * adapters and routes, which can take seconds on a busy computer: call it on a background thread
   * (#1750). It never waits for startup to set up BTEngine: BTEngine.getInstance() parks the caller
   * on a latch until then.
   */
  public static boolean isVPNActive() {
    boolean result = false;
    BTEngine engine = EngineReadiness.engineIfReady();
    if (engine == null || engine.swig() == null) {
      // still not started or already stopped
      return false;
    }
    if (OSUtils.isMacOSX() || OSUtils.isLinux()) {
      DesktopPlatform platform = (DesktopPlatform) Platforms.get();

      result = isPosixVPNActive(engine);
      if (!result) {
        // not returning all the interfaces on macos, could be a false positive
        platform.vpn().refresh();
        result = result || platform.vpn().active();
      }
    } else if (OSUtils.isWindows()) {
      result = isWindowsVPNActive(engine);
      if (!result) {
        // The adapter and route check of DesktopVPNMonitor finds the VPNs (WireGuard based ones,
        // a single default route) the list above does not know by name. It runs netstat and lists
        // the adapters, so only a background caller refreshes it; the EDT reads the last result.
        DesktopPlatform platform = (DesktopPlatform) Platforms.get();
        if (!javax.swing.SwingUtilities.isEventDispatchThread()) {
          platform.vpn().refresh();
        }
        result = platform.vpn().active();
      }
    }
    return result;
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
  private static boolean isPosixVPNActive(BTEngine engine) {
    boolean result = false;
    try {
      List<EnumNet.IpRoute> routes = EnumNet.enumRoutes(engine);
      for (EnumNet.IpRoute route : routes) {
        String route_name = route.name();
        String destination = route.destination().toString();
        if (destination.equals("0.0.0.0")
            && (route_name.contains("tun") || route_name.contains("wg"))) {
          result = true;
          break;
        }
      }
    } catch (Throwable ignored) {
    }
    return result;
  }

  private static boolean isWindowsVPNActive(BTEngine engine) {
    try {
      List<EnumNet.IpInterface> interfaces = EnumNet.enumInterfaces(engine);
      List<EnumNet.IpRoute> routes = EnumNet.enumRoutes(engine);
      return isWindowsVPNAdapterActive(interfaces, routes, "TAP-Windows Adapter")
          || // PIA
          isWindowsVPNAdapterActive(interfaces, routes, "Private Internet Access Network Adapter")
          || isWindowsVPNAdapterActive(interfaces, null, "ExpressVPN Tap Adapter")
          || isWindowsVPNAdapterActive(interfaces, null, "ExpressVPN TUN Driver")
          || isWindowsVPNAdapterActive(interfaces, routes, "CactusVPN")
          || isWindowsVPNAdapterActive(interfaces, routes, "TAP-NordVPN")
          || isWindowsVPNAdapterActive(interfaces, routes, "NordVPN")
          || isWindowsVPNAdapterActive(interfaces, routes, "NordLynx Tunnel")
          || isWindowsVPNAdapterActive(interfaces, routes, "AVG TAP")
          || isWindowsVPNAdapterActive(interfaces, routes, "SecureLine TAP")
          || // avast!
          isWindowsVPNAdapterActive(interfaces, null, "TAP-Windows Adapter V9")
          || // IPVanish
          isWindowsVPNAdapterActive(interfaces, routes, "CyberGhost")
          || // CyberGhost
          isWindowsVPNAdapterActive(interfaces, routes, "Windscribe VPN")
          || isWindowsVPNAdapterActive(interfaces, routes, "Windscribe IKEv2")
          || isWindowsVPNAdapterActive(interfaces, routes, "PureVPN")
          || isWindowsVPNAdapterActive(interfaces, routes, "WireGuard Tunnel"); // Mozilla VPN
    } catch (Throwable t2) {
      t2.printStackTrace();
      return false;
    }
  }

  private static boolean isWindowsVPNAdapterActive(
      List<EnumNet.IpInterface> interfaces, List<EnumNet.IpRoute> routes, String description) {
    EnumNet.IpInterface adapter = null;
    String lowercase_description = description.toLowerCase(Locale.ROOT);

    for (EnumNet.IpInterface iface : interfaces) {
      if (iface.description().toLowerCase(Locale.ROOT).contains(lowercase_description)
          && iface.preferred()) {
        adapter = iface;
        break;
      }
    }
    if (adapter == null) {
      return false;
    }
    if (routes == null) { // don't lookup at routes
      return true;
    }
    for (EnumNet.IpRoute route : routes) {
      if (route.name().contains(adapter.name())) {
        return true;
      }
    }
    return false;
  }
}
