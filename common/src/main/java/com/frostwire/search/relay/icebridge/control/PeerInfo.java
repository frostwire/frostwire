/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

import com.frostwire.search.relay.icebridge.IceBridgeConfig;

/** JSON representation of a peer returned by the IceBridge control API. */
public final class PeerInfo {

  /** Peer's raw Ed25519 key, base64url without padding. */
  public String pub;

  /** Host name or IP address where the peer's rUDP endpoint listens. */
  public String host;

  /** The peer's rUDP (UDP) port. */
  public int rudpPort;

  /** The role the peer advertised. */
  public IceBridgeConfig.Role role;

  /** Wall-clock time of the last contact with the peer, in milliseconds since the epoch. */
  public long lastSeenMs;

  /** IceBridge software version when advertised; may be null/empty. */
  public String icebridgeVersion;

  /**
   * Creates a peer description with no advertised version.
   *
   * @param pub raw key, base64url without padding
   * @param host host name or IP of the rUDP endpoint
   * @param rudpPort rUDP port
   * @param role advertised role
   * @param lastSeenMs last contact, milliseconds since the epoch
   */
  public PeerInfo(
      String pub, String host, int rudpPort, IceBridgeConfig.Role role, long lastSeenMs) {
    this(pub, host, rudpPort, role, lastSeenMs, null);
  }

  /**
   * Creates a peer description.
   *
   * @param pub raw key, base64url without padding
   * @param host host name or IP of the rUDP endpoint
   * @param rudpPort rUDP port
   * @param role advertised role
   * @param lastSeenMs last contact, milliseconds since the epoch
   * @param icebridgeVersion advertised software version, may be null
   */
  public PeerInfo(
      String pub,
      String host,
      int rudpPort,
      IceBridgeConfig.Role role,
      long lastSeenMs,
      String icebridgeVersion) {
    this.pub = pub;
    this.host = host;
    this.rudpPort = rudpPort;
    this.role = role;
    this.lastSeenMs = lastSeenMs;
    this.icebridgeVersion = icebridgeVersion;
  }
}
