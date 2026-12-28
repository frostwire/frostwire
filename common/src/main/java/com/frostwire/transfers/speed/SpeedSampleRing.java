/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import java.util.Arrays;

/**
 * Fixed-size ring of speed samples, one per time slot, each with four ints (average and peak,
 * download and upload: 16 bytes a slot). Slots are consecutive: putting a slot past the next one
 * fills the slots in between with {@link #NO_DATA}, so slot {@code s} always sits {@code newestSlot
 * - s} places behind the newest. When full, the oldest slot is overwritten.
 *
 * <p>Samples live in blocks of {@link #BLOCK_SLOTS} that are made when a speed above zero is
 * stored. A block of zeros takes no memory and all blocks without data share one array, so a
 * transfer that moves nothing costs about 1 KB, however long it is watched (GitHub #1726).
 *
 * <p>Not thread-safe: {@link TransferSpeedHistory} guards it.
 */
final class SpeedSampleRing {
  /** Value of a slot that has no measurement, e.g. while the app was asleep. */
  static final int NO_DATA = -1;

  /** Slots in a block: half an hour of 30 second samples. */
  static final int BLOCK_SLOTS = 60;

  private static final int DOWN = 0;
  private static final int UP = 1;
  private static final int PEAK_DOWN = 2;
  private static final int PEAK_UP = 3;
  private static final int FIELDS = 4;

  /** Memory one block takes, without the array header. */
  static final long BLOCK_BYTES = (long) BLOCK_SLOTS * FIELDS * Integer.BYTES;

  /** The block every stretch without data shares; never written to. */
  private static final int[] EMPTY_BLOCK = new int[BLOCK_SLOTS * FIELDS];

  static {
    Arrays.fill(EMPTY_BLOCK, NO_DATA);
  }

  private final int capacity;

  /** The samples; null is a block of zeros. */
  private final int[][] blocks;

  private int head;
  private int size;
  private long newestSlot;

  SpeedSampleRing(int capacity) {
    if (capacity < 1) {
      throw new IllegalArgumentException("capacity must be positive: " + capacity);
    }
    this.capacity = capacity;
    blocks = new int[(capacity + BLOCK_SLOTS - 1) / BLOCK_SLOTS][];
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
        Arrays.fill(blocks, null);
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
    int number = index / BLOCK_SLOTS;
    int[] block = blocks[number];
    boolean zeros = (avgDown | avgUp | maxDown | maxUp) == 0;
    if (block == null && zeros) {
      return;
    }
    if (block == null) {
      block = new int[BLOCK_SLOTS * FIELDS];
      blocks[number] = block;
    } else if (block == EMPTY_BLOCK) {
      block = EMPTY_BLOCK.clone();
      blocks[number] = block;
    }
    int at = index % BLOCK_SLOTS * FIELDS;
    block[at + DOWN] = avgDown;
    block[at + UP] = avgUp;
    block[at + PEAK_DOWN] = maxDown;
    block[at + PEAK_UP] = maxUp;
    if (index % BLOCK_SLOTS == BLOCK_SLOTS - 1 || index == capacity - 1) {
      blocks[number] = compact(block, at + FIELDS);
    }
  }

  /** A block that was just filled, without its memory when all its values are 0 or all NO_DATA. */
  private static int[] compact(int[] block, int length) {
    int first = block[0];
    if (first != 0 && first != NO_DATA) {
      return block;
    }
    for (int i = 1; i < length; i++) {
      if (block[i] != first) {
        return block;
      }
    }
    return first == 0 ? null : EMPTY_BLOCK;
  }

  private int read(int index, int field) {
    int[] block = blocks[index / BLOCK_SLOTS];
    return block == null ? 0 : block[index % BLOCK_SLOTS * FIELDS + field];
  }

  /** Memory the samples take now. */
  long storedBytes() {
    long bytes = 0;
    for (int[] block : blocks) {
      if (block != null && block != EMPTY_BLOCK) {
        bytes += BLOCK_BYTES;
      }
    }
    return bytes;
  }

  /**
   * Forgets the oldest samples until at most {@code maxBytes} are taken; their slots read {@link
   * #NO_DATA}. The block being filled always stays.
   */
  void trimTo(long maxBytes) {
    long bytes = storedBytes();
    int current = head / BLOCK_SLOTS;
    for (int i = 1; i < blocks.length && bytes > maxBytes; i++) {
      int number = (current + i) % blocks.length;
      if (blocks[number] != null && blocks[number] != EMPTY_BLOCK) {
        blocks[number] = EMPTY_BLOCK;
        bytes -= BLOCK_BYTES;
      }
    }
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
    return read(index, DOWN);
  }

  int up(int index) {
    return read(index, UP);
  }

  int peakDown(int index) {
    return read(index, PEAK_DOWN);
  }

  int peakUp(int index) {
    return read(index, PEAK_UP);
  }

  void clear() {
    size = 0;
    head = capacity - 1;
    Arrays.fill(blocks, null);
  }
}
