/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.frostwire.transfers.Transfer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

/**
 * The daily data limit's counter (frostwire/frostwire#28): what it counts from the BitTorrent
 * session and the HTTP downloads, what it skips, how a day rolls over, and how the count survives a
 * restart of the app.
 */
public class DailyDataUsageTest {

  private static final long DAY = 20_000L;
  private static final long MB = DailyDataLimit.BYTES_PER_MB;
  private static final long LATER = DailyDataUsage.SAVE_INTERVAL_MS;

  private final FakeDailyDataLimitEnvironment.MemoryStore store =
      new FakeDailyDataLimitEnvironment.MemoryStore();
  private final List<Transfer> none = Collections.emptyList();

  private static Transfer http(long bytesReceived) {
    Transfer transfer = mock(Transfer.class);
    when(transfer.getBytesReceived()).thenReturn(bytesReceived);
    return transfer;
  }

  @Test
  public void theFirstSampleOnlyRecordsWhereTheCountersStand() {
    DailyDataUsage usage = new DailyDataUsage(store);

    // a session and a download that moved data before counting started
    assertEquals(0L, usage.sample(DAY, 70 * MB, List.of(http(30 * MB)), true, 0L));
    assertEquals(0L, usage.usedBytes());
  }

  @Test
  public void itCountsWhatTheSessionAndTheHttpDownloadsAddedSinceThePreviousSample() {
    DailyDataUsage usage = new DailyDataUsage(store);
    Transfer download = http(10 * MB);
    usage.sample(DAY, 5 * MB, List.of(download), true, 0L);

    when(download.getBytesReceived()).thenReturn(14 * MB);
    long used = usage.sample(DAY, 8 * MB, List.of(download), true, LATER);

    assertEquals(3 * MB + 4 * MB, used);
  }

  @Test
  public void trafficWhileNotCountingIsSkippedAndNeverAddedLater() {
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 0L, none, true, 0L);

    // on Wi-Fi with "only on mobile data": 100 MB that don't count
    assertEquals(0L, usage.sample(DAY, 100 * MB, none, false, LATER));
    // back on mobile data: only what moved since then counts
    assertEquals(2 * MB, usage.sample(DAY, 102 * MB, none, true, 2 * LATER));
  }

  @Test
  public void aRestartedSessionCountsItsWholeNewTotal() {
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 50 * MB, none, true, 0L);
    usage.sample(DAY, 60 * MB, none, true, LATER);

    // the engine stopped (0) and started again from zero
    usage.sample(DAY, 0L, none, true, 2 * LATER);
    long used = usage.sample(DAY, 7 * MB, none, true, 3 * LATER);

    assertEquals(10 * MB + 7 * MB, used);
  }

  @Test
  public void anUnreadableSessionCountsNothingAndKeepsThePreviousReading() {
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 40 * MB, none, true, 0L);

    assertEquals(0L, usage.sample(DAY, -1L, none, true, LATER));
    // readable again: only what it grew since the last reading counts, not the whole session
    assertEquals(MB, usage.sample(DAY, 41 * MB, none, true, 2 * LATER));
  }

  @Test
  public void anUnreadableSessionTakesNoBaseline() {
    DailyDataUsage usage = new DailyDataUsage(store);

    assertEquals(0L, usage.sample(DAY, -1L, none, true, 0L));
    // the first readable sample is the baseline, not 40 MB of new traffic
    assertEquals(0L, usage.sample(DAY, 40 * MB, none, true, LATER));
    assertEquals(MB, usage.sample(DAY, 41 * MB, none, true, 2 * LATER));
  }

  @Test
  public void aNewDownloadCountsFromZeroAndAFinishedOneIsForgotten() {
    DailyDataUsage usage = new DailyDataUsage(store);
    Transfer first = http(0L);
    usage.sample(DAY, 0L, List.of(first), true, 0L);

    // a download that started between two samples
    Transfer second = http(6 * MB);
    when(first.getBytesReceived()).thenReturn(2 * MB);
    assertEquals(8 * MB, usage.sample(DAY, 0L, Arrays.asList(first, second), true, LATER));

    // the first left the list, the second goes on
    when(second.getBytesReceived()).thenReturn(7 * MB);
    assertEquals(9 * MB, usage.sample(DAY, 0L, List.of(second), true, 2 * LATER));
    // a retried download that restarted from zero counts again what it downloads again
    when(second.getBytesReceived()).thenReturn(MB);
    assertEquals(10 * MB, usage.sample(DAY, 0L, List.of(second), true, 3 * LATER));
  }

  @Test
  public void missingDownloadsAndNullEntriesAreHarmless() {
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 0L, null, true, 0L);
    List<Transfer> withNull = new ArrayList<>();
    withNull.add(null);
    withNull.add(http(MB));

    assertEquals(MB, usage.sample(DAY, 0L, withNull, true, LATER));
  }

  @Test
  public void aNewDayStartsFromZeroAndIsSavedAtOnce() {
    store.day = DAY;
    store.usedBytes = 499 * MB;
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 0L, none, true, 0L);
    assertEquals(499 * MB, usage.usedBytes());

    long used = usage.sample(DAY + 1, 3 * MB, none, true, 1L);

    // the traffic of the sample that crossed midnight belongs to the new day
    assertEquals(3 * MB, used);
    assertEquals(DAY + 1, usage.day());
    assertEquals(DAY + 1, store.day);
  }

  @Test
  public void theCountSurvivesARestartOfTheApp() {
    DailyDataUsage before = new DailyDataUsage(store);
    before.sample(DAY, 0L, none, true, 0L);
    before.sample(DAY, 120 * MB, none, true, LATER);
    assertEquals(120 * MB, store.usedBytes);

    DailyDataUsage after = new DailyDataUsage(store);
    after.sample(DAY, 0L, none, true, 2 * LATER);
    long used = after.sample(DAY, 5 * MB, none, true, 3 * LATER);

    assertEquals(125 * MB, used);
  }

  @Test
  public void yesterdaysStoredCountIsNotToday() {
    store.day = DAY - 1;
    store.usedBytes = 900 * MB;
    DailyDataUsage usage = new DailyDataUsage(store);

    assertEquals(0L, usage.sample(DAY, 0L, none, true, 0L));
    assertEquals(DAY, store.day);
    assertEquals(0L, store.usedBytes);
  }

  @Test
  public void aChangedCountIsSavedAtMostOnceEveryIntervalUnlessFlushed() {
    store.day = DAY;
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 0L, none, true, 0L);
    usage.sample(DAY, MB, none, true, 10L);
    int saves = store.saves;
    assertEquals(MB, store.usedBytes);

    usage.sample(DAY, 2 * MB, none, true, 20L);
    assertEquals("not saved again within the interval", saves, store.saves);
    assertEquals(MB, store.usedBytes);

    usage.sample(DAY, 3 * MB, none, true, 10L + LATER);
    assertEquals(saves + 1, store.saves);
    assertEquals(3 * MB, store.usedBytes);

    usage.sample(DAY, 4 * MB, none, true, 20L + LATER);
    usage.flush(30L + LATER);
    assertEquals(4 * MB, store.usedBytes);
    // nothing changed: flushing again writes nothing
    int flushed = store.saves;
    usage.flush(40L + LATER);
    assertEquals(flushed, store.saves);
  }

  @Test
  public void restartingTheBaselineSkipsTrafficMadeMeanwhile() {
    DailyDataUsage usage = new DailyDataUsage(store);
    usage.sample(DAY, 0L, none, true, 0L);
    usage.sample(DAY, MB, none, true, LATER);

    usage.restartBaseline();
    // 300 MB moved while the limit was off
    assertEquals(MB, usage.sample(DAY, 301 * MB, none, true, 2 * LATER));
    assertEquals(3 * MB, usage.sample(DAY, 303 * MB, none, true, 3 * LATER));
  }

  @Test
  public void aNegativeStoredCountReadsAsZeroAndTheCountNeverOverflows() {
    store.day = DAY;
    store.usedBytes = -5L;
    DailyDataUsage usage = new DailyDataUsage(store);
    assertEquals(0L, usage.usedBytes());

    usage.sample(DAY, 0L, none, true, 0L);
    usage.sample(DAY, Long.MAX_VALUE - 1, none, true, LATER);
    usage.sample(DAY, 0L, none, true, 2 * LATER);
    assertEquals(Long.MAX_VALUE, usage.sample(DAY, 10L, none, true, 3 * LATER));
  }
}
