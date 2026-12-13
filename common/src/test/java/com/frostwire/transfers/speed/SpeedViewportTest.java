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

import org.junit.jupiter.api.Test;

class SpeedViewportTest {
  private static final long MIN = 60_000;
  private static final long HOUR = 60 * MIN;
  private static final long DAY = 24 * HOUR;
  private static final long NOW = 1_800_000_000_000L;
  private static final long OLDEST = NOW - 3 * DAY;

  @Test
  void startsLiveOnTheLastHour() {
    SpeedViewport v = new SpeedViewport();
    assertTrue(v.isLive());
    assertEquals(HOUR, v.spanMillis());
    assertEquals(NOW, v.endMillis(NOW));
    assertEquals(NOW - HOUR, v.startMillis(NOW));
    assertEquals(NOW + 5_000, v.endMillis(NOW + 5_000), "live follows the clock");
  }

  @Test
  void spanIsClamped() {
    assertEquals(SpeedViewport.MIN_SPAN_MILLIS, new SpeedViewport(1).spanMillis());
    assertEquals(7 * DAY, SpeedViewport.MAX_SPAN_MILLIS);
    assertEquals(7 * DAY, new SpeedViewport(30 * DAY).spanMillis());
  }

  @Test
  void dragIntoThePastParksAndStaysPut() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-2 * HOUR, NOW, OLDEST);
    assertFalse(v.isLive());
    assertEquals(NOW - 2 * HOUR, v.endMillis(NOW));
    assertEquals(NOW - 2 * HOUR, v.endMillis(NOW + MIN), "parked view does not follow");
  }

  @Test
  void dragBackToThePresentGoesLive() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-HOUR, NOW, OLDEST);
    v.pan(2 * HOUR, NOW, OLDEST);
    assertTrue(v.isLive());
  }

  @Test
  void cannotDragPastTheOldestData() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-10 * DAY, NOW, OLDEST);
    assertEquals(OLDEST + HOUR, v.endMillis(NOW));
    assertEquals(OLDEST, v.startMillis(NOW));
  }

  @Test
  void dataShorterThanTheSpanCannotBeDragged() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-HOUR, NOW, NOW - 10 * MIN);
    assertTrue(v.isLive());
    v.pan(-HOUR, NOW, -1);
    assertTrue(v.isLive());
  }

  @Test
  void nowButtonGoesLive() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-HOUR, NOW, OLDEST);
    v.goLive();
    assertTrue(v.isLive());
    assertEquals(NOW, v.endMillis(NOW));
  }

  @Test
  void liveZoomStaysLive() {
    SpeedViewport v = new SpeedViewport();
    v.zoom(0.5, 0.2, NOW, OLDEST);
    assertTrue(v.isLive());
    assertEquals(30 * MIN, v.spanMillis());
    v.zoom(1000, 0.5, NOW, OLDEST);
    assertEquals(SpeedViewport.MAX_SPAN_MILLIS, v.spanMillis());
    v.zoom(0, 0.5, NOW, OLDEST);
    v.zoom(Double.NaN, 0.5, NOW, OLDEST);
    assertEquals(SpeedViewport.MAX_SPAN_MILLIS, v.spanMillis());
  }

  @Test
  void parkedZoomKeepsTheTimeUnderTheAnchor() {
    SpeedViewport v = new SpeedViewport(2 * HOUR);
    v.pan(-DAY, NOW, OLDEST);
    long start = v.startMillis(NOW);
    long anchor = start + Math.round(0.25 * v.spanMillis());
    v.zoom(0.5, 0.25, NOW, OLDEST);
    assertFalse(v.isLive());
    assertEquals(HOUR, v.spanMillis());
    assertEquals(anchor, v.startMillis(NOW) + Math.round(0.25 * v.spanMillis()));
  }

  @Test
  void parkedZoomOutToThePresentGoesLive() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-10 * MIN, NOW, OLDEST);
    v.zoom(4, 0.0, NOW, OLDEST);
    assertTrue(v.isLive());
  }

  @Test
  void presetSpanKeepsTheParkedEdge() {
    SpeedViewport v = new SpeedViewport();
    v.pan(-DAY, NOW, OLDEST);
    long end = v.endMillis(NOW);
    v.setSpan(6 * HOUR, NOW, OLDEST);
    assertEquals(6 * HOUR, v.spanMillis());
    assertEquals(end, v.endMillis(NOW));
    SpeedViewport live = new SpeedViewport();
    live.setSpan(DAY, NOW, OLDEST);
    assertTrue(live.isLive());
    assertEquals(DAY, live.spanMillis());
  }

  @Test
  void dragPixelsBecomeTimeAgainstTheDrag() {
    SpeedViewport v = new SpeedViewport(HOUR);
    assertEquals(-HOUR / 2, v.dragToMillis(300, 600));
    assertEquals(HOUR / 6, v.dragToMillis(-100, 600));
    assertEquals(0, v.dragToMillis(50, 0));
  }
}
