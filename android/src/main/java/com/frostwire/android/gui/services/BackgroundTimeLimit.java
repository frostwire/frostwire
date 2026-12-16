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

  private static volatile boolean appVisible;

  private BackgroundTimeLimit() {}

  /** The first activity became visible: the time in the background no longer counts. */
  public static void onAppForegrounded() {
    appVisible = true;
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

  private static void restart() {
    HANDLER.removeCallbacks(STOP);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      HANDLER.postDelayed(STOP, BACKGROUND_LIMIT_MS);
    }
  }

  private static void stopEngine() {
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
