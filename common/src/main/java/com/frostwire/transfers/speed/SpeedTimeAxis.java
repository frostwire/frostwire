/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import java.util.TimeZone;

/**
 * Where the time labels of a speed graph go: a round step (30 s up to 2 days) that gives at most a
 * wanted number of labels, and ticks on multiples of that step in local time, so labels read 14:00,
 * 14:30, 15:00 rather than 14:07, 14:37. Stateless.
 */
public final class SpeedTimeAxis {
  private static final long SECOND = 1000;
  private static final long MINUTE = 60 * SECOND;
  private static final long HOUR = 60 * MINUTE;
  private static final long DAY = 24 * HOUR;

  private static final long[] STEPS = {
    30 * SECOND,
    MINUTE,
    2 * MINUTE,
    5 * MINUTE,
    10 * MINUTE,
    15 * MINUTE,
    30 * MINUTE,
    HOUR,
    2 * HOUR,
    3 * HOUR,
    6 * HOUR,
    12 * HOUR,
    DAY,
    2 * DAY
  };

  private SpeedTimeAxis() {}

  /**
   * The smallest round step that puts at most {@code maxTicks} labels over a span.
   *
   * @param spanMillis the visible time span
   * @param maxTicks most labels wanted, at least 1
   * @return the step in milliseconds, 30 s to 2 days
   */
  public static long step(long spanMillis, int maxTicks) {
    int wanted = Math.max(1, maxTicks);
    for (long step : STEPS) {
      if (spanMillis / step <= wanted) {
        return step;
      }
    }
    return STEPS[STEPS.length - 1];
  }

  /**
   * The first tick at or after a time: a multiple of {@code step} in the given time zone, so day
   * steps fall on local midnight.
   *
   * @param fromMillis milliseconds since the epoch
   * @param step a step from {@link #step}
   * @param zone the time zone of the labels
   * @return milliseconds since the epoch
   */
  public static long firstTick(long fromMillis, long step, TimeZone zone) {
    long offset = zone.getOffset(fromMillis);
    long local = fromMillis + offset;
    long first = Math.floorDiv(local + step - 1, step) * step;
    return first - offset;
  }

  /**
   * Whether labels at this step need seconds (a 30 s step).
   *
   * @param step a step from {@link #step}
   * @return true below one minute
   */
  public static boolean needsSeconds(long step) {
    return step < MINUTE;
  }

  /**
   * Whether labels at this step should show the date rather than (or with) the time of day.
   *
   * @param step a step from {@link #step}
   * @return true for steps of 12 hours or more
   */
  public static boolean needsDate(long step) {
    return step >= 12 * HOUR;
  }
}
