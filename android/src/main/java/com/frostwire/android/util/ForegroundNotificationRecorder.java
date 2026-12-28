/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import androidx.annotation.VisibleForTesting;
import com.frostwire.util.Logger;
import com.google.firebase.crashlytics.FirebaseCrashlytics;
import java.util.function.BiConsumer;

/**
 * Tells Crashlytics which notification each of our services last gave to {@code startForeground()}.
 *
 * <p>When Android rejects one, it crashes the app a moment later with "Bad notification for
 * startForeground", and the report names neither the service nor the notification
 * (frostwire/frostwire#1392). This writes one private custom key per kind of start, which only
 * leaves the device with a crash report. It holds the kind of notification and the state of its
 * channel, never its texts: those would say what the user plays or downloads.
 */
public final class ForegroundNotificationRecorder {

  private static final Logger LOG = Logger.getLogger(ForegroundNotificationRecorder.class);

  /** The engine service's status notification. */
  public static final String ENGINE = "foreground_engine";

  /** The notification the music service shows as soon as it is started. */
  public static final String MUSIC_START = "foreground_music_start";

  /** The player's notification, which Media3 gives to {@code startForeground()}. */
  public static final String MUSIC_PLAYER = "foreground_music_player";

  /** What the engine service's own time limit had done when Android's limit was reached (#1702). */
  public static final String TIME_LIMIT = "foreground_time_limit";

  /** Where the keys go: Crashlytics in the app, a recorder in tests. */
  @VisibleForTesting
  public static BiConsumer<String, String> sink =
      (key, value) -> FirebaseCrashlytics.getInstance().setCustomKey(key, value);

  private ForegroundNotificationRecorder() {}

  /**
   * Records {@code notification}, which {@code service} is about to give to {@code
   * startForeground()}. Never throws: the start matters more.
   *
   * @param key one of {@link #ENGINE}, {@link #MUSIC_START} and {@link #MUSIC_PLAYER}
   */
  public static void record(String key, Service service, Notification notification) {
    try {
      sink.accept(key, describe(service, notification));
    } catch (Throwable t) {
      LOG.warn("record: could not record the notification of " + key, t);
    }
  }

  /**
   * Records {@code value}, which must say nothing about what the user plays or downloads. Never
   * throws.
   *
   * @param key {@link #TIME_LIMIT}
   */
  public static void record(String key, String value) {
    try {
      sink.accept(key, value);
    } catch (Throwable t) {
      LOG.warn("record: could not record " + key, t);
    }
  }

  private static String describe(Service service, Notification notification) {
    String channelId = notification.getChannelId();
    NotificationManager manager = service.getSystemService(NotificationManager.class);
    NotificationChannel channel = manager.getNotificationChannel(channelId);
    return "channel="
        + channelId
        + (channel == null ? " missing" : " importance=" + channel.getImportance())
        + " enabled="
        + manager.areNotificationsEnabled()
        + " smallIcon="
        + (notification.getSmallIcon() != null)
        + " largeIcon="
        + (notification.getLargeIcon() != null)
        + " style="
        + notification.extras.getString(Notification.EXTRA_TEMPLATE)
        + " time="
        + System.currentTimeMillis();
  }
}
