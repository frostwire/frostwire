/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import com.frostwire.transfers.Transfer;
import java.util.ArrayList;
import java.util.List;

/**
 * A {@link DailyDataLimit.Environment} whose settings, network, counters and clock a test sets by
 * hand, which records every action the limit asks for, and whose scheduled tasks wait in {@link
 * #scheduled} until the test runs them.
 */
final class FakeDailyDataLimitEnvironment implements DailyDataLimit.Environment {

  /** A {@link DailyDataUsage.Store} in memory that counts its saves. */
  static final class MemoryStore implements DailyDataUsage.Store {
    long day = -1L;
    long usedBytes;
    int saves;

    @Override
    public long loadDay() {
      return day;
    }

    @Override
    public long loadUsedBytes() {
      return usedBytes;
    }

    @Override
    public void save(long day, long usedBytes) {
      this.day = day;
      this.usedBytes = usedBytes;
      saves++;
    }
  }

  boolean enabled;
  long limitBytes = DailyDataLimit.DEFAULT_LIMIT_MB * DailyDataLimit.BYTES_PER_MB;
  boolean mobileDataOnly = true;
  boolean onMobileData = true;
  boolean online = true;
  long today = 20_000L;
  long nowMillis = 1_000_000L;
  long sessionBytes;
  RuntimeException sessionFailure;
  List<Transfer> http = new ArrayList<>();
  MemoryStore store = new MemoryStore();

  /**
   * When set, actions taken while a thread holds this monitor are counted in {@link #underLock}.
   */
  Object monitor;

  int underLock;
  int stops;
  int resumes;
  int notices;
  int clearedNotices;
  long noticeLimit;
  final List<Runnable> scheduled = new ArrayList<>();
  final List<Long> delays = new ArrayList<>();

  /** Adds {@code bytes} of BitTorrent traffic and moves the clock past the save interval. */
  void torrentTraffic(long bytes) {
    sessionBytes += bytes;
    nowMillis += DailyDataUsage.SAVE_INTERVAL_MS;
  }

  @Override
  public boolean isEnabled() {
    return enabled;
  }

  @Override
  public long limitBytes() {
    return limitBytes;
  }

  @Override
  public boolean isMobileDataOnly() {
    return mobileDataOnly;
  }

  @Override
  public boolean isOnMobileData() {
    return onMobileData;
  }

  @Override
  public boolean isOnline() {
    return online;
  }

  @Override
  public long today() {
    return today;
  }

  @Override
  public long nowMillis() {
    return nowMillis;
  }

  @Override
  public long sessionBytes() {
    if (sessionFailure != null) {
      throw sessionFailure;
    }
    return sessionBytes;
  }

  @Override
  public Iterable<? extends Transfer> httpTransfers() {
    return http;
  }

  @Override
  public DailyDataUsage.Store store() {
    return store;
  }

  @Override
  public void stopTransfers() {
    checkLock();
    stops++;
  }

  @Override
  public void resumeTransfers() {
    checkLock();
    resumes++;
  }

  @Override
  public void notifyLimitReached(long limitBytes) {
    checkLock();
    notices++;
    noticeLimit = limitBytes;
  }

  @Override
  public void clearLimitNotice() {
    checkLock();
    clearedNotices++;
  }

  @Override
  public void schedule(Runnable task, long delayMillis) {
    scheduled.add(task);
    delays.add(delayMillis);
  }

  private void checkLock() {
    if (monitor != null && Thread.holdsLock(monitor)) {
      underLock++;
    }
  }

  /** Runs and forgets the oldest scheduled task; fails when none waits. */
  void runNextScheduled() {
    if (scheduled.isEmpty()) {
      throw new AssertionError("nothing scheduled");
    }
    delays.remove(0);
    scheduled.remove(0).run();
  }
}
