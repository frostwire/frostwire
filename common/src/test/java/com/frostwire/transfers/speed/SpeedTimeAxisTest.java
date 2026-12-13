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

import java.util.TimeZone;
import org.junit.jupiter.api.Test;

class SpeedTimeAxisTest {
  private static final long MIN = 60_000;
  private static final long HOUR = 60 * MIN;
  private static final long DAY = 24 * HOUR;

  @Test
  void stepGivesAtMostTheWantedLabels() {
    assertEquals(10 * MIN, SpeedTimeAxis.step(HOUR, 6));
    assertEquals(HOUR, SpeedTimeAxis.step(6 * HOUR, 6));
    assertEquals(6 * HOUR, SpeedTimeAxis.step(24 * HOUR, 6));
    assertEquals(DAY, SpeedTimeAxis.step(7 * DAY, 7));
    assertEquals(2 * DAY, SpeedTimeAxis.step(7 * DAY, 4));
    assertEquals(30_000, SpeedTimeAxis.step(2 * MIN, 6));
    assertEquals(2 * DAY, SpeedTimeAxis.step(100 * DAY, 1));
    assertEquals(SpeedTimeAxis.step(HOUR, 1), SpeedTimeAxis.step(HOUR, 0));
  }

  @Test
  void ticksFallOnRoundLocalTimes() {
    TimeZone utc = TimeZone.getTimeZone("UTC");
    long t = 1_800_000_123_456L;
    long first = SpeedTimeAxis.firstTick(t, 10 * MIN, utc);
    assertTrue(first >= t);
    assertTrue(first - t < 10 * MIN);
    assertEquals(0, first % (10 * MIN));
    assertEquals(t - (t % MIN), SpeedTimeAxis.firstTick(t - (t % MIN), MIN, utc));
  }

  @Test
  void daysStartAtLocalMidnight() {
    TimeZone denver = TimeZone.getTimeZone("America/Denver");
    long t = 1_800_000_000_000L;
    long first = SpeedTimeAxis.firstTick(t, DAY, denver);
    assertEquals(0, (first + denver.getOffset(first)) % DAY);
  }

  @Test
  void labelDetailFollowsTheStep() {
    assertTrue(SpeedTimeAxis.needsSeconds(30_000));
    assertFalse(SpeedTimeAxis.needsSeconds(MIN));
    assertTrue(SpeedTimeAxis.needsDate(DAY));
    assertFalse(SpeedTimeAxis.needsDate(6 * HOUR));
  }
}
