/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SpeedAccumulatorTest {
  private static final long SLOT = TransferSpeedHistory.SAMPLE_MILLIS;
  private static final long T0 = 1_700_000_010_000L - (1_700_000_010_000L % SLOT);

  private final SpeedSampleRing ring = new SpeedSampleRing(100);
  private final SpeedAccumulator acc = new SpeedAccumulator(SLOT, 2 * SLOT, ring);

  @Test
  void averageIsBytesOverElapsedTime() {
    long total = 0;
    acc.observe(T0, 0, 0, -1, -1);
    // 1000 B/s for 30 seconds, one reading a second
    for (int s = 1; s <= 30; s++) {
      total += 1000;
      acc.observe(T0 + s * 1000L, total, total / 2, -1, -1);
    }
    assertEquals(1, ring.size());
    int i = ring.indexOf(T0 / SLOT);
    assertEquals(1000, ring.down(i));
    assertEquals(500, ring.up(i));
  }

  @Test
  void peakIsTheHighestReadingInTheSlot() {
    acc.observe(T0, 0, 0, -1, -1);
    acc.observe(T0 + 10_000, 10_000, 0, 500, 0);
    acc.observe(T0 + 20_000, 20_000, 0, 9_000, 0);
    acc.observe(T0 + 29_000, 30_000, 0, 700, 0);
    acc.observe(T0 + 31_000, 30_000, 0, 0, 0);
    int i = ring.indexOf(T0 / SLOT);
    assertEquals(9_000, ring.peakDown(i));
    // avg = 30000 bytes over 30 s measured in the slot (the 2 s spanning the edge split 1/1)
    assertEquals(1000, ring.down(i));
  }

  @Test
  void peakIsNeverBelowAverage() {
    acc.observe(T0, 0, 0, -1, -1);
    acc.observe(T0 + 15_000, 30_000, 0, 10, 0);
    acc.observe(T0 + 30_000, 60_000, 0, 10, 0);
    int i = ring.indexOf(T0 / SLOT);
    assertEquals(2000, ring.down(i));
    assertEquals(2000, ring.peakDown(i));
  }

  @Test
  void derivedPeakComesFromCounterDeltas() {
    acc.observe(T0, 0, 0, -1, -1);
    acc.observe(T0 + 1_000, 5_000, 0, -1, -1);
    acc.observe(T0 + 29_000, 5_000, 0, -1, -1);
    acc.observe(T0 + 30_000, 5_000, 0, -1, -1);
    int i = ring.indexOf(T0 / SLOT);
    assertEquals(5_000, ring.peakDown(i));
    assertEquals(167, ring.down(i)); // 5000 / 30 s
  }

  @Test
  void anIntervalAcrossTheSlotEdgeIsSplitByTime() {
    acc.observe(T0 + 25_000, 0, 0, -1, -1);
    // 10 s interval, 5 s in each slot, 10000 bytes: 5000 each
    acc.observe(T0 + 35_000, 10_000, 0, -1, -1);
    acc.observe(T0 + 60_000, 10_000, 0, -1, -1);
    assertEquals(2, ring.size());
    assertEquals(1000, ring.down(ring.indexOf(T0 / SLOT)));
    assertEquals(167, ring.down(ring.indexOf(T0 / SLOT + 1))); // 5000 B over 30 s
  }

  @Test
  void aLongGapLeavesNoData() {
    acc.observe(T0, 0, 0, -1, -1);
    acc.observe(T0 + 10_000, 10_000, 0, -1, -1);
    // asleep for 10 minutes: the bytes counted across the gap are not spread over it
    acc.observe(T0 + 610_000, 999_999, 0, -1, -1);
    acc.observe(T0 + 640_000, 1_029_999, 0, -1, -1);
    acc.observe(T0 + 660_000, 1_029_999, 0, -1, -1);
    assertEquals(1000, ring.down(ring.indexOf(T0 / SLOT)));
    assertEquals(SpeedSampleRing.NO_DATA, ring.down(ring.indexOf(T0 / SLOT + 5)));
    long slot = (T0 + 610_000) / SLOT;
    // 20 s measured in it (610..630): 20000 of the 30000 bytes, 1000 B/s
    assertEquals(1000, ring.down(ring.indexOf(slot)));
  }

  @Test
  void aCounterThatGoesDownCountsAsNoTraffic() {
    acc.observe(T0, 50_000, 0, -1, -1);
    acc.observe(T0 + 15_000, 10, 0, -1, -1);
    acc.observe(T0 + 30_000, 30_010, 0, -1, -1);
    int i = ring.indexOf(T0 / SLOT);
    assertEquals(1000, ring.down(i));
  }

  @Test
  void theClockGoingBackStartsOver() {
    acc.observe(T0 + 10_000, 0, 0, -1, -1);
    acc.observe(T0 + 20_000, 10_000, 0, -1, -1);
    acc.observe(T0 + 5_000, 10_000, 0, -1, -1);
    assertEquals(1, ring.size());
    assertFalse(acc.hasPartial());
  }

  @Test
  void partialSlotIsReadable() {
    acc.observe(T0, 0, 0, -1, -1);
    assertFalse(acc.hasPartial());
    acc.observe(T0 + 5_000, 10_000, 5_000, 4_000, 3_000);
    assertTrue(acc.hasPartial());
    assertEquals(T0 / SLOT, acc.partialSlot());
    assertEquals(5_000, acc.partialMillis());
    assertEquals(2_000, acc.partialDown());
    assertEquals(1_000, acc.partialUp());
    assertEquals(4_000, acc.partialPeakDown());
    assertEquals(3_000, acc.partialPeakUp());
  }

  @Test
  void sameTimeReadingIsIgnored() {
    acc.observe(T0, 0, 0, -1, -1);
    acc.observe(T0, 999, 0, -1, -1);
    assertFalse(acc.hasPartial());
  }

  @Test
  void clampKeepsSamplesInIntRange() {
    assertEquals(0, SpeedAccumulator.clamp(-5));
    assertEquals(0, SpeedAccumulator.clamp(Double.NaN));
    assertEquals(Integer.MAX_VALUE, SpeedAccumulator.clamp(1e12));
    assertEquals(3, SpeedAccumulator.clamp(2.5));
  }
}
