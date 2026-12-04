/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

/**
 * A single application payload received from a remote IceBridge peer, after mesh envelope demux.
 */
public final class InboundMessage {

  private final byte[] sourcePub;
  private final byte[] payload;
  private final long receivedMs;
  private final int protocolId;

  /**
   * Creates a message for the {@code SEARCH} protocol.
   *
   * @param sourcePub raw 32 byte key of the sending peer, or empty when unknown
   * @param payload bare application bytes (envelope already removed)
   * @param receivedMs wall-clock arrival time in milliseconds since the epoch
   */
  public InboundMessage(byte[] sourcePub, byte[] payload, long receivedMs) {
    this(
        sourcePub, payload, receivedMs, com.frostwire.search.relay.icebridge.MeshProtocolId.SEARCH);
  }

  /**
   * Creates a message.
   *
   * @param sourcePub raw 32 byte key of the sending peer, or empty when unknown
   * @param payload bare application bytes (envelope already removed)
   * @param receivedMs wall-clock arrival time in milliseconds since the epoch
   * @param protocolId mesh protocol id from the envelope, see {@code MeshProtocolId}
   */
  public InboundMessage(byte[] sourcePub, byte[] payload, long receivedMs, int protocolId) {
    this.sourcePub = sourcePub;
    this.payload = payload;
    this.receivedMs = receivedMs;
    this.protocolId = protocolId;
  }

  /** Returns the sender's raw 32 byte key, or an empty array when unknown; not copied. */
  public byte[] sourcePub() {
    return sourcePub;
  }

  /** Returns the application payload without the IBP1 header; not copied, never empty. */
  public byte[] payload() {
    return payload;
  }

  /** Returns when the message was queued, in milliseconds since the epoch. */
  public long receivedMs() {
    return receivedMs;
  }

  /** Returns the mesh protocol id the payload was framed with, see {@code MeshProtocolId}. */
  public int protocolId() {
    return protocolId;
  }
}
