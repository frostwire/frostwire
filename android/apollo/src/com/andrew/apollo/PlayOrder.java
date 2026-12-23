/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import java.util.BitSet;
import java.util.Random;

/**
 * The order a shuffled play queue plays in: an array of queue positions, first to play first, that
 * holds every position once. The methods return a new array and never change the one they get.
 */
final class PlayOrder {

  private PlayOrder() {}

  /** A random order of {@code size} songs that starts with {@code current}. */
  static int[] shuffledFrom(int current, int size, Random random) {
    final int[] order = new int[size];
    order[0] = current;
    for (int i = 0, j = 1; i < size; i++) {
      if (i != current) {
        order[j++] = i;
      }
    }
    for (int i = size - 1; i > 1; i--) {
      final int j = 1 + random.nextInt(i);
      final int swap = order[i];
      order[i] = order[j];
      order[j] = swap;
    }
    return order;
  }

  /**
   * {@code order} once {@code count} songs were inserted at queue position {@code at}. They all
   * play after {@code current}, a position before {@code at}: right after it and in queue order
   * when {@code next}, else at random places. The other songs keep their order.
   */
  static int[] withAdded(int[] order, int current, int at, int count, boolean next, Random random) {
    final int[] added = new int[count];
    for (int i = 0; i < count; i++) {
      final int j = next ? i : random.nextInt(i + 1);
      added[i] = added[j];
      added[j] = at + i;
    }
    final int[] merged = new int[order.length + count];
    final int afterCurrent = placeOf(current, order) + 1;
    int fromOrder = 0;
    int fromAdded = 0;
    for (int i = 0; i < merged.length; i++) {
      final boolean takeAdded =
          i >= afterCurrent
              && fromAdded < count
              && (next || random.nextInt(merged.length - i) < count - fromAdded);
      if (takeAdded) {
        merged[i] = added[fromAdded++];
      } else {
        final int position = order[fromOrder++];
        merged[i] = position < at ? position : position + count;
      }
    }
    return merged;
  }

  /** {@code order} once the songs at the queue positions {@code doomed} were removed. */
  static int[] without(int[] order, BitSet doomed) {
    final int[] newPosition = new int[order.length];
    int kept = 0;
    for (int i = 0; i < order.length; i++) {
      newPosition[i] = kept;
      if (!doomed.get(i)) {
        kept++;
      }
    }
    final int[] left = new int[kept];
    int size = 0;
    for (int position : order) {
      if (!doomed.get(position)) {
        left[size++] = newPosition[position];
      }
    }
    return left;
  }

  /** {@code order} with the song that plays at place {@code from} at place {@code to} instead. */
  static int[] withMoved(int[] order, int from, int to) {
    final int[] moved = new int[order.length];
    for (int i = 0; i < order.length; i++) {
      moved[positionAfterMove(i, from, to)] = order[i];
    }
    return moved;
  }

  /** Where the song at {@code position} is once the one at {@code from} was moved to {@code to}. */
  static int positionAfterMove(int position, int from, int to) {
    if (position == from) {
      return to;
    }
    if (from < position && position <= to) {
      return position - 1;
    }
    return to <= position && position < from ? position + 1 : position;
  }

  /**
   * Where the song at {@code from} must be moved to, to be right after the one at {@code neighbor},
   * or right before it.
   */
  static int positionNextTo(int from, int neighbor, boolean after) {
    if (from < neighbor) {
      return after ? neighbor : neighbor - 1;
    }
    return after ? neighbor + 1 : neighbor;
  }

  /** Where in {@code order} the song at queue position {@code position} plays. */
  static int placeOf(int position, int[] order) {
    int place = 0;
    while (order[place] != position) {
      place++;
    }
    return place;
  }
}
