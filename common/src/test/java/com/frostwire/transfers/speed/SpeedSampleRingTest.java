/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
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

  /** The ring reads the same as plain arrays would, over several turns and every kind of value. */
  @Test
  void readsBackWhatWasStoredWhateverTheMixOfZerosGapsAndSpeeds() {
    int capacity = 2 * SpeedSampleRing.BLOCK_SLOTS + 17;
    SpeedSampleRing ring = new SpeedSampleRing(capacity);
    Map<Long, Integer> expected = new HashMap<>();
    Random random = new Random(1726);
    long slot = 500;
    int kind = 0;
    for (int step = 0; step < 5_000; step++) {
      if (random.nextInt(70) == 0) {
        kind = random.nextInt(3);
      }
      long skipped = kind == 2 ? random.nextInt(100) : 0;
      for (long s = slot + 1; s <= slot + skipped; s++) {
        expected.put(s, SpeedSampleRing.NO_DATA);
      }
      slot += skipped + 1;
      int value = kind == 1 ? 1 + random.nextInt(1_000) : 0;
      ring.put(slot, value, value, value, value);
      expected.put(slot, value);
      for (long s = ring.oldestSlot(); s <= slot; s++) {
        int index = ring.indexOf(s);
        int want = expected.get(s);
        assertEquals(want, ring.down(index), "slot " + s + " at step " + step);
        assertEquals(want, ring.up(index));
        assertEquals(want, ring.peakDown(index));
        assertEquals(want, ring.peakUp(index));
      }
    }
  }

  @Test
  void zerosAndGapsTakeNoMemory() {
    int block = SpeedSampleRing.BLOCK_SLOTS;
    SpeedSampleRing ring = new SpeedSampleRing(4 * block);
    for (int s = 0; s < block; s++) {
      ring.put(s, 0, 0, 0, 0);
    }
    assertEquals(0, ring.storedBytes());
    ring.put(3L * block, 9, 0, 9, 0);
    assertEquals(SpeedSampleRing.BLOCK_BYTES, ring.storedBytes());
    assertEquals(SpeedSampleRing.NO_DATA, ring.down(ring.indexOf(block)));
    // A turn of zeros later the speed is overwritten and its memory is given back.
    for (int s = 3 * block + 1; s < 8 * block; s++) {
      ring.put(s, 0, 0, 0, 0);
    }
    assertEquals(0, ring.storedBytes());
  }

  @Test
  void trimmingForgetsTheOldestAndKeepsTheBlockBeingFilled() {
    int block = SpeedSampleRing.BLOCK_SLOTS;
    SpeedSampleRing ring = new SpeedSampleRing(3 * block);
    for (int s = 0; s < 3 * block + 5; s++) {
      ring.put(s, 7, 7, 7, 7);
    }
    ring.trimTo(2 * SpeedSampleRing.BLOCK_BYTES);
    assertEquals(2 * SpeedSampleRing.BLOCK_BYTES, ring.storedBytes());
    assertEquals(SpeedSampleRing.NO_DATA, ring.down(ring.indexOf(block)));
    assertEquals(7, ring.down(ring.indexOf(2L * block)));
    ring.trimTo(0);
    assertEquals(SpeedSampleRing.BLOCK_BYTES, ring.storedBytes());
    assertEquals(7, ring.down(ring.indexOf(3L * block + 4)));
    ring.put(3L * block + 5, 8, 8, 8, 8);
    assertEquals(8, ring.down(ring.indexOf(3L * block + 5)));
  }
}
