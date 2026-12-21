/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.frostwire.android.core.Constants;
import com.frostwire.transfers.Transfer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * The daily data limit's decisions (frostwire/frostwire#28): when it stops the transfers, when it
 * resumes them, what "only on mobile data" changes, that a restart remembers a limit already
 * reached, and that while it is off it does nothing at all.
 */
public class DailyDataLimitTest {

  private static final long MB = DailyDataLimit.BYTES_PER_MB;

  private FakeDailyDataLimitEnvironment env;

  @Before
  public void setUp() {
    DailyDataLimit.resetForTests();
    env = new FakeDailyDataLimitEnvironment();
    env.limitBytes = 100 * MB;
  }

  @After
  public void tearDown() {
    DailyDataLimit.resetForTests();
  }

  /** A limit that is on and has taken its baseline. */
  private DailyDataLimit started() {
    env.enabled = true;
    DailyDataLimit limit = new DailyDataLimit(env);
    assertTrue(limit.check());
    return limit;
  }

  @Test
  public void whileOffItCountsNothingStopsNothingAndDoesNotRunAgain() {
    DailyDataLimit limit = new DailyDataLimit(env);

    env.torrentTraffic(10_000 * MB);
    assertFalse("an off limit asks not to be checked again", limit.check());
    env.torrentTraffic(10_000 * MB);
    assertFalse(limit.check());

    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(0, env.stops);
    assertEquals(0, env.resumes);
    assertEquals(0, env.notices);
    assertEquals("an off limit never writes the count", 0, env.store.saves);
    assertEquals(0L, limit.usedBytesToday());
  }

  @Test
  public void startingAnOffLimitChecksOnceAndStops() {
    DailyDataLimit limit = new DailyDataLimit(env);

    limit.start();
    env.runNextScheduled();

    assertTrue("off: nothing is scheduled again", env.scheduled.isEmpty());
    // turned on later: start() runs it again
    env.enabled = true;
    limit.start();
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());
    assertEquals(Long.valueOf(DailyDataLimit.CHECK_INTERVAL_MS), env.delays.get(0));
  }

  @Test
  public void anOnLimitKeepsCheckingEveryIntervalWithOneLoopOnly() {
    env.enabled = true;
    DailyDataLimit limit = new DailyDataLimit(env);

    limit.start();
    assertEquals("start() itself returns at once", Long.valueOf(0L), env.delays.get(0));
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());
    // a setting changed: a new loop replaces the one that runs
    limit.start();
    env.runNextScheduled(); // the old loop's next check, still current: it checks once more
    env.runNextScheduled(); // the start: the new loop checks at once
    env.runNextScheduled(); // the old loop's following check sees it is not current and ends
    assertEquals("one loop", 1, env.scheduled.size());

    // turned off: the next check ends the loop
    env.enabled = false;
    env.runNextScheduled();
    assertTrue(env.scheduled.isEmpty());
  }

  @Test
  public void aStartRightAfterACheckWasLostRunsTheChecksAgain() {
    env.enabled = true;
    DailyDataLimit limit = new DailyDataLimit(env);
    limit.start();
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());

    // the app was exited: its handler thread quit and dropped the pending check
    env.scheduled.clear();
    env.delays.clear();
    // reopened a few seconds later
    env.nowMillis += DailyDataLimit.CHECK_INTERVAL_MS;
    limit.start();
    env.runNextScheduled();

    assertEquals("checking again", 1, env.scheduled.size());
    env.torrentTraffic(env.limitBytes);
    env.runNextScheduled();
    assertTrue("the new loop counts and holds", DailyDataLimit.isLimitReached());
  }

  @Test
  public void anOldLoopThatWakesUpAfterANewOneStartedEnds() {
    env.enabled = true;
    DailyDataLimit limit = new DailyDataLimit(env);
    limit.start();
    env.runNextScheduled();
    Runnable oldCheck = env.scheduled.remove(0);
    env.delays.remove(0);

    limit.start();
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());

    oldCheck.run();
    assertEquals("only the new loop goes on", 1, env.scheduled.size());
  }

  @Test
  public void turningTheLimitOffAndOnQuicklyKeepsItChecking() {
    env.enabled = true;
    DailyDataLimit limit = new DailyDataLimit(env);
    limit.start();
    env.runNextScheduled();

    // off: the pending check sees it and ends the loop
    env.enabled = false;
    limit.start();
    env.runNextScheduled();
    // on again right away
    env.enabled = true;
    limit.start();
    while (env.scheduled.size() > 1) {
      env.runNextScheduled();
    }
    env.runNextScheduled();

    assertEquals("still checking", 1, env.scheduled.size());
    assertEquals(Long.valueOf(DailyDataLimit.CHECK_INTERVAL_MS), env.delays.get(0));
  }

  @Test
  public void reachingTheLimitStopsTheTransfersAndSaysWhyOnce() {
    DailyDataLimit limit = started();

    env.torrentTraffic(99 * MB);
    limit.check();
    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(0, env.stops);

    env.torrentTraffic(MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());
    assertEquals(1, env.stops);
    assertEquals(1, env.notices);
    assertEquals(100 * MB, env.noticeLimit);
    assertEquals("the count is saved at once", 100 * MB, env.store.usedBytes);

    // every later check holds transfers started or resumed meanwhile, without a new notice
    limit.check();
    assertEquals(2, env.stops);
    assertEquals(1, env.notices);
    assertEquals(0, env.resumes);
  }

  @Test
  public void itActsOnlyAfterLeavingItsMonitor() {
    DailyDataLimit limit = started();
    env.monitor = limit;

    env.torrentTraffic(100 * MB);
    limit.check();
    env.limitBytes = 200 * MB;
    limit.check();

    assertEquals(1, env.stops);
    assertEquals(1, env.notices);
    assertEquals(1, env.resumes);
    assertEquals(1, env.clearedNotices);
    assertEquals("no libtorrent or notification call while holding it", 0, env.underLock);
  }

  @Test
  public void httpDownloadsCountTowardsTheLimit() {
    DailyDataLimit limit = started();
    Transfer download = mock(Transfer.class);
    env.http.add(download);
    limit.check();

    when(download.getBytesReceived()).thenReturn(100 * MB);
    limit.check();

    assertTrue(DailyDataLimit.isLimitReached());
  }

  @Test
  public void midnightResumesWhatTheLimitStopped() {
    DailyDataLimit limit = started();
    env.torrentTraffic(150 * MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());

    env.today++;
    limit.check();

    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(1, env.resumes);
    assertEquals(1, env.clearedNotices);
    assertEquals(0L, limit.usedBytesToday());
    // the new day has its own notice once it is reached
    env.torrentTraffic(100 * MB);
    limit.check();
    assertEquals(2, env.notices);
  }

  @Test
  public void raisingTheLimitOrTurningItOffResumesTheTransfers() {
    DailyDataLimit limit = started();
    env.torrentTraffic(120 * MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());

    env.limitBytes = 200 * MB;
    limit.check();
    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(1, env.resumes);

    env.torrentTraffic(80 * MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());

    env.enabled = false;
    assertFalse(limit.check());
    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(2, env.resumes);
    assertEquals(200 * MB, env.store.usedBytes);
  }

  @Test
  public void onlyOnMobileDataWifiTrafficIsNeitherCountedNorStopped() {
    env.onMobileData = false;
    DailyDataLimit limit = started();

    env.torrentTraffic(5_000 * MB);
    limit.check();

    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(0L, limit.usedBytesToday());
    assertEquals(0, env.stops);

    env.onMobileData = true;
    env.torrentTraffic(100 * MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());
    assertEquals(1, env.stops);

    // back on Wi-Fi the limit does not apply: what it stopped runs again
    env.onMobileData = false;
    limit.check();
    assertFalse(DailyDataLimit.isLimitReached());
    assertEquals(1, env.resumes);
    // and on mobile data again the day's count still stands
    assertEquals(1, env.clearedNotices);
    env.onMobileData = true;
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());
    assertEquals("stopped again, so told again", 2, env.notices);
  }

  @Test
  public void withNoNetworkNothingChanges() {
    DailyDataLimit limit = started();
    env.torrentTraffic(100 * MB);
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());

    // no network is not Wi-Fi: a reached limit stays reached and keeps transfers held
    env.online = false;
    env.onMobileData = false;
    limit.check();
    assertTrue(DailyDataLimit.isLimitReached());
    assertEquals(0, env.resumes);
    assertEquals(0, env.clearedNotices);
    assertEquals(2, env.stops);

    // and a limit not reached is not reached by a network that is gone
    env.today++;
    env.online = true;
    env.onMobileData = true;
    limit.check();
    assertFalse(DailyDataLimit.isLimitReached());
    env.online = false;
    env.onMobileData = false;
    limit.check();
    assertFalse(DailyDataLimit.isLimitReached());
  }

  @Test
  public void aRestartWithNoNetworkYetHoldsALimitReachedToday() {
    env.enabled = true;
    env.store.day = env.today;
    env.store.usedBytes = 100 * MB;
    env.online = false;
    env.onMobileData = false;

    new DailyDataLimit(env);

    assertTrue(DailyDataLimit.isLimitReached());
  }

  @Test
  public void withoutOnlyOnMobileDataWifiTrafficCountsToo() {
    env.mobileDataOnly = false;
    env.onMobileData = false;
    DailyDataLimit limit = started();

    env.torrentTraffic(100 * MB);
    limit.check();

    assertTrue(DailyDataLimit.isLimitReached());
  }

  @Test
  public void trafficMadeWhileTheLimitWasOffDoesNotCountWhenItIsTurnedOn() {
    DailyDataLimit limit = started();
    env.torrentTraffic(10 * MB);
    limit.check();

    env.enabled = false;
    limit.check();
    env.torrentTraffic(500 * MB);
    env.enabled = true;
    limit.check();
    env.torrentTraffic(MB);
    limit.check();

    assertEquals(11 * MB, limit.usedBytesToday());
    assertFalse(DailyDataLimit.isLimitReached());
  }

  @Test
  public void aRestartTheSameDayRemembersALimitAlreadyReached() {
    env.enabled = true;
    env.store.day = env.today;
    env.store.usedBytes = 100 * MB;

    new DailyDataLimit(env);

    // before any check, so torrents restored at startup wait
    assertTrue(DailyDataLimit.isLimitReached());
  }

  @Test
  public void aRestartDoesNotStopTransfersForYesterdayOrAnOffLimitOrOnWifi() {
    env.store.day = env.today - 1;
    env.store.usedBytes = 100 * MB;
    env.enabled = true;
    new DailyDataLimit(env);
    assertFalse("yesterday's count", DailyDataLimit.isLimitReached());

    env.store.day = env.today;
    env.enabled = false;
    new DailyDataLimit(env);
    assertFalse("limit off", DailyDataLimit.isLimitReached());

    env.enabled = true;
    env.onMobileData = false;
    new DailyDataLimit(env);
    assertFalse("on Wi-Fi with only on mobile data", DailyDataLimit.isLimitReached());
  }

  @Test
  public void aFailingCheckKeepsTheLoopAlive() {
    env.enabled = true;
    env.sessionFailure = new IllegalStateException("engine gone");
    DailyDataLimit limit = new DailyDataLimit(env);

    limit.start();
    env.runNextScheduled();

    assertEquals("checked again later", 1, env.scheduled.size());
    env.sessionFailure = null;
    env.runNextScheduled();
    assertEquals(1, env.scheduled.size());
  }

  @Test
  public void theLimitSettingIsAWholePositiveNumberOfMegabytes() {
    assertEquals(500L, DailyDataLimit.parseLimitMegabytes("500"));
    assertEquals(42L, DailyDataLimit.parseLimitMegabytes(" 42 "));
    assertEquals(1_000_000L, DailyDataLimit.parseLimitMegabytes("1000000"));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes("0"));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes("-3"));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes("1000001"));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes("1.5"));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes(""));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes(null));
    assertEquals(-1L, DailyDataLimit.parseLimitMegabytes("99999999999999999999"));

    assertEquals(250 * MB, DailyDataLimit.parseLimitBytes("250"));
    assertEquals("a bad setting means the default", 500 * MB, DailyDataLimit.parseLimitBytes("x"));
  }

  @Test
  public void onlyTheLimitsOwnSettingsRestartIt() {
    assertTrue(DailyDataLimit.isSettingKey(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED));
    assertTrue(DailyDataLimit.isSettingKey(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB));
    assertTrue(
        DailyDataLimit.isSettingKey(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY));
    assertFalse(DailyDataLimit.isSettingKey(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES));
    assertFalse(DailyDataLimit.isSettingKey(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY));
    assertFalse(DailyDataLimit.isSettingKey(null));
  }
}
