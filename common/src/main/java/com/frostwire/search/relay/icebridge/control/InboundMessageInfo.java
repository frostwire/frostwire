/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

/** JSON representation of an {@link InboundMessage} returned by {@code GET /poll}. */
public final class InboundMessageInfo {

  /** Sender's 32 byte key, base64url without padding; empty when unknown. */
  @SuppressWarnings("unused")
  public final String sourcePub;

  /** Application payload, base64url without padding. */
  @SuppressWarnings("unused")
  public final String payload;

  /** Arrival time in milliseconds since the epoch. */
  @SuppressWarnings("unused")
  public final long receivedMs;

  /** Mesh protocol id of the payload, see {@code MeshProtocolId}. */
  @SuppressWarnings("unused")
  public final int protocolId;

  /**
   * Creates the JSON view of a {@code SEARCH} message.
   *
   * @param sourcePub sender key, base64url without padding
   * @param payload application bytes, base64url without padding
   * @param receivedMs arrival time in milliseconds since the epoch
   */
  public InboundMessageInfo(String sourcePub, String payload, long receivedMs) {
    this(
        sourcePub, payload, receivedMs, com.frostwire.search.relay.icebridge.MeshProtocolId.SEARCH);
  }

  /**
   * Creates the JSON view of a message.
   *
   * @param sourcePub sender key, base64url without padding
   * @param payload application bytes, base64url without padding
   * @param receivedMs arrival time in milliseconds since the epoch
   * @param protocolId mesh protocol id, see {@code MeshProtocolId}
   */
  public InboundMessageInfo(String sourcePub, String payload, long receivedMs, int protocolId) {
    this.sourcePub = sourcePub;
    this.payload = payload;
    this.receivedMs = receivedMs;
    this.protocolId = protocolId;
  }
}
