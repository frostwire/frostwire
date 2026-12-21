/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import com.frostwire.android.core.Constants;
import com.frostwire.transfers.Transfer;
import com.frostwire.util.Logger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The optional daily data limit (frostwire/frostwire#28): once the transfers of a day have moved
 * the configured number of megabytes (downloads plus uploads), it stops them until local midnight,
 * or until the limit is raised or turned off. With "only on mobile data" on (the default), traffic
 * on Wi-Fi is neither counted nor stopped.
 *
 * <p>It is off by default. While off it does nothing at all: nothing is counted or scheduled, and
 * {@link #isLimitReached()}, which is what the transfer code asks, reads one volatile field. Once
 * on, a {@link #check()} runs every {@link #CHECK_INTERVAL_MS}: it feeds a {@link DailyDataUsage}
 * the counters the BitTorrent session and the HTTP downloads already keep, and when the count
 * reaches the limit it asks its {@link Environment} to stop the transfers and tell the user why.
 * When the day rolls over, the limit is lifted, raised above the count, or does not apply any more
 * (Wi-Fi with "only on mobile data"), it asks to resume what it stopped. With no network at all
 * nothing changes: a reached limit stays reached until a network says otherwise. Torrents the user
 * paused are never touched, see {@link UIBittorrentDownload#pauseForDataLimit()}.
 *
 * <p>The periodic check runs on the {@link Environment#schedule} thread. Every {@link #start()}
 * begins a new loop and ends the previous one (its next check sees it is not current), so a check
 * that was lost, because the handler thread quit when the app was exited while the process lived
 * on, is replaced as soon as the app starts again or a setting changes.
 *
 * <pre>{@code
 * // when the app starts, and whenever a daily data limit setting changes
 * DailyDataLimit.instance().start();
 * // anywhere a transfer is about to run
 * if (DailyDataLimit.isLimitReached()) { ... wait for midnight ... }
 * }</pre>
 */
public final class DailyDataLimit {

  /** Time between two checks while the limit is on, in milliseconds. */
  public static final long CHECK_INTERVAL_MS = 2_000L;

  /** Bytes in one megabyte of the limit setting. */
  public static final long BYTES_PER_MB = 1024L * 1024L;

  /** The limit, in megabytes, used when the setting is missing or not a positive number. */
  public static final long DEFAULT_LIMIT_MB = 500L;

  private static final Logger LOG = Logger.getLogger(DailyDataLimit.class);
  private static final Object instanceLock = new Object();
  private static volatile DailyDataLimit instance;
  // the one thing transfers read: kept static so reading it never creates the instance
  private static volatile boolean limitReached;

  /**
   * What the limit needs from the app: settings, network, counters, the clock, and the actions it
   * takes. {@code AndroidDailyDataLimitEnvironment} is the app's; tests use their own.
   */
  public interface Environment {
    /** Returns whether the daily data limit setting is on. */
    boolean isEnabled();

    /** Returns the limit in bytes, a positive number. */
    long limitBytes();

    /** Returns whether only traffic on mobile data counts and is stopped. */
    boolean isMobileDataOnly();

    /** Returns whether the phone is on mobile data now. */
    boolean isOnMobileData();

    /** Returns whether the phone has a Wi-Fi or mobile data network now. */
    boolean isOnline();

    /** Returns today in local time, as days since 1970-01-01. */
    long today();

    /**
     * Returns a monotonic clock in milliseconds (time since boot), used only to space out saves of
     * the count; changing the wall clock does not move it.
     */
    long nowMillis();

    /**
     * Returns the BitTorrent session's bytes received plus sent since it started, 0 when it does
     * not run, or a negative value when it could not be read (nothing is counted then).
     */
    long sessionBytes();

    /** Returns the HTTP downloads now listed. */
    Iterable<? extends Transfer> httpTransfers();

    /** Returns where the day's count is kept between runs of the app. */
    DailyDataUsage.Store store();

    /** Stops the running transfers: holds the torrents and stops the HTTP downloads. */
    void stopTransfers();

    /** Resumes the torrents that {@link #stopTransfers()} held. */
    void resumeTransfers();

    /**
     * Tells the user that the limit was reached and transfers wait for midnight.
     *
     * @param limitBytes the limit that was reached
     */
    void notifyLimitReached(long limitBytes);

    /** Removes the notice of {@link #notifyLimitReached}, once the transfers run again. */
    void clearLimitNotice();

    /**
     * Runs {@code task} later on a background thread. Tasks run one at a time, in order, on one
     * thread; one may be dropped if that thread quits.
     *
     * @param task what to run
     * @param delayMillis how long to wait first
     */
    void schedule(Runnable task, long delayMillis);
  }

  private final Environment environment;
  private final DailyDataUsage usage;
  // the current loop; a check of an older loop ends it
  private final AtomicLong generation = new AtomicLong();
  // guarded by this, like every check
  private boolean counting;
  private boolean noticeShown;

  /**
   * Creates a limit over {@code environment}, loading the count it keeps. When the limit is on and
   * today's count already reached it, {@link #isLimitReached()} is true at once, so torrents
   * restored at startup wait instead of running until the first check.
   *
   * @param environment the app (or a test) the limit works in
   */
  public DailyDataLimit(Environment environment) {
    this.environment = environment;
    this.usage = new DailyDataUsage(environment.store());
    // unless the phone is known to be on a network the limit spares, it holds at once
    if (environment.isEnabled()
        && usage.day() == environment.today()
        && usage.usedBytes() >= environment.limitBytes()
        && (applies() || !environment.isOnline())) {
      limitReached = true;
    }
  }

  /**
   * Returns the app's limit, creating it (which loads the kept count) on first use. Use {@link
   * #isLimitReached()} where only the state is needed: it never creates the instance.
   */
  public static DailyDataLimit instance() {
    DailyDataLimit current = instance;
    if (current == null) {
      synchronized (instanceLock) {
        current = instance;
        if (current == null) {
          current = new DailyDataLimit(new AndroidDailyDataLimitEnvironment());
          instance = current;
        }
      }
    }
    return current;
  }

  /**
   * Returns true while the daily data limit holds transfers back: on, reached today and applying to
   * the current network. A volatile read; false whenever the limit is off.
   */
  public static boolean isLimitReached() {
    return limitReached;
  }

  /**
   * Returns true if {@code key} is one of the settings of the daily data limit, whose change should
   * {@link #start()} it.
   *
   * @param key a preference key
   */
  public static boolean isSettingKey(String key) {
    return Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED.equals(key)
        || Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB.equals(key)
        || Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY.equals(key);
  }

  /**
   * Parses the limit setting.
   *
   * @param megabytes the setting's text, a whole number of megabytes
   * @return the limit in bytes; {@link #DEFAULT_LIMIT_MB} when the text is not a positive number
   */
  public static long parseLimitBytes(String megabytes) {
    long mb = parseLimitMegabytes(megabytes);
    return mb > 0 ? mb * BYTES_PER_MB : DEFAULT_LIMIT_MB * BYTES_PER_MB;
  }

  /**
   * Parses a limit typed by the user.
   *
   * @param megabytes the text, surrounding spaces allowed
   * @return the whole number of megabytes, or -1 when it is not a number from 1 to 1,000,000
   */
  public static long parseLimitMegabytes(String megabytes) {
    if (megabytes == null) {
      return -1L;
    }
    try {
      long mb = Long.parseLong(megabytes.trim());
      return mb >= 1L && mb <= 1_000_000L ? mb : -1L;
    } catch (NumberFormatException e) {
      return -1L;
    }
  }

  /**
   * Starts a new periodic check, ending the one that ran (or was lost) before, if the limit is on;
   * when it is off the check runs once, to lift a limit that was reached before. Call it at startup
   * and whenever a setting of the limit changes. Returns at once without taking any lock: the check
   * runs on the {@link Environment#schedule} thread.
   */
  public void start() {
    environment.schedule(() -> tick(generation.incrementAndGet()), 0L);
  }

  /** Returns the bytes counted today, as of the last check. */
  public long usedBytesToday() {
    return usage.day() == environment.today() ? usage.usedBytes() : 0L;
  }

  /**
   * Runs one check: counts the traffic since the previous one, stops the transfers when the limit
   * is reached, resumes them when it is lifted. It decides under this object's monitor and only
   * then calls the {@link Environment}'s actions, so no libtorrent call happens while holding it.
   * Called by the periodic task; tests call it directly.
   *
   * @return true if the limit is on and the check should run again
   */
  public boolean check() {
    Actions actions = new Actions();
    synchronized (this) {
      // decide under the monitor, act (libtorrent, notifications) after leaving it
      decide(actions);
    }
    if (actions.resume) {
      environment.resumeTransfers();
    }
    if (actions.clearNotice) {
      environment.clearLimitNotice();
    }
    if (actions.stop) {
      environment.stopTransfers();
    }
    if (actions.notifyLimit > 0) {
      environment.notifyLimitReached(actions.notifyLimit);
    }
    return actions.again;
  }

  /** What one check decided to do once it leaves the monitor. */
  private static final class Actions {
    boolean again = true;
    boolean stop;
    long notifyLimit;
    boolean resume;
    boolean clearNotice;
  }

  private void decide(Actions actions) {
    if (!environment.isEnabled()) {
      if (counting) {
        usage.flush(environment.nowMillis());
        counting = false;
      }
      lift(actions);
      actions.again = false;
      return;
    }
    if (!counting) {
      // the traffic made while the limit was off does not count
      usage.restartBaseline();
      counting = true;
    }
    boolean online = environment.isOnline();
    boolean applies = applies();
    long now = environment.nowMillis();
    long used =
        usage.sample(
            environment.today(),
            environment.sessionBytes(),
            environment.httpTransfers(),
            applies && online,
            now);
    if (!online) {
      // no network says whether the limit applies: keep things as they are
      actions.stop = limitReached;
      return;
    }
    long limit = environment.limitBytes();
    if (applies && used >= limit) {
      if (!limitReached) {
        limitReached = true;
        usage.flush(now);
        LOG.info("Daily data limit of " + limit + " bytes reached; transfers wait for midnight");
      }
      // also catches torrents added or resumed since the previous check
      actions.stop = true;
      if (!noticeShown) {
        noticeShown = true;
        actions.notifyLimit = limit;
      }
    } else {
      lift(actions);
    }
  }

  private void tick(long loop) {
    if (loop != generation.get()) {
      return; // a newer loop took over
    }
    boolean again;
    try {
      again = check();
    } catch (Throwable t) {
      LOG.error("Daily data limit check failed", t);
      again = true;
    }
    if (again && loop == generation.get()) {
      environment.schedule(() -> tick(loop), CHECK_INTERVAL_MS);
    }
  }

  private void lift(Actions actions) {
    if (limitReached) {
      // cleared before the torrents are resumed, so a resume asked for meanwhile sees it lifted
      limitReached = false;
      LOG.info("Daily data limit lifted; resuming the transfers it stopped");
      actions.resume = true;
    }
    if (noticeShown) {
      noticeShown = false;
      actions.clearNotice = true;
    }
  }

  private boolean applies() {
    return !environment.isMobileDataOnly() || environment.isOnMobileData();
  }

  /** Forgets the app's instance and the reached state, so each test starts from scratch. */
  static void resetForTests() {
    synchronized (instanceLock) {
      instance = null;
      limitReached = false;
    }
  }
}
