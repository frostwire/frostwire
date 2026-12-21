/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.transfers.Transfer;
import com.frostwire.util.Logger;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

/**
 * The app's side of the {@link DailyDataLimit}: its settings come from {@link
 * ConfigurationManager}, the network type from {@link NetworkManager} (cellular transport = mobile
 * data), the counters from {@link BTEngine} and the {@link TransferManager}'s HTTP downloads, and
 * the checks run on the {@code MISC} handler thread. Reaching the limit holds the torrents, stops
 * the HTTP downloads and posts a notification plus a toast.
 */
final class AndroidDailyDataLimitEnvironment implements DailyDataLimit.Environment {

  private static final Logger LOG = Logger.getLogger(AndroidDailyDataLimitEnvironment.class);

  @Override
  public boolean isEnabled() {
    return ConfigurationManager.instance()
        .getBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_ENABLED);
  }

  @Override
  public long limitBytes() {
    return DailyDataLimit.parseLimitBytes(
        ConfigurationManager.instance().getString(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MB));
  }

  @Override
  public boolean isMobileDataOnly() {
    return ConfigurationManager.instance()
        .getBoolean(Constants.PREF_KEY_NETWORK_DAILY_DATA_LIMIT_MOBILE_ONLY);
  }

  @Override
  public boolean isOnMobileData() {
    return NetworkManager.instance().isDataMobileUp();
  }

  @Override
  public boolean isOnline() {
    return NetworkManager.instance().isInternetDataConnectionUp();
  }

  @Override
  public long today() {
    return LocalDate.now(ZoneId.systemDefault()).toEpochDay();
  }

  @Override
  public long nowMillis() {
    return SystemClock.elapsedRealtime();
  }

  @Override
  public long sessionBytes() {
    if (MainApplication.hasBTEngineInitializationFailure() || BTEngine.ctx == null) {
      return 0L;
    }
    try {
      BTEngine engine = BTEngine.getInstance();
      return engine.totalDownload() + engine.totalUpload();
    } catch (Throwable t) {
      LOG.warn("Could not read the BitTorrent session's traffic", t);
      return -1L;
    }
  }

  @Override
  public Iterable<? extends Transfer> httpTransfers() {
    return TransferManager.instance().getHttpTransfers();
  }

  @Override
  public DailyDataUsage.Store store() {
    return new DailyDataUsage.Store() {
      @Override
      public long loadDay() {
        return ConfigurationManager.instance()
            .getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY, -1L);
      }

      @Override
      public long loadUsedBytes() {
        return ConfigurationManager.instance()
            .getLong(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES, 0L);
      }

      @Override
      public void save(long day, long usedBytes) {
        // one write, so a count is never saved with another day's date
        Map<String, Long> values = new HashMap<>(4);
        values.put(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_BYTES, usedBytes);
        values.put(Constants.PREF_KEY_NETWORK_DAILY_DATA_USED_DAY, day);
        ConfigurationManager.instance().setLongs(values);
      }
    };
  }

  @Override
  public void stopTransfers() {
    TransferManager manager = TransferManager.instance();
    manager.holdTorrentsForDataLimit();
    manager.stopHttpTransfers();
  }

  @Override
  public void resumeTransfers() {
    TransferManager.instance().resumeTorrentsHeldForDataLimit();
  }

  @Override
  public void notifyLimitReached(long limitBytes) {
    Context context = MainApplication.context();
    if (context == null) {
      return;
    }
    String title = context.getString(R.string.daily_data_limit_reached_title);
    String text =
        context.getString(
            R.string.daily_data_limit_reached_text, limitBytes / DailyDataLimit.BYTES_PER_MB);
    SystemUtils.postToUIThread(() -> UIUtils.showLongMessage(context, text));
    try {
      NotificationManager manager =
          (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (manager == null) {
        return;
      }
      if (manager.getNotificationChannel(Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID) == null) {
        NotificationChannel channel =
            new NotificationChannel(
                Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID,
                "FrostWire",
                NotificationManager.IMPORTANCE_MIN);
        channel.setSound(null, null);
        manager.createNotificationChannel(channel);
      }
      // tapping it opens the transfers the limit holds
      Intent intent = new Intent(context, MainActivity.class);
      intent.setAction(Constants.ACTION_SHOW_TRANSFERS);
      intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
      PendingIntent pendingIntent =
          // its own request code, so it never shares (and rewrites) the download-finished intent
          PendingIntent.getActivity(
              context,
              Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED,
              intent,
              PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
      Notification notification =
          new NotificationCompat.Builder(context, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
              .setWhen(System.currentTimeMillis())
              .setContentTitle(title)
              .setContentText(text)
              .setStyle(new NotificationCompat.BigTextStyle().bigText(text))
              .setSmallIcon(R.drawable.frostwire_notification_flat)
              .setContentIntent(pendingIntent)
              .setAutoCancel(true)
              .build();
      manager.notify(Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED, notification);
    } catch (Throwable t) {
      // without the notification permission the toast is the only notice
      LOG.warn("Could not post the daily data limit notification", t);
    }
  }

  @Override
  public void clearLimitNotice() {
    Context context = MainApplication.context();
    if (context == null) {
      return;
    }
    try {
      NotificationManager manager =
          (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
      if (manager != null) {
        manager.cancel(Constants.NOTIFICATION_DAILY_DATA_LIMIT_REACHED);
      }
    } catch (Throwable t) {
      LOG.warn("Could not remove the daily data limit notification", t);
    }
  }

  @Override
  public void schedule(Runnable task, long delayMillis) {
    SystemUtils.postToHandlerDelayed(SystemUtils.HandlerThreadName.MISC, task, delayMillis);
  }
}
