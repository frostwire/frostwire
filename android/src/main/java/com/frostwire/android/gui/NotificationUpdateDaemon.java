/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.android.gui;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.RemoteViews;
import androidx.core.app.NotificationCompat;
import com.andrew.apollo.MusicPlaybackService;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.services.EngineStatusNotificationStylePolicy;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.util.Logger;

/**
 * NotificationUpdateDaemon handles updates to the FrostWire notification using a dedicated
 * background thread that periodically refreshes transfer statistics.
 *
 * @author gubatron
 * @author aldenml
 */
public final class NotificationUpdateDaemon {

  private static final Logger LOG = Logger.getLogger(NotificationUpdateDaemon.class);

  private static final long ACTIVE_UPDATE_INTERVAL_MS = 1000;
  private static final long IDLE_UPDATE_INTERVAL_MS = 15000;

  private final Context mParentContext;
  private final PendingIntent showIntent;
  private final PendingIntent shutdownIntent;

  /** The time on every update, so that an update doesn't move it among the other notifications. */
  private final long createdAt = System.currentTimeMillis();

  /** Whether the plain notification is used instead of the one with its own layout. */
  private boolean plain =
      EngineStatusNotificationStylePolicy.resolve(Build.VERSION.SDK_INT)
          == EngineStatusNotificationStylePolicy.Style.SIMPLE_NOTIFICATION;

  /** The numbers of the last post that worked, or null when there is none since the start. */
  private volatile String postedStatus;

  /** When that was, in {@link SystemClock#elapsedRealtime()}. */
  private volatile long postedAt;

  private final Object lock = new Object();
  private HandlerThread handlerThread;
  private Handler handler;
  private boolean running;

  /**
   * Prepares the status notification but does not post it; call {@link #start()} for that.
   *
   * @param parentContext any context; its application context is retained
   */
  public NotificationUpdateDaemon(Context parentContext) {
    mParentContext = parentContext.getApplicationContext();
    showIntent = openMainActivity(0, Constants.ACTION_SHOW_TRANSFERS);
    shutdownIntent = openMainActivity(1, Constants.ACTION_REQUEST_SHUTDOWN);
  }

  /**
   * Starts refreshing the notification on a dedicated {@code NotificationUpdateDaemon} handler
   * thread: it looks every second while there are active transfers, every 15 seconds otherwise, and
   * posts what {@link #isWorthPosting} says. While the permanent status notification preference is
   * off it posts nothing, and begins within 15 seconds after the user turns it on. Does nothing if
   * the daemon is already running. Thread-safe (guarded by an internal lock).
   */
  public void start() {
    // The service that calls this has just posted its own notification under the same id.
    postedStatus = null;
    synchronized (lock) {
      if (running) {
        LOG.debug("NotificationUpdateDaemon is already running");
        return;
      }
      running = true;
      ensureHandlerLocked();
      LOG.info("NotificationUpdateDaemon started");
      handler.post(updateRunnable);
    }
  }

  /**
   * Stops the refresh loop, quits the handler thread safely and cancels the status notification.
   * Does nothing if neither running nor holding a thread. Thread-safe (guarded by an internal
   * lock).
   */
  public void stop() {
    LOG.info("Stopping NotificationUpdateDaemon");
    HandlerThread threadToQuit = null;
    synchronized (lock) {
      if (!running && handlerThread == null) {
        return;
      }
      running = false;
      if (handler != null) {
        handler.removeCallbacksAndMessages(null);
      }
      threadToQuit = handlerThread;
      handlerThread = null;
      handler = null;
    }

    if (threadToQuit != null) {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.JELLY_BEAN_MR2) {
        threadToQuit.quitSafely();
      } else {
        threadToQuit.quit();
      }
    }

    NotificationManager manager =
        (NotificationManager) mParentContext.getSystemService(Context.NOTIFICATION_SERVICE);
    if (manager != null) {
      try {
        manager.cancel(Constants.NOTIFICATION_FROSTWIRE_STATUS);
      } catch (SecurityException t) {
        LOG.warn(t.getMessage(), t);
      }
    }
  }

  /**
   * Puts the music playback service in the foreground right away with a placeholder "Player
   * starting..." notification, as Android requires shortly after the service is started. On Android
   * 10+ the foreground service type is media playback. A failure to start foreground is logged, not
   * thrown.
   *
   * @param service the playback service that gets {@code startForeground} called
   */
  public static void showTempNotification(MusicPlaybackService service) {
    // Prepare a temporary notification for startForeground
    NotificationCompat.Builder builder =
        new NotificationCompat.Builder(service, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
            .setContentTitle("FrostWire Music Player")
            .setContentText("Player starting...")
            .setSmallIcon(R.drawable.menu_icon_my_music) // Replace with your app icon
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true); // Mark it as ongoing for a foreground service
    Notification notification = builder.build();

    // Call startForeground early with proper error handling
    try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        service.startForeground(
            Constants.JOB_ID_MUSIC_PLAYBACK_SERVICE,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
      } else {
        service.startForeground(Constants.JOB_ID_MUSIC_PLAYBACK_SERVICE, notification);
      }
    } catch (Exception e) {
      LOG.error("showTempNotification() failed to start foreground service: " + e.getMessage(), e);
      // If we can't start as foreground, the service will likely be killed by the system
      // but we should not crash the app. The service will retry when conditions are better.
    }
  }

  boolean isRunning() {
    synchronized (lock) {
      return running;
    }
  }

  private PendingIntent openMainActivity(int requestCode, String action) {
    return PendingIntent.getActivity(
        mParentContext,
        requestCode,
        new Intent(mParentContext, MainActivity.class)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK),
        PendingIntent.FLAG_IMMUTABLE);
  }

  /** Falls back to the plain notification, from then on, when the other one can't be built. */
  private Notification build(String downloads, String uploads) {
    if (!plain) {
      try {
        return buildWithLayout(downloads, uploads);
      } catch (Throwable e) {
        LOG.error("Failed to create the notification with RemoteViews, using a plain one", e);
        plain = true;
      }
    }
    return newBuilder()
        .setContentTitle("FrostWire")
        .setContentText("↓ " + downloads + ", ↑ " + uploads)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build();
  }

  /**
   * Always with new RemoteViews: they keep every change made to them, and each post sends them all.
   */
  private Notification buildWithLayout(String downloads, String uploads) {
    RemoteViews views =
        new RemoteViews(
            mParentContext.getPackageName(), R.layout.view_permanent_status_notification);
    views.setOnClickPendingIntent(R.id.view_permanent_status_shutdown, shutdownIntent);
    views.setOnClickPendingIntent(R.id.view_permanent_status_text_title, showIntent);
    views.setTextViewText(R.id.view_permanent_status_text_downloads, downloads);
    views.setTextViewText(R.id.view_permanent_status_text_uploads, uploads);
    return newBuilder().setCustomContentView(views).setWhen(createdAt).build();
  }

  private NotificationCompat.Builder newBuilder() {
    return new NotificationCompat.Builder(
            mParentContext, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.frostwire_notification_flat)
        .setContentIntent(showIntent)
        .setOngoing(true); // Makes the notification persistent; FLAG_NO_CLEAR is implied
  }

  /**
   * Whether to post while there are transfers: when somebody can see new numbers, and in any case
   * every 15 seconds, because the user can allow notifications at any time.
   */
  private static boolean isWorthPosting(
      String posted, String status, boolean screenOn, long sincePostedMs) {
    return posted == null
        || sincePostedMs >= IDLE_UPDATE_INTERVAL_MS
        || (screenOn && !status.equals(posted));
  }

  private boolean isScreenOn() {
    PowerManager power = (PowerManager) mParentContext.getSystemService(Context.POWER_SERVICE);
    return power == null || power.isInteractive();
  }

  private static boolean isNotificationEnabled() {
    return ConfigurationManager.instance()
        .getBoolean(Constants.PREF_KEY_GUI_ENABLE_PERMANENT_STATUS_NOTIFICATION);
  }

  private void ensureHandlerLocked() {
    if (handlerThread == null) {
      handlerThread = new HandlerThread("NotificationUpdateDaemon");
      handlerThread.start();
      handler = new Handler(handlerThread.getLooper());
    }
  }

  private final Runnable updateRunnable =
      new Runnable() {
        @Override
        public void run() {
          long delay = IDLE_UPDATE_INTERVAL_MS;
          try {
            delay = updateNotification();
          } catch (Throwable e) {
            LOG.error("Failed to update notification", e);
          }

          synchronized (lock) {
            if (!running || handler == null) {
              return;
            }
            handler.postDelayed(this, delay);
          }
        }
      };

  long updateNotification() {
    if (!isNotificationEnabled()) {
      return IDLE_UPDATE_INTERVAL_MS;
    }

    TransferManager transferManager = TransferManager.instance();
    if (transferManager == null) {
      LOG.warn("TransferManager instance is null. Skipping notification update.");
      return IDLE_UPDATE_INTERVAL_MS;
    }

    int downloads = transferManager.getActiveDownloads();
    int uploads = transferManager.getActiveUploads();

    boolean active = downloads > 0 || uploads > 0;

    double downloadRate = transferManager.getDownloadsBandwidth() / 1024d;
    double uploadRate = transferManager.getUploadsBandwidth() / 1024d;

    post(
        downloads + " @ " + UIUtils.rate2speed(downloadRate),
        uploads + " @ " + UIUtils.rate2speed(uploadRate),
        active);

    return active ? ACTIVE_UPDATE_INTERVAL_MS : IDLE_UPDATE_INTERVAL_MS;
  }

  /**
   * Posts the status if it is worth it, always when idle: the next update is 15 seconds away then.
   * One that fails is tried again at the next update.
   */
  private void post(String downloads, String uploads, boolean active) {
    String status = downloads + ", " + uploads;
    long now = SystemClock.elapsedRealtime();
    if (active && !isWorthPosting(postedStatus, status, isScreenOn(), now - postedAt)) {
      return;
    }
    NotificationManager manager =
        (NotificationManager) mParentContext.getSystemService(Context.NOTIFICATION_SERVICE);
    if (manager == null) {
      LOG.warn("NotificationManager is null. Cannot update notification.");
      return;
    }
    try {
      manager.notify(Constants.NOTIFICATION_FROSTWIRE_STATUS, build(downloads, uploads));
      postedAt = now;
      postedStatus = status;
    } catch (SecurityException e) {
      LOG.warn("SecurityException posting notification: " + e.getMessage(), e);
    } catch (Throwable e) {
      LOG.error("Failed to post notification: " + e.getMessage(), e);
    }
  }
}
