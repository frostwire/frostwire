/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.services;

/**
 * Chooses how the permanent status notification is built for an Android version: Android 14 (API
 * 34) and newer use a plain notification, older versions a custom {@code RemoteViews} layout.
 */
public final class EngineStatusNotificationStylePolicy {

  /** The kinds of status notification the engine can show. */
  public enum Style {
    /**
     * Notification with a custom {@code RemoteViews} content layout showing the transfer rates and
     * a shutdown button.
     */
    CUSTOM_REMOTE_VIEWS,
    /** Standard notification with title and text, where the transfer summary is plain text. */
    SIMPLE_NOTIFICATION
  }

  private static final int ANDROID_14_API_LEVEL = 34;

  private EngineStatusNotificationStylePolicy() {}

  /**
   * Picks the notification style.
   *
   * @param sdkInt the device's {@code Build.VERSION.SDK_INT}
   * @return {@code SIMPLE_NOTIFICATION} for API 34 and above, else {@code CUSTOM_REMOTE_VIEWS}
   */
  public static Style resolve(int sdkInt) {
    if (sdkInt >= ANDROID_14_API_LEVEL) {
      return Style.SIMPLE_NOTIFICATION;
    }
    return Style.CUSTOM_REMOTE_VIEWS;
  }
}
