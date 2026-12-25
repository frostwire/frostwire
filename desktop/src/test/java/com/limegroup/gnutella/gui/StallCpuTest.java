/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Stall reports say where the CPU went while the EDT was stalled (frostwire/frostwire#1512): six
 * reports from one Windows 7 machine stopped in cheap frames with no GC, and couldn't tell a busy
 * EDT from a starved one or a paused process.
 */
class StallCpuTest {
  private static final long MS = TimeUnit.MILLISECONDS.toNanos(1);

  @Test
  void busiestGroupsThreadsByNameMostCpuFirst() {
    String[] names = {
      "SearchManager-crawlExecutor-thread-1",
      "SearchManager-crawlExecutor-thread-2",
      "AWT-EventQueue-0",
      "SuggestionsThread: a private search",
      "idle",
      null
    };
    long[] cpu = {1_200 * MS, 1_000 * MS, 40 * MS, 300 * MS, 0, 9_000 * MS};

    List<StallCpu.ThreadCpu> busiest = StallCpu.busiest(names, cpu);

    assertEquals(3, busiest.size());
    assertEquals("SearchManager-crawlExecutor-thread-N", busiest.get(0).name());
    assertEquals(2_200, busiest.get(0).cpuMs());
    // Names are cut like the thread census, so no search text leaves the machine.
    assertEquals("SuggestionsThread", busiest.get(1).name());
    assertEquals("AWT-EventQueue-N", busiest.get(2).name());
  }

  @Test
  void atMostFiveGroups() {
    String[] names = {"a", "b", "c", "d", "e", "f", "g"};
    long[] cpu = {7 * MS, 6 * MS, 5 * MS, 4 * MS, 3 * MS, 2 * MS, 1 * MS};
    List<StallCpu.ThreadCpu> busiest = StallCpu.busiest(names, cpu);
    assertEquals(5, busiest.size());
    assertEquals("e", busiest.get(4).name());
  }

  @Test
  void aMissingReadingIsLeftOut() {
    assertNull(StallCpu.deltaMs(-1, 5 * MS));
    assertNull(StallCpu.deltaMs(5 * MS, -1));
    assertEquals(2_500, StallCpu.deltaMs(1_000 * MS, 3_500 * MS));
  }

  @Test
  void measuresTheCpuThisThreadBurnsInTheWindow() {
    Thread self = Thread.currentThread();
    StallCpu.Snapshot start = StallCpu.take(self);
    assertNotNull(start);
    long until = System.nanoTime() + 300 * MS;
    long spin = 0;
    while (System.nanoTime() < until) {
      spin++;
    }
    StallCpu.Window window = StallCpu.since(start, self);
    assertNotNull(window);
    assertTrue(spin > 0);
    assertNotNull(window.edtCpuMs(), "thread CPU time is supported on HotSpot");
    assertTrue(window.edtCpuMs() >= 100, "spun ~300 ms, measured " + window.edtCpuMs());
    assertTrue(window.processCpuMs() >= window.edtCpuMs() - 20);
    assertTrue(
        window.busiestThreads().stream().anyMatch(t -> t.cpuMs() >= 100),
        "the spinning thread is among the busiest");
  }

  @Test
  void accountsForUnseenCpuAfterSummingEvenSmallAndUnlistedThreads() {
    var start = new StallCpu.Snapshot(0, 50 * MS, new long[] {9, 1}, new long[] {MS, 2 * MS}, null);
    var end =
        new StallCpu.Snapshot(
            3 * MS,
            100 * MS,
            new long[] {1, 2, 3, 4, 5, 6, 7, 8},
            new long[] {12 * MS, 9 * MS, 8 * MS, 7 * MS, 6 * MS, MS / 2, MS / 2, 5 * MS},
            null);
    var groups =
        StallCpu.between(
                start, end, new String[] {"a", "b", "c", "d", "e", "f", "g", null}, null, null)
            .busiestThreads();
    assertEquals(5, groups.size());
    assertEquals("Unattributed", groups.getLast().name());
    assertEquals(9, groups.getLast().cpuMs());
    assertEquals(50, groups.stream().mapToLong(StallCpu.ThreadCpu::cpuMs).sum());
  }

  @Test
  void unavailableAndRegressingCountersDoNotInventWork() {
    assertNull(StallCpu.deltaMs(10 * MS, MS));
    var start = new StallCpu.Snapshot(0, 0, new long[] {1}, null, null);
    var end = new StallCpu.Snapshot(0, MS, new long[] {1}, new long[] {MS}, new long[] {9000000});
    var window = StallCpu.between(start, end, new String[] {"worker"}, null, null);
    assertTrue(window.busiestThreads().isEmpty());
    assertNull(window.census().groups.getFirst().allocMb());
  }

  @Test
  void noStartNoWindow() {
    assertNull(StallCpu.since(null, Thread.currentThread()));
  }
}
