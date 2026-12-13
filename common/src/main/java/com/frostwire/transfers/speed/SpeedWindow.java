/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import java.util.Collections;
import java.util.List;

/**
 * An immutable copy of a transfer's speed history between two times, ready to draw: points in time
 * order, each one or more consecutive samples merged (average of their averages, highest of their
 * peaks), plus totals over the whole window and the event markers in it. Speeds are in bytes per
 * second; a point without a measurement has {@link #NO_DATA} values.
 *
 * <p>Made by {@link TransferSpeedHistory#window(long, long, int)}.
 */
public final class SpeedWindow {
  /** Speed value of a point with no measurement (the app was asleep, or not sampling yet). */
  public static final int NO_DATA = SpeedSampleRing.NO_DATA;

  private final long fromMillis;
  private final long toMillis;
  private final long pointMillis;
  private final long[] times;
  private final int[] down;
  private final int[] up;
  private final int[] peakDown;
  private final int[] peakUp;
  private final double averageDown;
  private final double averageUp;
  private final int maxPeakDown;
  private final int maxPeakUp;
  private final long totalDown;
  private final long totalUp;
  private final int measuredPoints;
  private final List<SpeedMarker> markers;

  SpeedWindow(
      long fromMillis,
      long toMillis,
      long pointMillis,
      long[] times,
      int[] down,
      int[] up,
      int[] peakDown,
      int[] peakUp,
      double averageDown,
      double averageUp,
      long totalDown,
      long totalUp,
      List<SpeedMarker> markers) {
    this.fromMillis = fromMillis;
    this.toMillis = toMillis;
    this.pointMillis = pointMillis;
    this.times = times;
    this.down = down;
    this.up = up;
    this.peakDown = peakDown;
    this.peakUp = peakUp;
    this.averageDown = averageDown;
    this.averageUp = averageUp;
    this.totalDown = totalDown;
    this.totalUp = totalUp;
    this.markers = Collections.unmodifiableList(markers);
    int maxD = 0;
    int maxU = 0;
    int measured = 0;
    for (int i = 0; i < times.length; i++) {
      if (down[i] != NO_DATA) {
        measured++;
        maxD = Math.max(maxD, peakDown[i]);
        maxU = Math.max(maxU, peakUp[i]);
      }
    }
    this.maxPeakDown = maxD;
    this.maxPeakUp = maxU;
    this.measuredPoints = measured;
  }

  /**
   * Start of the requested window.
   *
   * @return milliseconds since the epoch
   */
  public long fromMillis() {
    return fromMillis;
  }

  /**
   * End of the requested window (exclusive).
   *
   * @return milliseconds since the epoch
   */
  public long toMillis() {
    return toMillis;
  }

  /**
   * How much time each point covers: the sample length times the samples merged into a point.
   *
   * @return milliseconds
   */
  public long pointMillis() {
    return pointMillis;
  }

  /**
   * Number of points, measured or not.
   *
   * @return the point count, 0 when the window holds no history
   */
  public int size() {
    return times.length;
  }

  /**
   * Whether no point in the window has a measurement.
   *
   * @return true when there is nothing to draw
   */
  public boolean isEmpty() {
    return measuredPoints == 0;
  }

  /**
   * Start time of a point.
   *
   * @param i point index, 0 to {@link #size()} - 1
   * @return milliseconds since the epoch
   */
  public long timeMillis(int i) {
    return times[i];
  }

  /**
   * Whether a point has a measurement.
   *
   * @param i point index
   * @return false for a gap
   */
  public boolean hasData(int i) {
    return down[i] != NO_DATA;
  }

  /**
   * Average download speed of a point.
   *
   * @param i point index
   * @return bytes per second, or {@link #NO_DATA}
   */
  public int down(int i) {
    return down[i];
  }

  /**
   * Average upload speed of a point.
   *
   * @param i point index
   * @return bytes per second, or {@link #NO_DATA}
   */
  public int up(int i) {
    return up[i];
  }

  /**
   * Highest download speed read during a point.
   *
   * @param i point index
   * @return bytes per second, or {@link #NO_DATA}
   */
  public int peakDown(int i) {
    return peakDown[i];
  }

  /**
   * Highest upload speed read during a point.
   *
   * @param i point index
   * @return bytes per second, or {@link #NO_DATA}
   */
  public int peakUp(int i) {
    return peakUp[i];
  }

  /**
   * Average download speed over the measured part of the window.
   *
   * @return bytes per second, 0 when nothing was measured
   */
  public double averageDown() {
    return averageDown;
  }

  /**
   * Average upload speed over the measured part of the window.
   *
   * @return bytes per second, 0 when nothing was measured
   */
  public double averageUp() {
    return averageUp;
  }

  /**
   * Highest download speed read in the window.
   *
   * @return bytes per second, 0 when nothing was measured
   */
  public int maxPeakDown() {
    return maxPeakDown;
  }

  /**
   * Highest upload speed read in the window.
   *
   * @return bytes per second, 0 when nothing was measured
   */
  public int maxPeakUp() {
    return maxPeakUp;
  }

  /**
   * The largest value a graph of this window must fit, peaks included.
   *
   * @return bytes per second, 0 when nothing was measured
   */
  public int maxValue() {
    return Math.max(maxPeakDown, maxPeakUp);
  }

  /**
   * Bytes received during the window, from the sample averages.
   *
   * @return bytes
   */
  public long totalDown() {
    return totalDown;
  }

  /**
   * Bytes sent during the window, from the sample averages.
   *
   * @return bytes
   */
  public long totalUp() {
    return totalUp;
  }

  /**
   * The events that happened during the window, oldest first.
   *
   * @return an unmodifiable list
   */
  public List<SpeedMarker> markers() {
    return markers;
  }

  /**
   * The measured point closest to a time, for a hover readout.
   *
   * @param timeMillis milliseconds since the epoch
   * @return a point index, or -1 when no point has a measurement
   */
  public int indexAt(long timeMillis) {
    int best = -1;
    long bestDistance = Long.MAX_VALUE;
    for (int i = 0; i < times.length; i++) {
      if (down[i] == NO_DATA) {
        continue;
      }
      long distance = Math.abs(times[i] + pointMillis / 2 - timeMillis);
      if (distance < bestDistance) {
        bestDistance = distance;
        best = i;
      }
    }
    return best;
  }
}
