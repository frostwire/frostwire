/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

/**
 * A (host, port) pair representing a FrostWire peer discovered via BEP 5 rendezvous. The
 * placeholder pubkey derived from this pair is what the local directory uses as the key until the
 * real pubkey is learned from a request signature.
 */
public final class DiscoveredEndpoint {
  /** IP address or host name as reported by the DHT; not validated or resolved. */
  public final String host;

  /** TCP port the peer announced, 1 to 65535 for endpoints produced by the DHT source. */
  public final int port;

  /**
   * True for endpoints that are worth trying before the crowd: the dedicated bootstrap/forwarder
   * servers, hosts we already verified, built-in seeds and peers on our own LAN. A discovery pass
   * probes these first and retries them sooner after a failure.
   */
  public final boolean preferred;

  /**
   * Creates a non-preferred endpoint.
   *
   * @param host IP address or host name
   * @param port port number
   */
  public DiscoveredEndpoint(String host, int port) {
    this(host, port, false);
  }

  /**
   * Creates an endpoint.
   *
   * @param host IP address or host name
   * @param port port number
   * @param preferred whether discovery should probe it before the crowd (see {@link #preferred})
   */
  public DiscoveredEndpoint(String host, int port, boolean preferred) {
    this.host = host;
    this.port = port;
    this.preferred = preferred;
  }

  @Override
  public String toString() {
    return "DiscoveredEndpoint{" + host + ":" + port + (preferred ? " preferred" : "") + "}";
  }
}
