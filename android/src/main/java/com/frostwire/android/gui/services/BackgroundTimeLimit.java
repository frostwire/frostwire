/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.services;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.frostwire.android.util.ForegroundNotificationRecorder;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Logger;

/**
 * Stops the engine's foreground service before Android's own limit does.
 *
 * <p>Android 15+ lets a dataSync foreground service run 6 hours after the user last had the app on
 * screen, then calls {@code Service.onTimeout} and kills the app if the service is still there a
 * few seconds later. Some phones deliver that call only after those seconds have passed, so a
 * service that stops at once still crashes (frostwire/frostwire#1702). The engine therefore stops
 * by itself {@link #BACKGROUND_LIMIT_MS} after the app left the screen. Transfers pause as for a
 * lost connection and resume when the user opens the app.
 *
 * <p>The delay runs on the uptime clock, the one Android measures the limit with. All methods are
 * called on the main thread.
 */
public final class BackgroundTimeLimit {
  private static final Logger LOG = Logger.getLogger(BackgroundTimeLimit.class);

  /** How long the service may run in the background: 5.5 hours, 30 minutes under the limit. */
  static final long BACKGROUND_LIMIT_MS = 330L * 60 * 1000;

  private static final Handler HANDLER = new Handler(Looper.getMainLooper());
  private static final Runnable STOP = BackgroundTimeLimit::stopEngine;

  private static final long NONE = -1;

  private static volatile boolean appVisible;

  /** Uptime when the current count started and when its stop ran; {@link #NONE} if it hasn't. */
  private static long countStartedAt = NONE;

  private static long stopRanAt = NONE;

  private BackgroundTimeLimit() {}

  /** The first activity became visible: the time in the background no longer counts. */
  public static void onAppForegrounded() {
    appVisible = true;
    countStartedAt = NONE;
    stopRanAt = NONE;
    HANDLER.removeCallbacks(STOP);
  }

  /** The last activity left the screen: the time in the background starts now. */
  public static void onAppBackgrounded() {
    appVisible = false;
    restart();
  }

  /** The service was created; without a visible activity its time counts from now. */
  static void onServiceCreated() {
    if (!appVisible) {
      restart();
    }
  }

  /**
   * Android's limit was reached although the engine should have stopped before it. Adds to the
   * crash report that may follow whether the stop ran late (the phone had suspended the app), was
   * not due yet, or was never scheduled because an activity still counted as visible.
   */
  static void onSystemTimeout() {
    long now = SystemClock.uptimeMillis();
    ForegroundNotificationRecorder.record(
        ForegroundNotificationRecorder.TIME_LIMIT,
        "visible="
            + appVisible
            + " countedMs="
            + (countStartedAt == NONE ? "none" : now - countStartedAt)
            + " stopRanMsAgo="
            + (stopRanAt == NONE ? "never" : now - stopRanAt));
  }

  private static void restart() {
    countStartedAt = SystemClock.uptimeMillis();
    stopRanAt = NONE;
    HANDLER.removeCallbacks(STOP);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      HANDLER.postDelayed(STOP, BACKGROUND_LIMIT_MS);
    }
  }

  private static void stopEngine() {
    stopRanAt = SystemClock.uptimeMillis();
    if (EngineForegroundService.getInstance() == null) {
      return;
    }
    LOG.info("BackgroundTimeLimit: stopping the engine service before Android's time limit");
    // Not on the main thread: Engine.stopServices waits for the engine's lock.
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          // The user may have come back while this waited in the queue.
          if (!appVisible) Engine.instance().stopServices(true);
        });
  }
}
