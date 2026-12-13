/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import java.util.Arrays;

/**
 * Fixed-size ring of speed samples, one per time slot, in four primitive int arrays (average and
 * peak, download and upload: 16 bytes a slot). Slots are consecutive: putting a slot past the next
 * one fills the slots in between with {@link #NO_DATA}, so slot {@code s} always sits {@code
 * newestSlot - s} places behind the newest. When full, the oldest slot is overwritten.
 *
 * <p>Not thread-safe: {@link TransferSpeedHistory} guards it.
 */
final class SpeedSampleRing {
  /** Value of a slot that has no measurement, e.g. while the app was asleep. */
  static final int NO_DATA = -1;

  private final int capacity;
  private final int[] down;
  private final int[] up;
  private final int[] peakDown;
  private final int[] peakUp;
  private int head;
  private int size;
  private long newestSlot;

  SpeedSampleRing(int capacity) {
    if (capacity < 1) {
      throw new IllegalArgumentException("capacity must be positive: " + capacity);
    }
    this.capacity = capacity;
    down = new int[capacity];
    up = new int[capacity];
    peakDown = new int[capacity];
    peakUp = new int[capacity];
    head = capacity - 1;
  }

  /**
   * Stores the sample of a slot. A slot older than the newest is dropped; the newest slot again is
   * overwritten; a later slot is appended after {@link #NO_DATA} fillers for any skipped slots.
   */
  void put(long slot, int avgDown, int avgUp, int maxDown, int maxUp) {
    if (size > 0) {
      if (slot < newestSlot) {
        return;
      }
      if (slot == newestSlot) {
        write(head, avgDown, avgUp, maxDown, maxUp);
        return;
      }
      long skipped = slot - newestSlot - 1;
      if (skipped >= capacity) {
        size = 0;
      } else {
        for (long i = 0; i < skipped; i++) {
          append(NO_DATA, NO_DATA, NO_DATA, NO_DATA);
        }
      }
    }
    append(avgDown, avgUp, maxDown, maxUp);
    newestSlot = slot;
  }

  private void append(int avgDown, int avgUp, int maxDown, int maxUp) {
    head = (head + 1) % capacity;
    write(head, avgDown, avgUp, maxDown, maxUp);
    if (size < capacity) {
      size++;
    }
  }

  private void write(int index, int avgDown, int avgUp, int maxDown, int maxUp) {
    down[index] = avgDown;
    up[index] = avgUp;
    peakDown[index] = maxDown;
    peakUp[index] = maxUp;
  }

  int capacity() {
    return capacity;
  }

  int size() {
    return size;
  }

  /** The newest slot stored; meaningless while {@link #size()} is 0. */
  long newestSlot() {
    return newestSlot;
  }

  /** The oldest slot still stored; meaningless while {@link #size()} is 0. */
  long oldestSlot() {
    return newestSlot - size + 1;
  }

  /** Array index of a slot, or -1 when the slot is not stored. */
  int indexOf(long slot) {
    if (size == 0 || slot > newestSlot || slot < oldestSlot()) {
      return -1;
    }
    int behind = (int) (newestSlot - slot);
    return Math.floorMod(head - behind, capacity);
  }

  int down(int index) {
    return down[index];
  }

  int up(int index) {
    return up[index];
  }

  int peakDown(int index) {
    return peakDown[index];
  }

  int peakUp(int index) {
    return peakUp[index];
  }

  void clear() {
    size = 0;
    head = capacity - 1;
    Arrays.fill(down, 0);
    Arrays.fill(up, 0);
    Arrays.fill(peakDown, 0);
    Arrays.fill(peakUp, 0);
  }
}
