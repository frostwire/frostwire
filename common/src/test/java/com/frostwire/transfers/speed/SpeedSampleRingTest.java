/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class SpeedSampleRingTest {

  @Test
  void storesConsecutiveSlotsInOrder() {
    SpeedSampleRing ring = new SpeedSampleRing(4);
    ring.put(10, 1, 2, 3, 4);
    ring.put(11, 5, 6, 7, 8);
    assertEquals(2, ring.size());
    assertEquals(10, ring.oldestSlot());
    assertEquals(11, ring.newestSlot());
    int i = ring.indexOf(11);
    assertEquals(5, ring.down(i));
    assertEquals(6, ring.up(i));
    assertEquals(7, ring.peakDown(i));
    assertEquals(8, ring.peakUp(i));
    assertEquals(-1, ring.indexOf(9));
    assertEquals(-1, ring.indexOf(12));
  }

  @Test
  void wrapsAroundAtSevenDaysOfSamples() {
    int capacity = TransferSpeedHistory.CAPACITY;
    assertEquals(20_160, capacity);
    SpeedSampleRing ring = new SpeedSampleRing(capacity);
    long first = 1_000_000;
    int extra = 37;
    for (int k = 0; k < capacity + extra; k++) {
      ring.put(first + k, k, k + 1, k + 2, k + 3);
    }
    assertEquals(capacity, ring.size());
    assertEquals(first + extra, ring.oldestSlot());
    assertEquals(first + capacity + extra - 1, ring.newestSlot());
    assertEquals(-1, ring.indexOf(first + extra - 1), "overwritten slot is gone");
    assertEquals(extra, ring.down(ring.indexOf(first + extra)));
    int newest = capacity + extra - 1;
    assertEquals(newest + 3, ring.peakUp(ring.indexOf(first + newest)));
    // every stored slot maps to its own value across the wrap point
    for (int k = extra; k < capacity + extra; k++) {
      assertEquals(k, ring.down(ring.indexOf(first + k)));
    }
  }

  @Test
  void skippedSlotsBecomeGaps() {
    SpeedSampleRing ring = new SpeedSampleRing(10);
    ring.put(0, 100, 100, 100, 100);
    ring.put(3, 200, 200, 200, 200);
    assertEquals(4, ring.size());
    assertEquals(SpeedSampleRing.NO_DATA, ring.down(ring.indexOf(1)));
    assertEquals(SpeedSampleRing.NO_DATA, ring.up(ring.indexOf(2)));
    assertEquals(200, ring.down(ring.indexOf(3)));
  }

  @Test
  void aGapLongerThanTheRingStartsOver() {
    SpeedSampleRing ring = new SpeedSampleRing(5);
    ring.put(0, 1, 1, 1, 1);
    ring.put(100, 2, 2, 2, 2);
    assertEquals(1, ring.size());
    assertEquals(100, ring.oldestSlot());
  }

  @Test
  void olderSlotsAreDroppedAndTheNewestIsOverwritten() {
    SpeedSampleRing ring = new SpeedSampleRing(5);
    ring.put(5, 1, 1, 1, 1);
    ring.put(4, 9, 9, 9, 9);
    assertEquals(1, ring.size());
    ring.put(5, 7, 7, 7, 7);
    assertEquals(1, ring.size());
    assertEquals(7, ring.down(ring.indexOf(5)));
  }

  @Test
  void clearEmptiesTheRing() {
    SpeedSampleRing ring = new SpeedSampleRing(3);
    ring.put(1, 1, 1, 1, 1);
    ring.clear();
    assertEquals(0, ring.size());
    assertEquals(-1, ring.indexOf(1));
  }

  @Test
  void capacityMustBePositive() {
    assertThrows(IllegalArgumentException.class, () -> new SpeedSampleRing(0));
  }
}
