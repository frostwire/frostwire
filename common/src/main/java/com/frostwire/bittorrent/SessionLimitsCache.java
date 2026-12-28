/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * A copy of the session's {@link SessionLimits} that is read once, off the UI thread, and kept
 * current by the setters that change them, so reading it never calls into libtorrent (the way
 * BTEngine's cached paused state works).
 *
 * <p>Thread-safe. {@link #get()} before the first {@link #refresh()} reads from the session on the
 * calling thread, as the Options window used to do, rather than returning made-up values.
 */
final class SessionLimitsCache {
  private final Supplier<SessionLimits> reader;
  private volatile SessionLimits limits;
  private int changes;

  SessionLimitsCache(Supplier<SessionLimits> reader) {
    this.reader = reader;
  }

  /** The limits. Does not call the session once {@link #refresh()} has run. */
  SessionLimits get() {
    SessionLimits current = limits;
    return current != null ? current : read();
  }

  /** Reads the session again. Blocks on libtorrent's session thread: never call it on the EDT. */
  void refresh() {
    read();
  }

  /**
   * Reads and stores the limits without holding the lock during the read, which can take seconds. A
   * change made meanwhile may be missing from what was read, so it is read again.
   */
  private SessionLimits read() {
    while (true) {
      int before;
      synchronized (this) {
        before = changes;
      }
      SessionLimits current = reader.get();
      synchronized (this) {
        if (before == changes) {
          limits = current;
          return current;
        }
      }
    }
  }

  /**
   * Applies a change that was just made to the session. Nothing to update before the first read:
   * that read will see the change, or is repeated if it had already begun.
   */
  synchronized void update(UnaryOperator<SessionLimits> change) {
    changes++;
    SessionLimits current = limits;
    if (current != null) {
      limits = change.apply(current);
    }
  }
}
