/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.management.ManagementFactory;

/** Bytes allocated by the current thread, for tests that put a limit on them. */
public final class ThreadAllocation {
  private ThreadAllocation() {}

  /**
   * Fails when the JVM does not count allocations. Two readings of -1 would otherwise look like no
   * allocation at all and pass any limit.
   */
  public static long bytes() {
    com.sun.management.ThreadMXBean threads =
        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    assertTrue(
        threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled(),
        "this JVM does not count allocations per thread");
    long bytes = threads.getThreadAllocatedBytes(Thread.currentThread().threadId());
    assertTrue(bytes >= 0, "allocation reading: " + bytes);
    return bytes;
  }

  /** A call to measure. */
  public interface Measured {
    void run() throws Exception;
  }

  /**
   * The bytes {@code call} allocates: the least of several runs. The JVM now and then charges a
   * thread for much more than it asked for, which failed a test in CI with 328 KB for a call that
   * always takes 92 KB.
   */
  public static long least(Measured call) throws Exception {
    long least = Long.MAX_VALUE;
    for (int i = 0; i < 5; i++) {
      long before = bytes();
      call.run();
      least = Math.min(least, bytes() - before);
    }
    return least;
  }
}
