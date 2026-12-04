/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.util.Locale;

/**
 * Helpers for choosing the address FrostWire advertises to the IceBridge mesh.
 *
 * <p>A host with virtual adapters (VM bridges, VPN tunnels, container bridges) must never advertise
 * those addresses: peers and relays outside that virtual network cannot reach them. Prefer the
 * address the OS uses for the default route; only fall back to interface enumeration, and skip
 * virtual-looking names there.
 */
public final class NetworkAdvertising {
  private NetworkAdvertising() {}

  /** Interface name prefixes that are virtual/overlay and must not be advertised. */
  private static final String[] VIRTUAL_INTERFACE_PREFIXES = {
    "bridge", "utun", "vmnet", "vboxnet", "docker", "br-", "veth", "awdl", "llw", "ap", "anpi",
    "gif", "stf", "tun", "tap", "p2p"
  };

  /**
   * Returns true when the interface name starts, ignoring case, with a prefix of a virtual or
   * overlay adapter (bridges, VPN tunnels, VM and container networks, Apple wireless direct links,
   * and so on), whose address must not be advertised to the IceBridge mesh. A prefix match is only
   * a heuristic.
   *
   * @param interfaceName the OS name of the network interface, may be null
   * @return false for null or a name with no virtual prefix
   */
  public static boolean isLikelyVirtualInterfaceName(String interfaceName) {
    if (interfaceName == null) {
      return false;
    }
    String name = interfaceName.toLowerCase(Locale.ROOT);
    for (String prefix : VIRTUAL_INTERFACE_PREFIXES) {
      if (name.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }
}
