/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks whether this node has received unsolicited inbound connections, which is the simplest
 * empirical NAT traversal indicator.
 *
 * <p>A node is "connectable" if it has received at least one incoming rUDP packet from a peer that
 * it did not recently initiate a connection to. This is set by the rUDP session manager when it
 * receives a HELLO from an address that has no existing outbound session.
 *
 * <p>The flag is sticky — once connectable, always connectable for the session. NAT state rarely
 * changes mid-session without the user switching networks, in which case the app restarts anyway.
 */
public final class ConnectivityDetector {

  private static final ConnectivityDetector INSTANCE = new ConnectivityDetector();

  private final AtomicBoolean connectable = new AtomicBoolean(false);

  /** Returns the process-wide detector. */
  public static ConnectivityDetector instance() {
    return INSTANCE;
  }

  private ConnectivityDetector() {}

  /**
   * Returns true once an unsolicited inbound packet has been seen this session, meaning the node is
   * reachable from outside its NAT. Thread-safe.
   */
  public boolean isConnectable() {
    return connectable.get();
  }

  /** Records that an unsolicited inbound packet arrived. Thread-safe and idempotent. */
  public void markConnectable() {
    connectable.set(true);
  }

  /**
   * Clears the connectable flag. Not called by production code in this module; used by tests to
   * isolate the shared singleton.
   */
  public void reset() {
    connectable.set(false);
  }
}
