/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.peer;

import com.frostwire.search.relay.icebridge.IceBridgeConfig;
import java.util.Arrays;
import java.util.Objects;

/**
 * Immutable record of an authenticated peer known to an IceBridge servent.
 *
 * <p>Identity is the raw 32-byte Ed25519 public key. The record tracks the peer's last known rUDP
 * endpoint, advertised role, IceBridge software version (when known), and freshness so stale
 * entries can be evicted without disk I/O.
 */
public final class PeerRecord {

  private final byte[] ed25519Pub;
  private final String host;
  private final int rudpPort;
  private final IceBridgeConfig.Role role;
  private final long lastSeenMs;
  private final String icebridgeVersion;

  /**
   * Creates a record with no advertised software version.
   *
   * @param ed25519Pub raw 32 byte public key (copied)
   * @param host host name or IP address of the rUDP endpoint, not blank
   * @param rudpPort rUDP port, 1 to 65535
   * @param role advertised role, not null
   * @param lastSeenMs last contact in milliseconds since the epoch
   * @throws IllegalArgumentException if the key is not 32 bytes, the host is blank or the port is
   *     out of range
   * @throws NullPointerException if role is null
   */
  public PeerRecord(
      byte[] ed25519Pub, String host, int rudpPort, IceBridgeConfig.Role role, long lastSeenMs) {
    this(ed25519Pub, host, rudpPort, role, lastSeenMs, null);
  }

  /**
   * Creates a record.
   *
   * @param ed25519Pub raw 32 byte public key (copied)
   * @param host host name or IP address of the rUDP endpoint, not blank
   * @param rudpPort rUDP port, 1 to 65535
   * @param role advertised role, not null
   * @param lastSeenMs last contact in milliseconds since the epoch
   * @param icebridgeVersion advertised software version; null is stored as empty
   * @throws IllegalArgumentException if the key is not 32 bytes, the host is blank or the port is
   *     out of range
   * @throws NullPointerException if role is null
   */
  public PeerRecord(
      byte[] ed25519Pub,
      String host,
      int rudpPort,
      IceBridgeConfig.Role role,
      long lastSeenMs,
      String icebridgeVersion) {
    if (ed25519Pub == null || ed25519Pub.length != 32) {
      throw new IllegalArgumentException("ed25519Pub must be 32 bytes");
    }
    if (host == null || host.isBlank()) {
      throw new IllegalArgumentException("host must not be blank");
    }
    if (rudpPort <= 0 || rudpPort > 65535) {
      throw new IllegalArgumentException("rudpPort must be in [1, 65535]");
    }
    this.ed25519Pub = ed25519Pub.clone();
    this.host = host;
    this.rudpPort = rudpPort;
    this.role = Objects.requireNonNull(role, "role");
    this.lastSeenMs = lastSeenMs;
    this.icebridgeVersion = icebridgeVersion != null ? icebridgeVersion : "";
  }

  /** Returns a copy of the peer's raw 32 byte Ed25519 public key, which is its identity. */
  public byte[] ed25519Pub() {
    return ed25519Pub.clone();
  }

  /** Returns the public key as lower-case hex, the key the registry uses internally. */
  public String ed25519PubHex() {
    return com.frostwire.util.Hex.encode(ed25519Pub);
  }

  /** Returns the host name or IP address where the peer's rUDP endpoint is reachable. */
  public String host() {
    return host;
  }

  /** Returns the peer's rUDP (UDP) port, in 1..65535. */
  public int rudpPort() {
    return rudpPort;
  }

  /**
   * Returns the role the peer advertised, or {@code CLIENT} for peers only observed on the wire.
   */
  public IceBridgeConfig.Role role() {
    return role;
  }

  /** Returns when the peer was last heard from, in milliseconds since the epoch. */
  public long lastSeenMs() {
    return lastSeenMs;
  }

  /** Empty when the peer did not announce a software version. */
  public String icebridgeVersion() {
    return icebridgeVersion;
  }

  /**
   * Returns whether the peer can act as a mesh forwarder: true for {@code FORWARDER} and {@code
   * BOTH}.
   */
  public boolean canForward() {
    return role == IceBridgeConfig.Role.FORWARDER || role == IceBridgeConfig.Role.BOTH;
  }

  /**
   * Returns a copy with a new last-seen time; the record itself is immutable.
   *
   * @param lastSeenMs new last contact in milliseconds since the epoch
   */
  public PeerRecord withLastSeen(long lastSeenMs) {
    return new PeerRecord(ed25519Pub, host, rudpPort, role, lastSeenMs, icebridgeVersion);
  }

  /**
   * Returns a copy with a different rUDP endpoint, validated like the constructor.
   *
   * @param host new host name or IP, not blank
   * @param rudpPort new rUDP port, 1 to 65535
   */
  public PeerRecord withEndpoint(String host, int rudpPort) {
    return new PeerRecord(ed25519Pub, host, rudpPort, role, lastSeenMs, icebridgeVersion);
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) return true;
    if (!(o instanceof PeerRecord)) return false;
    PeerRecord that = (PeerRecord) o;
    return Arrays.equals(ed25519Pub, that.ed25519Pub);
  }

  @Override
  public int hashCode() {
    return Arrays.hashCode(ed25519Pub);
  }
}
