/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers.speed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.transfers.TransferState;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.jupiter.api.Test;

class TransferSpeedHistoryTest {
  private static final long SLOT = TransferSpeedHistory.SAMPLE_MILLIS;
  private static final long T0 = 1_800_000_000_000L - (1_800_000_000_000L % SLOT);

  /** Feeds {@code slots} full samples at a steady speed, one reading every 10 s. */
  private static long feed(
      TransferSpeedHistory h, long start, int slots, int downBps, int upBps, long[] totals) {
    long t = start;
    for (int k = 0; k < slots * 3; k++) {
      t += 10_000;
      totals[0] += downBps * 10L;
      totals[1] += upBps * 10L;
      h.observe(t, totals[0], totals[1], -1, -1, TransferState.DOWNLOADING);
    }
    return t;
  }

  @Test
  void emptyHistoryGivesAnEmptyWindow() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    SpeedWindow w = h.window(T0, T0 + 3_600_000, 100);
    assertTrue(w.isEmpty());
    assertEquals(0, w.size());
    assertEquals(-1, w.indexAt(T0));
    assertEquals(-1, h.oldestMillis());
    assertEquals(-1, h.newestMillis());
    assertEquals(0, h.sampleCount());
  }

  @Test
  void windowReturnsOnePointPerSampleWhenItFits() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long[] totals = {0, 0};
    h.observe(T0, 0, 0, -1, -1, TransferState.DOWNLOADING);
    long end = feed(h, T0, 10, 2048, 512, totals);
    SpeedWindow w = h.window(T0, end, 1000);
    assertEquals(10, w.size());
    assertEquals(SLOT, w.pointMillis());
    for (int i = 0; i < w.size(); i++) {
      assertEquals(T0 + i * SLOT, w.timeMillis(i));
      assertEquals(2048, w.down(i));
      assertEquals(512, w.up(i));
      assertTrue(w.hasData(i));
    }
    assertEquals(2048, w.averageDown(), 0.5);
    assertEquals(512, w.averageUp(), 0.5);
    assertEquals(2048, w.maxPeakDown());
    assertEquals(2048, w.maxValue());
    assertEquals(2048L * 300, w.totalDown());
    assertEquals(512L * 300, w.totalUp());
  }

  @Test
  void windowMergesSamplesToFitThePointBudget() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long[] totals = {0, 0};
    h.observe(T0, 0, 0, -1, -1, null);
    long t = feed(h, T0, 4, 1000, 0, totals);
    t = feed(h, t, 4, 3000, 0, totals);
    SpeedWindow w = h.window(T0, t, 2);
    assertEquals(2, w.size());
    assertEquals(4 * SLOT, w.pointMillis());
    assertEquals(1000, w.down(0));
    assertEquals(3000, w.down(1));
    assertEquals(2000, w.averageDown(), 0.5);
  }

  @Test
  void mergedPointsKeepTheHighestPeak() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    h.observe(T0, 0, 0, -1, -1, null);
    h.observe(T0 + 10_000, 10_000, 0, 50_000, 0, null);
    h.observe(T0 + 30_000, 30_000, 0, 10, 0, null);
    h.observe(T0 + 60_000, 60_000, 0, 10, 0, null);
    SpeedWindow w = h.window(T0, T0 + 60_000, 1);
    assertEquals(1, w.size());
    assertEquals(50_000, w.peakDown(0));
    assertEquals(50_000, w.maxPeakDown());
  }

  @Test
  void theSampleBeingFilledIsTheLiveEdge() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    h.observe(T0, 0, 0, -1, -1, null);
    h.observe(T0 + 5_000, 5_000, 0, -1, -1, null);
    assertEquals(0, h.sampleCount());
    assertEquals(T0, h.oldestMillis());
    assertEquals(T0 + 5_000, h.newestMillis());
    SpeedWindow w = h.window(T0 - 600_000, T0 + 5_000, 100);
    assertEquals(1, w.size());
    assertEquals(1000, w.down(0));
    assertEquals(5_000, w.totalDown());
  }

  @Test
  void gapsShowAsNoData() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long[] totals = {0, 0};
    h.observe(T0, 0, 0, -1, -1, null);
    long t = feed(h, T0, 2, 1000, 0, totals);
    // asleep for 5 minutes, then 2 more samples
    t += 300_000;
    h.observe(t, totals[0], 0, -1, -1, null);
    t = feed(h, t, 2, 1000, 0, totals);
    SpeedWindow w = h.window(T0, t, 1000);
    int gaps = 0;
    for (int i = 0; i < w.size(); i++) {
      if (!w.hasData(i)) {
        gaps++;
        assertEquals(SpeedWindow.NO_DATA, w.down(i));
        assertEquals(SpeedWindow.NO_DATA, w.peakUp(i));
      }
    }
    assertTrue(gaps >= 9, "gap points: " + gaps);
    assertEquals(1000, w.averageDown(), 0.5, "gaps don't drag the average down");
  }

  @Test
  void windowOutsideTheDataIsEmpty() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long[] totals = {0, 0};
    h.observe(T0, 0, 0, -1, -1, null);
    long t = feed(h, T0, 3, 1000, 0, totals);
    assertTrue(h.window(t + 3_600_000, t + 7_200_000, 10).isEmpty());
    assertTrue(h.window(T0 - 7_200_000, T0 - 3_600_000, 10).isEmpty());
    assertTrue(h.window(T0 + 10, T0 + 10, 10).isEmpty());
    assertThrows(IllegalArgumentException.class, () -> h.window(T0, t, 0));
  }

  @Test
  void sevenDaysFitAndTheEighthPushesTheFirstOut() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long t = T0;
    long total = 0;
    h.observe(t, 0, 0, -1, -1, null);
    int samples = TransferSpeedHistory.CAPACITY + 100;
    for (int k = 0; k < samples; k++) {
      t += SLOT;
      total += (k % 10) * 1000L * 30;
      h.observe(t, total, 0, -1, -1, null);
    }
    assertEquals(TransferSpeedHistory.CAPACITY, h.sampleCount());
    assertEquals(T0 + 100 * SLOT, h.oldestMillis());
    SpeedWindow all = h.window(0, Long.MAX_VALUE / 2, 800);
    assertTrue(all.size() <= 800);
    assertEquals(T0 + 100 * SLOT, h.window(0, t, 100_000).timeMillis(0));
    SpeedWindow week = h.window(t - SpeedViewport.MAX_SPAN_MILLIS, t, 100_000);
    assertEquals(TransferSpeedHistory.CAPACITY, week.size());
  }

  @Test
  void stateChangesBecomeMarkers() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    h.observe(T0, 0, 0, -1, -1, TransferState.DOWNLOADING);
    h.observe(T0 + 1_000, 0, 0, -1, -1, TransferState.DOWNLOADING_METADATA);
    h.observe(T0 + 2_000, 0, 0, -1, -1, TransferState.PAUSED);
    h.observe(T0 + 3_000, 0, 0, -1, -1, TransferState.DOWNLOADING);
    h.observe(T0 + 4_000, 0, 0, -1, -1, TransferState.SEEDING);
    h.observe(T0 + 5_000, 0, 0, -1, -1, TransferState.WAITING_FOR_I2P);
    h.observe(T0 + 6_000, 0, 0, -1, -1, TransferState.SEEDING);
    h.observe(T0 + 7_000, 0, 0, -1, -1, TransferState.ERROR_DISK_FULL);
    h.observe(T0 + 8_000, 0, 0, -1, -1, null);
    List<SpeedEvent> events = new ArrayList<>();
    for (SpeedMarker m : h.markers()) {
      events.add(m.event());
    }
    assertEquals(
        Arrays.asList(
            SpeedEvent.PAUSED,
            SpeedEvent.RESUMED,
            SpeedEvent.FINISHED,
            SpeedEvent.WAITING_FOR_I2P,
            SpeedEvent.RESUMED,
            SpeedEvent.ERROR),
        events);
    assertEquals(T0 + 2_000, h.markers().get(0).timeMillis());
    assertSame(TransferState.ERROR_DISK_FULL, h.lastState());
    SpeedWindow w = h.window(T0 + 2_500, T0 + 5_500, 10);
    assertEquals(3, w.markers().size());
    assertEquals(SpeedEvent.RESUMED, w.markers().get(0).event());
  }

  @Test
  void markersAreCapped() {
    TransferSpeedHistory h = new TransferSpeedHistory(10, 3);
    for (int i = 0; i < 10; i++) {
      h.mark(T0 + i, SpeedEvent.PAUSED);
    }
    List<SpeedMarker> markers = h.markers();
    assertEquals(3, markers.size());
    assertEquals(T0 + 7, markers.get(0).timeMillis());
    assertEquals(T0 + 9, markers.get(2).timeMillis());
    assertEquals(TransferSpeedHistory.MAX_MARKERS, 256);
    assertThrows(IllegalArgumentException.class, () -> new TransferSpeedHistory(10, 0));
  }

  @Test
  void indexAtFindsTheNearestMeasuredPoint() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long[] totals = {0, 0};
    h.observe(T0, 0, 0, -1, -1, null);
    long t = feed(h, T0, 5, 1000, 0, totals);
    SpeedWindow w = h.window(T0, t, 1000);
    assertEquals(0, w.indexAt(T0 - 100_000));
    assertEquals(2, w.indexAt(T0 + 2 * SLOT + 1));
    assertEquals(w.size() - 1, w.indexAt(t + 1_000_000));
  }

  @Test
  void markerRejectsNullEventAndComparesByValue() {
    assertThrows(IllegalArgumentException.class, () -> new SpeedMarker(1, null));
    SpeedMarker a = new SpeedMarker(5, SpeedEvent.ERROR);
    assertEquals(a, new SpeedMarker(5, SpeedEvent.ERROR));
    assertEquals(a.hashCode(), new SpeedMarker(5, SpeedEvent.ERROR).hashCode());
    assertFalse(a.equals(new SpeedMarker(6, SpeedEvent.ERROR)));
    assertTrue(a.toString().contains("ERROR"));
  }

  @Test
  void samplerAndReaderRunConcurrently() throws Exception {
    TransferSpeedHistory h = new TransferSpeedHistory();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    CountDownLatch done = new CountDownLatch(2);
    long last = T0 + 200_000L * 1000;
    Thread writer =
        new Thread(
            () -> {
              try {
                long total = 0;
                for (int i = 0; i < 200_000; i++) {
                  total += 1000;
                  TransferState s =
                      (i / 500) % 2 == 0 ? TransferState.DOWNLOADING : TransferState.PAUSED;
                  h.observe(T0 + i * 1000L, total, total / 2, 1000, 500, s);
                }
              } catch (Throwable t) {
                failure.set(t);
              } finally {
                done.countDown();
              }
            });
    Thread reader =
        new Thread(
            () -> {
              try {
                while (done.getCount() > 1) {
                  SpeedWindow w = h.window(T0, last, 600);
                  for (int i = 0; i < w.size(); i++) {
                    if (w.hasData(i) && (w.down(i) > w.peakDown(i) || w.down(i) < 0)) {
                      throw new AssertionError("inconsistent point " + i);
                    }
                  }
                  h.markers();
                  h.oldestMillis();
                  // Every method locks the history and a Java monitor is not fair: a reader that
                  // re-enters at once can keep the writer out for most of its 200 000 turns, and on
                  // a loaded 2-CPU CI runner the test timed out (60 s). The graph reads once a
                  // second; reading every 100 microseconds is still far faster than that.
                  LockSupport.parkNanos(100_000);
                }
              } catch (Throwable t) {
                failure.set(t);
              } finally {
                done.countDown();
              }
            });
    writer.start();
    reader.start();
    assertTrue(done.await(60, TimeUnit.SECONDS));
    assertNull(failure.get(), () -> String.valueOf(failure.get()));
    assertTrue(h.sampleCount() > 6000);
    assertEquals(TransferSpeedHistory.MAX_MARKERS, h.markers().size());
  }
}
