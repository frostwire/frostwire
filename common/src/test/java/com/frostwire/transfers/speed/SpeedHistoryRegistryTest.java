/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import java.lang.management.ManagementFactory;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class SpeedHistoryRegistryTest {

  @Test
  void observeCreatesOneHistoryPerKey() {
    SpeedHistoryRegistry<String> r = new SpeedHistoryRegistry<>();
    TransferSpeedHistory a = r.observe("a", 1_000, 0, 0, -1, -1, null);
    assertSame(a, r.observe("a", 2_000, 10, 0, -1, -1, null));
    assertNotNull(r.observe("b", 1_000, 0, 0, -1, -1, null));
    assertEquals(2, r.size());
    assertSame(a, r.get("a"));
    assertNull(r.get(null));
    assertNull(r.get("zzz"));
  }

  @Test
  void removedTransfersAreForgotten() {
    SpeedHistoryRegistry<String> r = new SpeedHistoryRegistry<>(10, 2);
    r.observe("a", 1, 0, 0, -1, -1, null);
    r.observe("b", 1, 0, 0, -1, -1, null);
    r.observe("c", 1, 0, 0, -1, -1, null);
    assertNotNull(r.remove("a"));
    assertNull(r.remove("a"));
    assertNull(r.remove(null));
    assertEquals(1, r.retainAll(Arrays.asList("c", "x")));
    assertEquals(1, r.size());
    assertNotNull(r.get("c"));
    r.clear();
    assertEquals(0, r.size());
  }

  @Test
  void sizesMustBePositive() {
    assertThrows(IllegalArgumentException.class, () -> new SpeedHistoryRegistry<String>(0, 1));
    assertThrows(IllegalArgumentException.class, () -> new SpeedHistoryRegistry<String>(1, 0));
  }

  /** GitHub #1726: each torrent took 315 KB from the start, 440 MB for 1,400 of them. */
  @Test
  void manyIdleTransfersTakeLittleMemory() {
    assumeTrue(ManagementFactory.getThreadMXBean() instanceof ThreadMXBean);
    ThreadMXBean threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();
    assumeTrue(threads.isThreadAllocatedMemorySupported());
    SpeedHistoryRegistry<Integer> r = new SpeedHistoryRegistry<>();
    long before = threads.getThreadAllocatedBytes(Thread.currentThread().threadId());
    for (int second = 1; second <= 60; second++) {
      for (int transfer = 0; transfer < 1_400; transfer++) {
        r.observe(transfer, second * 1_000L, 5_000, 7_000, 0, 0, null);
      }
    }
    long used = threads.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;
    assertTrue(used < 16L << 20, "1,400 idle transfers allocated " + used + " bytes");
  }

  /** Many busy transfers stay under the limit; short histories and the newest samples are kept. */
  @Test
  void busyTransfersForgetTheirOldestSamplesAtTheLimit() {
    long limit = 40 * SpeedSampleRing.BLOCK_BYTES;
    SpeedHistoryRegistry<Integer> r =
        new SpeedHistoryRegistry<>(TransferSpeedHistory.CAPACITY, 8, limit);
    int busy = 8;
    int slots = 20 * SpeedSampleRing.BLOCK_SLOTS;
    for (int slot = 0; slot <= slots; slot++) {
      long now = slot * TransferSpeedHistory.SAMPLE_MILLIS;
      for (int transfer = 0; transfer < busy; transfer++) {
        r.observe(transfer, now, slot * 30_000L, 0, 1_000, 0, null);
      }
      // Moves data only in the first half hour.
      r.observe(busy, now, Math.min(slot, 30) * 30_000L, 0, 0, 0, null);
    }
    long margin = SpeedHistoryRegistry.READINGS_PER_CHECK / SpeedSampleRing.BLOCK_SLOTS + busy + 1;
    assertTrue(
        r.storedBytes() <= limit + margin * SpeedSampleRing.BLOCK_BYTES, "" + r.storedBytes());
    assertTrue(r.storedBytes() < busy * 20 * SpeedSampleRing.BLOCK_BYTES);
    long end = slots * TransferSpeedHistory.SAMPLE_MILLIS;
    SpeedWindow newest = r.get(0).window(end - TransferSpeedHistory.SAMPLE_MILLIS, end, 1);
    assertEquals(1_000, newest.averageDown());
    SpeedWindow oldest = r.get(0).window(0, TransferSpeedHistory.SAMPLE_MILLIS, 1);
    assertEquals(0, oldest.totalDown());
    SpeedWindow kept = r.get(busy).window(0, TransferSpeedHistory.SAMPLE_MILLIS, 1);
    assertEquals(1_000, kept.averageDown());
  }
}
