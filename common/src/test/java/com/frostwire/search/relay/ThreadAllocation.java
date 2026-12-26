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
final class ThreadAllocation {
  private ThreadAllocation() {}

  /**
   * Fails when the JVM does not count allocations. Two readings of -1 would otherwise look like no
   * allocation at all and pass any limit.
   */
  static long bytes() {
    com.sun.management.ThreadMXBean threads =
        (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
    assertTrue(
        threads.isThreadAllocatedMemorySupported() && threads.isThreadAllocatedMemoryEnabled(),
        "this JVM does not count allocations per thread");
    long bytes = threads.getThreadAllocatedBytes(Thread.currentThread().threadId());
    assertTrue(bytes >= 0, "allocation reading: " + bytes);
    return bytes;
  }
}
