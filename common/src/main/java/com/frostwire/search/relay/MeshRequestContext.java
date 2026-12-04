/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

/**
 * Process-wide accessor for the relay wiring needed to send mesh requests (e.g. TORRENT_FETCH
 * metadata) from download paths that have no direct reference to the transport — set once by the
 * relay stack bootstrap (desktop Initializer), read on transfer threads.
 *
 * <p>Fields are volatile for cross-thread visibility; all methods are null-safe so download paths
 * degrade to their direct fallback when the relay stack is not running.
 */
public final class MeshRequestContext {

  private static volatile DistributedSearchTransport transport;
  private static volatile IdentityKeys identity;

  private MeshRequestContext() {}

  /**
   * Publishes the relay wiring for later lookups; call it again with the new objects when the relay
   * stack is restarted, or with nulls to clear it.
   *
   * @param searchTransport the mesh transport, or null to clear
   * @param keys the local identity, or null to clear
   */
  public static void init(DistributedSearchTransport searchTransport, IdentityKeys keys) {
    transport = searchTransport;
    identity = keys;
  }

  /** Returns the mesh transport, or null when the relay stack is not running. */
  public static DistributedSearchTransport transport() {
    return transport;
  }

  /**
   * Returns the local identity used to sign mesh requests, or null when the relay stack is not
   * running.
   */
  public static IdentityKeys identity() {
    return identity;
  }

  /**
   * Returns true when both the transport and the identity are available, that is, when a mesh
   * request can be sent.
   */
  public static boolean isReady() {
    return transport != null && identity != null;
  }
}
