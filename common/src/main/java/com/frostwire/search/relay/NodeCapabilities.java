/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.Locale;

/**
 * Bitflags advertised by a node (IdentityRecord / peer registry).
 *
 * <p>Replaces fixed CLIENT/FORWARDER thinking with dynamic capability advertisement. Roles remain a
 * convenience view of these flags for DHT announce topics.
 */
public final class NodeCapabilities {

  /** No capability bits set. */
  public static final long NONE = 0L;

  /** Bit 0: the node forwards mesh traffic and searches for others (a forwarder). */
  public static final long RELAY = 1L << 0;

  /** Bit 1: the node answers distributed search requests. */
  public static final long SEARCH = 1L << 1;

  /** Bit 2: the node publishes a keyword index of its shared torrents. */
  public static final long INDEX = 1L << 2;

  /** Bit 3: reserved for nodes that store data for others; none of the default masks sets it. */
  public static final long STORE = 1L << 3;

  /** Bit 4: the node participates in the BitTorrent DHT. */
  public static final long DHT = 1L << 4;

  /** Bit 5: the node can seed torrents and serve their metadata. */
  public static final long TORRENT = 1L << 5;

  /** Bit 6: reserved for nodes offering AI services; none of the default masks sets it. */
  public static final long AI = 1L << 6;

  /**
   * Advertises "my shared-torrent catalog may be crawled". Not part of any DEFAULT_* mask: the
   * user's setting adds it, which is on by default in the FrostWire apps.
   */
  public static final long PUBLIC_CATALOG = 1L << 7;

  /** Typical FrostWire peer that can answer search and seed torrents. */
  public static final long DEFAULT_PEER = SEARCH | INDEX | TORRENT | DHT;

  /** Pure mesh forwarder (cloud IceBridge FORWARDER). */
  public static final long DEFAULT_FORWARDER = RELAY | DHT;

  /** BOTH: forward + participate in search/index. */
  public static final long DEFAULT_BOTH = RELAY | SEARCH | INDEX | TORRENT | DHT;

  private NodeCapabilities() {}

  /**
   * Returns true when every bit of {@code flag} is set in {@code caps}.
   *
   * @param caps capability bitmask
   * @param flag one or more capability bits
   */
  public static boolean has(long caps, long flag) {
    return (caps & flag) == flag;
  }

  /** Returns {@code caps} with the bits of {@code flag} set. */
  public static long with(long caps, long flag) {
    return caps | flag;
  }

  /** Returns {@code caps} with the bits of {@code flag} cleared. */
  public static long without(long caps, long flag) {
    return caps & ~flag;
  }

  /** Derive capabilities from the role string used by IceBridge config and IdentityRecord v2. */
  public static long fromRole(String role) {
    if (role == null || role.isEmpty()) {
      return DEFAULT_BOTH;
    }
    // Locale.ROOT: in Turkish "client" upper-cases to "CLİENT" (frostwire/frostwire#1407)
    switch (role.toUpperCase(Locale.ROOT)) {
      case "FORWARDER":
        return DEFAULT_FORWARDER;
      case "CLIENT":
        return DEFAULT_PEER;
      case "BOTH":
      default:
        return DEFAULT_BOTH;
    }
  }

  /**
   * Best-effort role label from capabilities (for DHT / registry fields that still expect
   * CLIENT|FORWARDER|BOTH).
   */
  public static String toRole(long caps) {
    boolean relay = has(caps, RELAY);
    boolean app = has(caps, SEARCH) || has(caps, INDEX) || has(caps, TORRENT);
    if (relay && app) {
      return "BOTH";
    }
    if (relay) {
      return "FORWARDER";
    }
    return "CLIENT";
  }
}
