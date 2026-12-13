/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NiceScaleTest {
  private static final double KB = 1024;
  private static final double MB = 1024 * 1024;
  private final SpeedUnits en = SpeedUnits.english();

  @Test
  void niceCeilPicksOneTwoOrFiveTimesAPowerOfTen() {
    assertEquals(1, NiceScale.niceCeil(1), 1e-12);
    assertEquals(2, NiceScale.niceCeil(1.01), 1e-12);
    assertEquals(2, NiceScale.niceCeil(2), 1e-12);
    assertEquals(5, NiceScale.niceCeil(2.1), 1e-12);
    assertEquals(10, NiceScale.niceCeil(5.5), 1e-12);
    assertEquals(0.5, NiceScale.niceCeil(0.3), 1e-12);
    assertEquals(0.1, NiceScale.niceCeil(0.075), 1e-12);
    assertEquals(100, NiceScale.niceCeil(100), 1e-9);
    assertEquals(1000, NiceScale.niceCeil(501), 1e-9);
    assertEquals(1, NiceScale.niceCeil(0), 0);
    assertEquals(1, NiceScale.niceCeil(-3), 0);
    assertEquals(1, NiceScale.niceCeil(Double.NaN), 0);
    assertEquals(1, NiceScale.niceCeil(Double.POSITIVE_INFINITY), 0);
  }

  @Test
  void scaleUsesTheUnitOfItsLargestValue() {
    NiceScale s = NiceScale.of(3.4 * MB, 4);
    assertEquals(2, s.unitPower());
    assertEquals(1, s.stepInUnits(), 1e-12);
    assertEquals(4, s.intervals());
    assertEquals(4 * MB, s.max(), 1e-6);
    assertEquals("0 MB/s", s.label(0, en));
    assertEquals("4 MB/s", s.label(4, en));
    assertEquals(2 * MB, s.tick(2), 1e-6);
    assertEquals(MB, s.step(), 1e-6);
  }

  @Test
  void smallStepsGetDecimals() {
    NiceScale s = NiceScale.of(1.3 * MB, 4);
    assertEquals(0.5, s.stepInUnits(), 1e-12);
    assertEquals(3, s.intervals());
    assertEquals(1, s.decimals());
    assertEquals("1.5 MB/s", s.label(3, en));
    assertEquals("0.5 MB/s", s.label(1, en));
  }

  @Test
  void speedsBelowAKilobyteUseKilobytes() {
    NiceScale s = NiceScale.of(300, 4);
    assertEquals(1, s.unitPower());
    assertEquals(0.1, s.stepInUnits(), 1e-12);
    assertEquals(3, s.intervals());
    assertEquals("0.3 KB/s", s.label(3, en));
  }

  @Test
  void topIsNeverBelowTheLargestValue() {
    double[] values = {1, 999, 1024, 1500, 123_456, 9.99 * MB, 700 * MB, 3.3e9, 7.7e11};
    for (double v : values) {
      for (int ticks = 1; ticks <= 8; ticks++) {
        NiceScale s = NiceScale.of(v, ticks);
        assertTrue(s.max() >= v, v + " fits under " + s.max());
        assertTrue(s.intervals() <= ticks + 1, "intervals " + s.intervals() + " for " + ticks);
      }
    }
  }

  @Test
  void nothingToShowGivesZeroToOneKilobyte() {
    NiceScale s = NiceScale.of(0, 4);
    assertEquals(KB, s.max(), 1e-9);
    assertEquals(NiceScale.EMPTY_MAX, NiceScale.of(-1, 4).max(), 1e-9);
    assertEquals(KB, NiceScale.of(Double.NaN, 0).max(), 1e-9);
    assertTrue(NiceScale.of(Double.POSITIVE_INFINITY, 4).max() > 0);
  }

  @Test
  void hundredsOfKilobytesUseWholeSteps() {
    NiceScale s = NiceScale.of(730 * KB, 4);
    assertEquals(1, s.unitPower());
    assertEquals(200, s.stepInUnits(), 1e-9);
    assertEquals(4, s.intervals());
    assertEquals("800 KB/s", s.label(4, en));
    assertEquals(0, s.decimals());
  }
}
