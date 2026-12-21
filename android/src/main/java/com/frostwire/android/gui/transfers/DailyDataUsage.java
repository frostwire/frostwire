/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import com.frostwire.transfers.Transfer;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * Counts the bytes that transfers move in one local calendar day, for the daily data limit
 * (frostwire/frostwire#28).
 *
 * <p>It reads counters that already exist and only ever grow: the BitTorrent session's total of
 * bytes received plus sent (payload and protocol), and each HTTP download's bytes received. Every
 * {@link #sample} adds what those counters grew since the previous sample, but only when asked to
 * count (for example only on mobile data); growth while not counting is skipped, never added later.
 * A counter that went down was restarted (a new session, a download retried from the start), so its
 * whole new value is new traffic. The first sample after creation or {@link #restartBaseline()}
 * only records where the counters stand.
 *
 * <p>The count belongs to a day, given as days since 1970-01-01 in local time: a sample on another
 * day starts again from zero. The day and the count are kept in a {@link Store} so that a restart
 * of the app does not reset them; a changed count is saved at most every {@link #SAVE_INTERVAL_MS}
 * unless {@link #flush} forces it. Not tied to Android, so a plain JVM test can drive it.
 *
 * <pre>{@code
 * DailyDataUsage usage = new DailyDataUsage(store);
 * usage.sample(today, sessionBytes, httpTransfers, true, SystemClock.elapsedRealtime()); // baseline
 * long used = usage.sample(today, sessionBytes2, httpTransfers, true, SystemClock.elapsedRealtime());
 * }</pre>
 *
 * <p>Thread-safe: every method is synchronized.
 */
public final class DailyDataUsage {

  /** Least time between two saves of a changed count, in milliseconds. */
  public static final long SAVE_INTERVAL_MS = 30_000L;

  /** Where the day and its count are kept between runs of the app. */
  public interface Store {
    /**
     * Returns the day of the stored count, in days since 1970-01-01, or a negative value when none
     * was stored.
     */
    long loadDay();

    /** Returns the stored count of bytes; a negative value is read as 0. */
    long loadUsedBytes();

    /**
     * Keeps the count of a day.
     *
     * @param day days since 1970-01-01, local time
     * @param usedBytes bytes counted on that day
     */
    void save(long day, long usedBytes);
  }

  private final Store store;
  private long day;
  private long usedBytes;
  private long savedDay;
  private long savedUsedBytes;
  // the first changed count is saved at once
  private long lastSaveMillis = -SAVE_INTERVAL_MS;
  private boolean primed;
  private long lastSessionBytes;
  private Map<Transfer, Long> lastHttpBytes = new IdentityHashMap<>();

  /**
   * Loads the count kept by {@code store}.
   *
   * @param store where the count is read from and saved to
   */
  public DailyDataUsage(Store store) {
    this.store = store;
    this.day = store.loadDay();
    this.usedBytes = Math.max(0L, store.loadUsedBytes());
    this.savedDay = day;
    this.savedUsedBytes = usedBytes;
  }

  /**
   * Adds the traffic made since the previous sample, if {@code counting}, and returns the count of
   * {@code today}.
   *
   * @param today the current day, days since 1970-01-01 in local time; a day other than the count's
   *     day starts a new count at zero (saved at once)
   * @param sessionBytes the BitTorrent session's bytes received plus sent since it started; 0 when
   *     it is not running; negative when it could not be read, which counts nothing and keeps the
   *     previous reading
   * @param httpTransfers the HTTP downloads now listed; one that left the list is forgotten
   * @param counting whether the traffic since the previous sample counts against the limit
   * @param nowMillis a monotonic clock in milliseconds, used to space out saves
   * @return the bytes counted today
   */
  public synchronized long sample(
      long today,
      long sessionBytes,
      Iterable<? extends Transfer> httpTransfers,
      boolean counting,
      long nowMillis) {
    if (today != day) {
      day = today;
      usedBytes = 0L;
      save(nowMillis);
    }
    if (!primed && sessionBytes < 0L) {
      // no baseline from a session that can't be read: the next readable sample takes it
      return usedBytes;
    }
    long traffic = 0L;
    if (sessionBytes >= 0L) {
      traffic = growth(lastSessionBytes, sessionBytes);
      lastSessionBytes = sessionBytes;
    }
    Map<Transfer, Long> seen = new IdentityHashMap<>();
    if (httpTransfers != null) {
      for (Transfer transfer : httpTransfers) {
        if (transfer == null) {
          continue;
        }
        long bytes = Math.max(0L, transfer.getBytesReceived());
        Long last = lastHttpBytes.get(transfer);
        // a download that appeared since the previous sample started from zero
        traffic += growth(last != null ? last : 0L, bytes);
        seen.put(transfer, bytes);
      }
    }
    lastHttpBytes = seen;
    if (!primed) {
      // where the counters stand is not today's traffic
      primed = true;
      return usedBytes;
    }
    if (counting && traffic > 0) {
      usedBytes = addWithoutOverflow(usedBytes, traffic);
    }
    if (usedBytes != savedUsedBytes && nowMillis - lastSaveMillis >= SAVE_INTERVAL_MS) {
      save(nowMillis);
    }
    return usedBytes;
  }

  /**
   * Makes the next {@link #sample} only record where the counters stand, as when counting starts
   * again after the limit was turned off.
   */
  public synchronized void restartBaseline() {
    primed = false;
    lastSessionBytes = 0L;
    lastHttpBytes = new IdentityHashMap<>();
  }

  /**
   * Saves the count now if it changed since the last save.
   *
   * @param nowMillis a monotonic clock in milliseconds
   */
  public synchronized void flush(long nowMillis) {
    if (usedBytes != savedUsedBytes || day != savedDay) {
      save(nowMillis);
    }
  }

  /** Returns the bytes counted on {@link #day()}. */
  public synchronized long usedBytes() {
    return usedBytes;
  }

  /** Returns the day of the count, days since 1970-01-01 in local time; negative before any. */
  public synchronized long day() {
    return day;
  }

  private void save(long nowMillis) {
    store.save(day, usedBytes);
    savedDay = day;
    savedUsedBytes = usedBytes;
    lastSaveMillis = nowMillis;
  }

  /**
   * What a counter that only grows added from {@code previous} to {@code current}: the difference,
   * or all of {@code current} when it went down because it was restarted.
   */
  private static long growth(long previous, long current) {
    if (current <= 0L) {
      return 0L;
    }
    return current >= previous ? current - previous : current;
  }

  private static long addWithoutOverflow(long a, long b) {
    long sum = a + b;
    return sum < 0L ? Long.MAX_VALUE : sum;
  }
}
