/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.udp;

import java.util.Arrays;

/**
 * Application payload carried by rUDP {@link RudpPacket.Type#RELAY} packets for multi-hop mesh
 * delivery between IceBridge nodes.
 *
 * <pre>
 *   sourcePub (32) | targetPub (32) | hopTtl (1) | appPayload...
 * </pre>
 *
 * <p>{@code sourcePub} must match the authenticated rUDP session of the immediate sender
 * (anti-spoof). {@code hopTtl} is decremented at each intermediate forwarder when the target is not
 * in the local registry.
 */
public final class RelayFrame {

  /**
   * Size in bytes of the RELAY header: 32 byte source key, 32 byte target key and 1 TTL byte (65).
   */
  public static final int HEADER_LENGTH = 32 + 32 + 1;

  /**
   * Default hop budget for mesh multi-hop delivery (kept small vs amplification). Prefer live value
   * from {@link com.frostwire.search.relay.icebridge.IceBridgeTopology#meshHopTtl()}.
   */
  public static final int DEFAULT_HOP_TTL =
      com.frostwire.search.relay.icebridge.IceBridgeTopology.DEFAULT_MESH_HOP_TTL;

  /**
   * Max application payload inside a RELAY frame so the whole frame fits a single rUDP datagram
   * without fragmentation (header + app &lt;= 1024).
   */
  public static final int MAX_APP_PAYLOAD = RudpPacket.MAX_FRAGMENT_PAYLOAD - HEADER_LENGTH;

  private final byte[] sourcePub;
  private final byte[] targetPub;
  private final int hopTtl;
  private final byte[] appPayload;

  private RelayFrame(byte[] sourcePub, byte[] targetPub, int hopTtl, byte[] appPayload) {
    this.sourcePub = sourcePub;
    this.targetPub = targetPub;
    this.hopTtl = hopTtl;
    this.appPayload = appPayload;
  }

  /**
   * Returns a copy of the raw 32 byte Ed25519 key of the node that originated the frame; the
   * receiver checks it equals the key of the authenticated session the frame arrived on.
   */
  public byte[] sourcePub() {
    return sourcePub.clone();
  }

  /** Returns a copy of the raw 32 byte Ed25519 key of the node the payload is addressed to. */
  public byte[] targetPub() {
    return targetPub.clone();
  }

  /**
   * Returns the number of additional forwarding hops left, 0 to 255; a node that is not the target
   * never forwards a frame whose TTL is 0.
   */
  public int hopTtl() {
    return hopTtl;
  }

  /** Returns a copy of the opaque application bytes (an IBP1 envelope), never empty. */
  public byte[] appPayload() {
    return appPayload.clone();
  }

  /**
   * Serializes a frame as {@code sourcePub(32) | targetPub(32) | hopTtl(1) | appPayload}.
   *
   * @param sourcePub originator's raw Ed25519 key, exactly 32 bytes
   * @param targetPub destination's raw Ed25519 key, exactly 32 bytes
   * @param hopTtl hop budget, clamped into 0..255
   * @param appPayload opaque payload, 1 to {@link #MAX_APP_PAYLOAD} bytes
   * @return the wire bytes, {@link #HEADER_LENGTH} plus the payload length
   * @throws IllegalArgumentException if a key is not 32 bytes or the payload is empty or too large
   */
  public static byte[] encode(byte[] sourcePub, byte[] targetPub, int hopTtl, byte[] appPayload) {
    if (sourcePub == null || sourcePub.length != 32) {
      throw new IllegalArgumentException("sourcePub must be 32 bytes");
    }
    if (targetPub == null || targetPub.length != 32) {
      throw new IllegalArgumentException("targetPub must be 32 bytes");
    }
    if (appPayload == null || appPayload.length == 0) {
      throw new IllegalArgumentException("appPayload must be non-empty");
    }
    if (appPayload.length > MAX_APP_PAYLOAD) {
      throw new IllegalArgumentException(
          "appPayload exceeds RELAY max " + MAX_APP_PAYLOAD + " bytes");
    }
    int ttl = Math.max(0, Math.min(255, hopTtl));
    byte[] out = new byte[HEADER_LENGTH + appPayload.length];
    System.arraycopy(sourcePub, 0, out, 0, 32);
    System.arraycopy(targetPub, 0, out, 32, 32);
    out[64] = (byte) ttl;
    System.arraycopy(appPayload, 0, out, HEADER_LENGTH, appPayload.length);
    return out;
  }

  /**
   * Parses the payload of a RELAY packet.
   *
   * @param wire bytes laid out as in {@link #encode}
   * @return the parsed frame
   * @throws IllegalArgumentException if the bytes are not longer than the header or the application
   *     part exceeds {@link #MAX_APP_PAYLOAD}
   */
  public static RelayFrame decode(byte[] wire) {
    if (wire == null || wire.length <= HEADER_LENGTH) {
      throw new IllegalArgumentException("relay frame too short");
    }
    if (wire.length - HEADER_LENGTH > MAX_APP_PAYLOAD) {
      throw new IllegalArgumentException("relay app payload too large");
    }
    byte[] sourcePub = Arrays.copyOfRange(wire, 0, 32);
    byte[] targetPub = Arrays.copyOfRange(wire, 32, 64);
    int hopTtl = wire[64] & 0xFF;
    byte[] app = Arrays.copyOfRange(wire, HEADER_LENGTH, wire.length);
    return new RelayFrame(sourcePub, targetPub, hopTtl, app);
  }
}
