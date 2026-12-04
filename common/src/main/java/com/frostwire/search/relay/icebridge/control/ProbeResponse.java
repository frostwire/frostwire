/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge.control;

/**
 * Data of a {@code POST /probe} answer. {@code state}: {@code none}, {@code pending}, {@code
 * established}.
 */
public final class ProbeResponse {

  /** Handshake progress: {@code none}, {@code pending} or {@code established}. */
  public String state;

  /** Authenticated Ed25519 key, base64url without padding. Only present when established. */
  public String pub;

  /** Creates an empty response for JSON deserialization. */
  public ProbeResponse() {}

  /**
   * Creates a response.
   *
   * @param state {@code none}, {@code pending} or {@code established}
   * @param pub authenticated key in base64url, null unless established
   */
  public ProbeResponse(String state, String pub) {
    this.state = state;
    this.pub = pub;
  }
}
