/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

/**
 * Turns frequent readings of a transfer's cumulative byte counters into one sample per time slot:
 * the average speed over the slot (bytes received in it divided by the time measured in it) and the
 * highest speed read during it. Slots are aligned to the wall clock ({@code time / slotMillis}).
 *
 * <p>The bytes between two readings are split across the slots the interval covers in proportion to
 * time. A gap between readings longer than {@code maxGapMillis} (the machine slept, the sampler
 * stalled) is not spread over the gap: those slots stay {@link SpeedSampleRing#NO_DATA}. A counter
 * that goes down (a recheck, a restart of the torrent) counts as no traffic and becomes the new
 * baseline.
 *
 * <p>Not thread-safe: {@link TransferSpeedHistory} guards it.
 */
final class SpeedAccumulator {
  private final long slotMillis;
  private final long maxGapMillis;
  private final SpeedSampleRing ring;

  private boolean hasBaseline;
  private long lastTime;
  private long lastDown;
  private long lastUp;

  private long slot;
  private double accDown;
  private double accUp;
  private long accMillis;
  private long maxDown;
  private long maxUp;

  SpeedAccumulator(long slotMillis, long maxGapMillis, SpeedSampleRing ring) {
    if (slotMillis < 1 || maxGapMillis < 1) {
      throw new IllegalArgumentException("slot and gap must be positive");
    }
    this.slotMillis = slotMillis;
    this.maxGapMillis = maxGapMillis;
    this.ring = ring;
  }

  /**
   * Adds one reading.
   *
   * @param now when it was taken, milliseconds since the epoch
   * @param totalDown the transfer's cumulative bytes received
   * @param totalUp the transfer's cumulative bytes sent
   * @param rateDown the current download rate in bytes per second as the engine reports it, or a
   *     negative value to use the rate between this reading and the previous one
   * @param rateUp the same for upload
   */
  void observe(long now, long totalDown, long totalUp, long rateDown, long rateUp) {
    if (!hasBaseline) {
      rebase(now, totalDown, totalUp);
      return;
    }
    long dt = now - lastTime;
    if (dt == 0) {
      return;
    }
    if (dt < 0 || dt > maxGapMillis) {
      // The clock went back, or nothing was read for too long: close what we have, start over.
      flush();
      rebase(now, totalDown, totalUp);
      return;
    }
    long deltaDown = Math.max(0, totalDown - lastDown);
    long deltaUp = Math.max(0, totalUp - lastUp);
    long t = lastTime;
    while (t < now) {
      long s = Math.floorDiv(t, slotMillis);
      if (s != slot) {
        flush();
        slot = s;
      }
      long end = Math.min(now, (s + 1) * slotMillis);
      double share = (end - t) / (double) dt;
      accDown += deltaDown * share;
      accUp += deltaUp * share;
      accMillis += end - t;
      t = end;
    }
    long nowSlot = Math.floorDiv(now, slotMillis);
    if (nowSlot != slot) {
      flush();
      slot = nowSlot;
    }
    // The engine's rate is what it measured just now, so it belongs to the slot now is in.
    maxDown = Math.max(maxDown, rateDown >= 0 ? rateDown : deltaDown * 1000 / dt);
    maxUp = Math.max(maxUp, rateUp >= 0 ? rateUp : deltaUp * 1000 / dt);
    lastTime = now;
    lastDown = totalDown;
    lastUp = totalUp;
  }

  private void rebase(long now, long totalDown, long totalUp) {
    hasBaseline = true;
    lastTime = now;
    lastDown = totalDown;
    lastUp = totalUp;
    slot = Math.floorDiv(now, slotMillis);
    resetSlot();
  }

  /** Writes the slot being filled into the ring, if anything was measured in it. */
  private void flush() {
    if (accMillis > 0) {
      int avgDown = clamp(accDown * 1000 / accMillis);
      int avgUp = clamp(accUp * 1000 / accMillis);
      ring.put(
          slot, avgDown, avgUp, Math.max(avgDown, clamp(maxDown)), Math.max(avgUp, clamp(maxUp)));
    }
    resetSlot();
  }

  private void resetSlot() {
    accDown = 0;
    accUp = 0;
    accMillis = 0;
    maxDown = 0;
    maxUp = 0;
  }

  /** Whether the slot being filled has measured time, so {@link #partialSlot()} means something. */
  boolean hasPartial() {
    return accMillis > 0;
  }

  /** The slot being filled. */
  long partialSlot() {
    return slot;
  }

  /** Milliseconds measured so far in the slot being filled. */
  long partialMillis() {
    return accMillis;
  }

  /** Average download speed so far in the slot being filled; 0 when nothing was measured. */
  int partialDown() {
    return accMillis > 0 ? clamp(accDown * 1000 / accMillis) : 0;
  }

  /** Average upload speed so far in the slot being filled; 0 when nothing was measured. */
  int partialUp() {
    return accMillis > 0 ? clamp(accUp * 1000 / accMillis) : 0;
  }

  /** Highest download speed so far in the slot being filled, never below its average. */
  int partialPeakDown() {
    return Math.max(partialDown(), clamp(maxDown));
  }

  /** Highest upload speed so far in the slot being filled, never below its average. */
  int partialPeakUp() {
    return Math.max(partialUp(), clamp(maxUp));
  }

  /** Bytes per second as an int sample: rounded, never negative, at most {@code MAX_VALUE}. */
  static int clamp(double bytesPerSecond) {
    if (!(bytesPerSecond > 0)) {
      return 0;
    }
    if (bytesPerSecond >= Integer.MAX_VALUE) {
      return Integer.MAX_VALUE;
    }
    return (int) Math.round(bytesPerSecond);
  }
}
