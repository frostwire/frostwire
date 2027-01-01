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

package com.frostwire.android.gui.services;

import android.app.ForegroundServiceStartNotAllowedException;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.widget.RemoteViews;
import androidx.annotation.Nullable;
import androidx.annotation.RequiresApi;
import androidx.core.app.NotificationCompat;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.player.CoreMediaPlayer;
import com.frostwire.android.gui.NotificationUpdateDaemon;
import com.frostwire.android.gui.activities.DownloadFinishedActivity;
import com.frostwire.android.gui.activities.MainActivity;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.search.AndroidRelayStack;
import com.frostwire.android.util.ForegroundNotificationRecorder;
import com.frostwire.android.util.IcebaseReports;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Android foreground service that keeps the BitTorrent engine and the relay (IceBridge) stack alive
 * while the app is in the background, shows the permanent status notification and posts
 * download-finished notifications. It publishes its lifecycle as one of the {@code
 * IEngineService.STATE_*} constants. {@link Engine} is the entry point other code should use; only
 * one instance is current at a time and it is reachable through {@link #getInstance()}.
 */
public class EngineForegroundService extends Service implements IEngineService {
  private static final Logger LOG = Logger.getLogger(EngineForegroundService.class);

  private static final long[] VENEZUELAN_VIBE = buildVenezuelanVibe();

  private static final String SHUTDOWN_ACTION = "com.frostwire.android.engine.SHUTDOWN";

  private volatile byte state = STATE_UNSTARTED;
  private static volatile EngineForegroundService instance;
  private final AtomicReference<Byte> stateReference = new AtomicReference<>(STATE_UNSTARTED);
  private static final Object INSTANCE_LOCK = new Object();
  private final Object relayLock = new Object();
  private final RelayServiceGeneration engineGeneration = new RelayServiceGeneration();
  private final RelayServiceGeneration relayGeneration = new RelayServiceGeneration();
  private final ConfigurationRepository.OnPreferenceChangeListener relayPreferences =
      key -> {
        if (Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY.equals(key)
            || Constants.PREF_KEY_NETWORK_BITTORRENT_ON_VPN_ONLY.equals(key)) {
          if (!AndroidRelayStack.isNetworkAllowed()) {
            Engine.instance().stopServices(true);
          } else {
            Engine.instance().resumeServicesIfDisconnected();
          }
          ensureRelayStack(true, null);
        } else if (Constants.PREF_KEY_ICEBRIDGE_USE_RUST_RELAY.equals(key)) {
          synchronized (relayLock) {
            // Remote stacks have no local server. An in-flight start may have read the old setting.
            if (this.relayStack != null && this.relayStack.server() == null) return;
            stopRelayStack();
          }
          ensureRelayStack(false, null);
        } else if (Constants.PREF_KEY_ICEBRIDGE_ENABLED.equals(key)) {
          ensureRelayStack(true, null);
        }
      };

  /**
   * Instance field with the same value (14) as {@link IEngineService#STATE_DISCONNECTED}; it hides
   * the interface constant and is not used to read the state.
   */
  public byte STATE_DISCONNECTED = 14;

  private NotificationUpdateDaemon notificationUpdateDaemon;
  private NotifiedStorage notifiedStorage;
  private volatile AndroidRelayStack relayStack;
  private volatile boolean foregroundReady;
  private final com.frostwire.android.search.RelayStartupTracker relayStartup =
      new com.frostwire.android.search.RelayStartupTracker(android.os.SystemClock::elapsedRealtime);
  private final android.os.Handler relayStartupHandler =
      new android.os.Handler(android.os.Looper.getMainLooper());
  private final Runnable relayStartupTick =
      new Runnable() {
        @Override
        public void run() {
          if (instance != EngineForegroundService.this
              || !foregroundReady
              || Engine.instance().wasShutdown()) return;
          if (!AndroidRelayStack.isParticipationEnabled()) {
            stopRelayStack();
            return;
          }
          com.frostwire.android.search.RelayStartupTracker.Snapshot status =
              relayStartup.snapshot();
          if (relayStartup.retryDue()) {
            ensureRelayStack(false, null);
            return;
          }
          if (status.state() == com.frostwire.android.search.RelayStartupTracker.State.STARTING
              || status.state() == com.frostwire.android.search.RelayStartupTracker.State.DRAINING
              || status.state()
                  == com.frostwire.android.search.RelayStartupTracker.State.RETRY_WAIT) {
            relayStartupHandler.postDelayed(this, 1000);
          }
        }
      };

  /**
   * Returns an immutable snapshot of the relay (IceBridge) startup progress: its state and retry
   * timing.
   */
  public com.frostwire.android.search.RelayStartupTracker.Snapshot getRelayStartupStatus() {
    return relayStartup.snapshot();
  }

  /**
   * Returns the live service instance, or null when the service is not created or was destroyed.
   * Volatile, safe from any thread.
   */
  public static EngineForegroundService getInstance() {
    return instance;
  }

  private static void resumeBTEngineTask(
      EngineForegroundService engineForegroundService, boolean wasShutdown, long generation) {
    if (!engineForegroundService.engineGeneration.isCurrent(generation)
        || instance != engineForegroundService
        || Engine.instance().wasShutdown()
        || !AndroidRelayStack.isNetworkAllowed()) {
      return;
    }
    LOG.info("resumeBTEngineTask(wasShutdown=" + wasShutdown, true);
    engineForegroundService.updateState(STATE_STARTING);
    BTEngine btEngine = BTEngine.getInstance();
    if (wasShutdown || btEngine.swig() == null) {
      btEngine.start();
    }
    if (wasShutdown) {
      TransferManager.instance().reset();
    }
    btEngine.resume();
    if (!engineForegroundService.engineGeneration.isCurrent(generation)
        || Engine.instance().wasShutdown()
        || !AndroidRelayStack.isNetworkAllowed()) {
      btEngine.pause();
      return;
    }
    TransferManager.instance().ensureTorrentsRestored();
    if (!engineForegroundService.engineGeneration.isCurrent(generation)) return;
    engineForegroundService.startRelayStack();
    if (!wasShutdown) {
      TransferManager.instance().forceReannounceTorrents();
    }
    if (!engineForegroundService.engineGeneration.isCurrent(generation)) return;
    engineForegroundService.updateState(STATE_STARTED);
    LOG.info("resumeBTEngineTask(): Engine started", true);
  }

  @Override
  public void onCreate() {
    super.onCreate();

    synchronized (INSTANCE_LOCK) {
      instance = this;
    }
    ConfigurationManager.instance().registerOnPreferenceChange(relayPreferences);

    LOG.info("EngineForegroundService::onCreate() - Initializing service");

    // Initialize state
    updateState(STATE_UNSTARTED);

    // Initialize helpers

    // Initialize Notified Storage in a background thread
    initializeNotifiedStorage();
    // Start notification daemon
    startPermanentNotificationUpdatesTask(this);
  }

  private void initializeNotifiedStorage() {
    LOG.info(
        "EngineForegroundService::initializeNotifiedStorage() - Initializing in background thread");
    final long generation = engineGeneration.current();
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.HIGH_PRIORITY,
        () -> {
          if (!engineGeneration.isCurrent(generation)) return;
          NotifiedStorage storage = new NotifiedStorage(getApplicationContext());
          if (engineGeneration.isCurrent(generation)) notifiedStorage = storage;
          LOG.info(
              "EngineForegroundService::initializeNotifiedStorage() - Initialization complete");
        });
  }

  @Override
  public int onStartCommand(Intent intent, int flags, int startId) {
    LOG.info("EngineForegroundService::onStartCommand() - Starting foreground service");
    LOG.info(
        "EngineForegroundService::onStartCommand() - intent: "
            + intent
            + " flags: "
            + flags
            + " startId: "
            + startId);

    boolean isNullIntentRestart = intent == null;
    boolean isAppInForeground = SystemUtils.isAppInForeground(this);
    EngineForegroundStartPolicy.Action startAction =
        EngineForegroundStartPolicy.resolve(
            Build.VERSION.SDK_INT, isNullIntentRestart, isAppInForeground);

    if (startAction == EngineForegroundStartPolicy.Action.STOP_BACKGROUND_RESTART) {
      LOG.warn(
          "EngineForegroundService::onStartCommand() - Skipping foreground promotion for background sticky restart");
      stopSelf();
      return START_NOT_STICKY;
    }

    Notification notification = createPersistentNotification();
    if (!tryShowPersistentNotification(notification, isNullIntentRestart, isAppInForeground)) {
      return START_NOT_STICKY;
    }
    foregroundReady = true;
    IcebaseReports.working(this, true);

    if (intent != null && SHUTDOWN_ACTION.equals(intent.getAction())) {
      LOG.info("EngineForegroundService::onStartCommand() - Received SHUTDOWN_ACTION");
      shutdown();
      return START_NOT_STICKY;
    }
    Engine.instance().onForegroundServiceCreated(this);

    if (!acceptsStarts() || Engine.instance().wasShutdown()) {
      stopSelf();
      return START_NOT_STICKY;
    }

    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          if (instance == this && acceptsStarts()) cancelAllNotificationsTask(this);
        });

    startServices();
    if (intent == null) return START_NOT_STICKY;
    LOG.info("FrostWire's EngineService started by this intent:");
    LOG.info("FrostWire:" + intent);
    LOG.info("FrostWire: flags:" + flags + " startId: " + startId);

    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC, () -> startPermanentNotificationUpdatesTask(this));

    return START_STICKY;
  }

  /**
   * Android calls this on the main thread when a foreground service reaches the time limit of its
   * type, and kills the app if the service isn't gone a few seconds later. The type this service
   * uses on Android 14+ has no limit (see {@link #foregroundType()}), so it isn't expected; it
   * stays in case a system or a phone maker adds one (frostwire/frostwire#1676).
   *
   * <p>So nothing here may wait: the service leaves the foreground and stops first. The engine
   * pause (transfers are paused as for a lost connection, so they resume when the user returns to
   * the app) is queued on the downloader thread by {@link #stopServices(boolean)}, and the engine's
   * own flags, which keep the service from being started again, are set from a background thread,
   * because {@link Engine#stopServices(boolean)} waits for the engine's lock.
   */
  @Override
  public void onTimeout(int startId, int fgsType) {
    LOG.warn(
        "EngineForegroundService::onTimeout() - foreground service type "
            + fgsType
            + " reached its time limit, stopping startId="
            + startId);
    try {
      stopForeground(Service.STOP_FOREGROUND_REMOVE);
      IcebaseReports.working(this, false);
    } catch (Throwable t) {
      LOG.error("EngineForegroundService::onTimeout() - could not leave the foreground", t);
    }
    try {
      stopServices(true);
    } catch (Throwable t) {
      LOG.error("EngineForegroundService::onTimeout() - could not queue the engine pause", t);
    }
    // Whatever happened above: stopping is what the system waits for.
    stopSelf();
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          try {
            Engine.instance().stopServices(true);
          } catch (Throwable t) {
            LOG.error("EngineForegroundService::onTimeout() - could not flag the engine", t);
          }
        });
  }

  private boolean tryShowPersistentNotification(
      Notification notification, boolean isNullIntentRestart, boolean isAppInForeground) {
    try {
      showPersistentNotification(notification);
      return true;
    } catch (RuntimeException e) {
      // Android 12+ can refuse the promotion when the app is not allowed to start a
      // foreground service. Swallowing the failure and returning would still leave the
      // pending startForegroundService() requirement unmet, so the system would later kill
      // the process with a RemoteServiceException. Fully stop the service instead; stopSelf()
      // clears the requirement even when multiple startIds are pending.
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
          && e instanceof ForegroundServiceStartNotAllowedException) {
        LOG.warn(
            "EngineForegroundService::tryShowPersistentNotification() - Foreground promotion not allowed. "
                + "nullIntentRestart="
                + isNullIntentRestart
                + " appInForeground="
                + isAppInForeground,
            e);
      } else {
        LOG.error(
            "EngineForegroundService::tryShowPersistentNotification() - Foreground promotion failed",
            e);
      }
      stopSelf();
      return false;
    }
  }

  /**
   * specialUse where it exists: Android 15+ stops a dataSync service after 6 hours in the
   * background and kills the app if it isn't gone seconds later (frostwire/frostwire#1702).
   */
  @RequiresApi(Build.VERSION_CODES.Q)
  private static int foregroundType() {
    return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ? ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
  }

  private void showPersistentNotification(Notification notification) {
    ForegroundNotificationRecorder.record(
        ForegroundNotificationRecorder.ENGINE, this, notification);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(Constants.NOTIFICATION_FROSTWIRE_STATUS, notification, foregroundType());
    } else {
      startForeground(Constants.NOTIFICATION_FROSTWIRE_STATUS, notification);
    }
  }

  @Override
  public void onDestroy() {
    foregroundReady = false;
    IcebaseReports.working(this, false);
    // The router lives in this process: without the foreground service the system may kill it
    AndroidI2pRouter.onServiceDestroyed(this);
    engineGeneration.retire();
    relayGeneration.retire();
    stopRelayStack();
    ConfigurationManager.instance().unregisterOnPreferenceChange(relayPreferences);
    synchronized (INSTANCE_LOCK) {
      if (instance == this) {
        instance = null;
      }
    }
    super.onDestroy();
    Engine.instance().onForegroundServiceDestroyed(this);
    LOG.info("EngineForegroundService::onDestroy() - Stopping service");

    if (notificationUpdateDaemon != null) {
      cancelAllNotificationsTask(this);
      notificationUpdateDaemon.stop();
    }
    // A recreated service gets a new generation. No public sockets belong
    // to a destroyed service, even when libtorrent remains in the process.
  }

  private void startRelayStack() {
    ensureRelayStack(false, null);
  }

  /** Whether the distributed-search / IceBridge stack is running. */
  public boolean isRelayStackRunning() {
    return relayStack != null && mayParticipate(relayGeneration.current());
  }

  boolean acceptsStarts() {
    return foregroundReady && engineGeneration.isCurrent(engineGeneration.current());
  }

  /** Live relay stack, or {@code null} if not started. Used by Distributed Search settings. */
  @Nullable
  public AndroidRelayStack getRelayStack() {
    return isRelayStackRunning() ? relayStack : null;
  }

  /**
   * Start the relay stack if missing, or force-restart it. Runs off the main thread. Used from
   * Settings when identity shows "Not initialized" or the peer directory is unavailable.
   *
   * @param forceRestart if true, tear down an existing stack first
   * @param done optional callback on the main thread (may be null)
   */
  public void ensureRelayStack(boolean forceRestart, Runnable done) {
    if (relayStartup.busy()) {
      if (done != null) SystemUtils.postToUIThread(done);
      return;
    }
    if (forceRestart) {
      stopRelayStack();
    }
    if (isRelayStackRunning()) {
      if (done != null) SystemUtils.postToUIThread(done);
      return;
    }
    final long generation = relayGeneration.current();
    if (!mayParticipate(generation)) {
      if (done != null) SystemUtils.postToUIThread(done);
      return;
    }
    final long attempt = relayStartup.begin(forceRestart);
    if (attempt == 0) return;
    relayStartupHandler.removeCallbacks(relayStartupTick);
    relayStartupHandler.post(relayStartupTick);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          boolean running = false;
          try {
            if (relayStack == null
                && mayParticipate(generation)
                && relayStartup.permitted(attempt)) {
              BTEngine btEngine = BTEngine.getInstance();
              File homeDir = BTEngine.ctx != null ? BTEngine.ctx.homeDir : null;
              if (homeDir == null) {
                LOG.warn("EngineForegroundService::ensureRelayStack: no libtorrent homeDir");
                relayStartup.failed(
                    attempt, new IllegalStateException("BitTorrent storage not ready"));
              } else {
                // First-run PoW identity mining can take several seconds.
                AndroidRelayStack started =
                    AndroidRelayStack.start(
                        this,
                        homeDir,
                        btEngine,
                        () -> mayParticipate(generation) && relayStartup.permitted(attempt),
                        new AndroidRelayStack.StartupObserver() {
                          @Override
                          public void phase(
                              com.frostwire.android.search.RelayStartupTracker.Phase phase) {
                            relayStartup.phase(attempt, phase);
                          }

                          @Override
                          public void failed(Throwable error) {
                            relayStartup.failed(attempt, error);
                          }
                        });
                boolean adopted = false;
                synchronized (relayLock) {
                  if (started != null
                      && mayParticipate(generation)
                      && relayStartup.accept(attempt)) {
                    relayStack = started;
                    adopted = true;
                    running = true;
                  }
                }
                if (started != null && !adopted) {
                  started.close();
                }
              }
            }
          } catch (Throwable t) {
            relayStartup.failed(attempt, t);
            LOG.warn("EngineForegroundService::ensureRelayStack failed", t);
          } finally {
            relayStartup.finish(attempt, running);
          }
          if (done != null) {
            SystemUtils.postToUIThread(done);
          }
        });
  }

  private void stopRelayStack() {
    final AndroidRelayStack stack;
    synchronized (relayLock) {
      relayGeneration.invalidate();
      relayStartup.cancel();
      relayStartupHandler.removeCallbacks(relayStartupTick);
      stack = relayStack;
      relayStack = null;
      if (stack != null) {
        stack.deactivate();
      }
    }
    if (stack != null) {
      SystemUtils.postToHandler(SystemUtils.HandlerThreadName.HIGH_PRIORITY, stack::close);
    }
  }

  private boolean mayParticipate(long generation) {
    return foregroundReady
        && relayGeneration.isCurrent(generation)
        && instance == this
        && !Engine.instance().wasShutdown()
        && AndroidRelayStack.isParticipationEnabled();
  }

  @Nullable
  @Override
  public IBinder onBind(Intent intent) {
    return null; // No binding required
  }

  private Notification createPersistentNotification() {
    PendingIntent showFrostWireIntent = null;
    try {
      NotificationManager notificationManager =
          (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      if (notificationManager != null) {
        NotificationChannel channel =
            notificationManager.getNotificationChannel(Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID);
        if (channel == null) {
          channel =
              new NotificationChannel(
                  Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID,
                  "FrostWire",
                  NotificationManager.IMPORTANCE_LOW);
          channel.setSound(null, null);
          notificationManager.createNotificationChannel(channel);
        }
      }

      showFrostWireIntent =
          PendingIntent.getActivity(
              this,
              0,
              new Intent(this, MainActivity.class)
                  .setAction(Constants.ACTION_SHOW_TRANSFERS)
                  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK),
              PendingIntent.FLAG_IMMUTABLE);

      PendingIntent shutdownIntent =
          PendingIntent.getActivity(
              this,
              1,
              new Intent(this, MainActivity.class)
                  .setAction(Constants.ACTION_REQUEST_SHUTDOWN)
                  .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_CLEAR_TASK),
              PendingIntent.FLAG_IMMUTABLE);

      if (EngineStatusNotificationStylePolicy.resolve(Build.VERSION.SDK_INT)
          == EngineStatusNotificationStylePolicy.Style.SIMPLE_NOTIFICATION) {
        return buildSimplePersistentNotification(showFrostWireIntent);
      }

      try {
        RemoteViews remoteViews =
            new RemoteViews(getPackageName(), R.layout.view_permanent_status_notification);
        remoteViews.setOnClickPendingIntent(R.id.view_permanent_status_shutdown, shutdownIntent);
        remoteViews.setOnClickPendingIntent(
            R.id.view_permanent_status_text_title, showFrostWireIntent);

        Notification notification =
            new NotificationCompat.Builder(this, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.drawable.frostwire_notification_flat)
                .setCustomContentView(remoteViews)
                .setContentIntent(showFrostWireIntent)
                .setOngoing(true)
                .build();

        LOG.info(
            "createPersistentNotification() created notification with RemoteViews successfully");
        return notification;
      } catch (Throwable e) {
        LOG.error(
            "Failed to create notification with RemoteViews in EngineForegroundService, using fallback",
            e);
        return buildSimplePersistentNotification(showFrostWireIntent);
      }
    } catch (Throwable t) {
      LOG.warn("createPersistentNotification() failed, using minimal notification", t);
      return buildSimplePersistentNotification(showFrostWireIntent);
    }
  }

  private Notification buildSimplePersistentNotification(PendingIntent showFrostWireIntent) {
    return new NotificationCompat.Builder(this, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.frostwire_notification_flat)
        .setContentTitle("FrostWire")
        .setContentText("FrostWire is running")
        .setContentIntent(showFrostWireIntent)
        .setOngoing(true)
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .build();
  }

  /**
   * Stops the permanent notification daemon, shuts the {@link Engine} down, removes the foreground
   * notification and stops the service itself.
   */
  public void shutdown() {
    LOG.info("EngineForegroundService::shutdown() - Performing shutdown");
    if (notificationUpdateDaemon != null) {
      notificationUpdateDaemon.stop();
    }
    Engine.instance().shutdown();
    stopForeground(Service.STOP_FOREGROUND_REMOVE);
    IcebaseReports.working(this, false);
    stopSelf();
  }

  private static void cancelAllNotificationsTask(EngineForegroundService engineForegroundService) {
    try {
      NotificationManager notificationManager =
          (NotificationManager) engineForegroundService.getSystemService(NOTIFICATION_SERVICE);
      if (notificationManager != null) {
        for (int notificationId : Constants.engineOwnedNotificationIds()) {
          notificationManager.cancel(notificationId);
        }
      } else {
        LOG.warn(
            "EngineForegroundService::cancelAllNotificationsTask(EngineForegroundService) notificationManager is null");
      }
    } catch (Throwable t) {
      LOG.warn(
          "EngineForegroundService::cancelAllNotificationsTask(EngineForegroundService)"
              + t.getMessage(),
          t);
    }
  }

  private static void startPermanentNotificationUpdatesTask(
      EngineForegroundService engineForegroundService) {
    if (instance != engineForegroundService
        || !engineForegroundService.engineGeneration.isCurrent(
            engineForegroundService.engineGeneration.current())) {
      return;
    }
    try {
      if (engineForegroundService.notificationUpdateDaemon == null) {
        engineForegroundService.notificationUpdateDaemon =
            new NotificationUpdateDaemon(engineForegroundService.getApplicationContext());
      } else {
        LOG.warn(
            "EngineForegroundService::startPermanentNotificationUpdatesTask(EngineService) notificationUpdateDaemon is not null");
      }
      engineForegroundService.notificationUpdateDaemon.start();
    } catch (Throwable t) {
      LOG.warn(t.getMessage(), t);
    }
  }

  @Override
  public CoreMediaPlayer getMediaPlayer() {
    return null;
  }

  @Override
  public byte getState() {
    return state;
  }

  /** Returns true when the state is {@code STATE_STARTED}. */
  public boolean isStarted() {
    return getState() == STATE_STARTED;
  }

  /** Returns true when the state is {@code STATE_STARTING}. */
  public boolean isStarting() {
    return getState() == STATE_STARTING;
  }

  /** Returns true when the state is {@code STATE_STOPPED}. */
  public boolean isStopped() {
    return getState() == STATE_STOPPED;
  }

  /** Returns true when the state is {@code STATE_STOPPING}. */
  public boolean isStopping() {
    return getState() == STATE_STOPPING;
  }

  /**
   * Returns true when the state is {@code STATE_DISCONNECTED}: stopped because the network is not
   * allowed.
   */
  public boolean isDisconnected() {
    return getState() == STATE_DISCONNECTED;
  }

  @Override
  public void startServices() {
    startServices(false);
  }

  /**
   * Starts the BitTorrent engine, restores the transfers and brings the relay stack up, on the
   * DOWNLOADER handler thread. Does nothing if the service is no longer current, the user shut the
   * app down, the network is not allowed, the terms of service were not accepted, external storage
   * is not mounted or it is already starting. If already started with the relay stack down, only
   * the relay stack is restarted.
   *
   * @param wasShutdown true when restarting after a shutdown, which restarts the BitTorrent engine
   *     and resets the transfer manager
   */
  public synchronized void startServices(boolean wasShutdown) {
    LOG.info("startServices(wasShutdown=" + wasShutdown + ")", true);
    final long generation = engineGeneration.current();
    if (!acceptsStarts()
        || !engineGeneration.isCurrent(generation)
        || Engine.instance().wasShutdown()
        || instance != this
        || !AndroidRelayStack.isNetworkAllowed()) {
      return;
    }
    // hard check for TOS
    if (!ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_GUI_TOS_ACCEPTED)) {
      return;
    }

    if (!SystemUtils.isPrimaryExternalStorageMounted()) {
      return;
    }

    if (isStarted()) {
      if (relayStack == null) {
        LOG.info("startServices() - engine up but IceBridge down, restarting relay stack");
        startRelayStack();
      } else {
        LOG.info("startServices() - aborting, it's already started", true);
      }
      return;
    }

    if (isStarting()) {
      LOG.info("startServices() - aborting, it's already starting", true);
      return;
    }

    LOG.info("startServices() - invoking resumeBTEngineTask, wasShutdown=" + wasShutdown);
    updateState(STATE_STARTING);
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.DOWNLOADER,
        () -> resumeBTEngineTask(this, wasShutdown, generation));
  }

  /**
   * Retires the current start generation, stops the relay stack and pauses the BitTorrent engine on
   * the DOWNLOADER handler thread. Does nothing further if already stopped or stopping.
   *
   * @param disconnected true to end in {@code STATE_DISCONNECTED} (network not allowed) instead of
   *     {@code STATE_STOPPED}
   */
  public synchronized void stopServices(boolean disconnected) {
    engineGeneration.retire();
    relayGeneration.retire();
    stopRelayStack();
    if (state == STATE_STOPPED || state == STATE_STOPPING) {
      LOG.info("EngineForegroundService::stopServices() - Already stopped or stopping");
      return;
    }
    updateState(STATE_STOPPING);
    LOG.info("EngineForegroundService::stopServices() - Pausing BTEngine");
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.DOWNLOADER,
        () -> {
          TransferManager.instance().onShutdown(disconnected);
          BTEngine.getInstance().pause();
          updateState(disconnected ? STATE_DISCONNECTED : STATE_STOPPED);
        });
  }

  /**
   * Posts the "download finished" notification, whose tap opens {@code MainActivity} on the
   * Completed tab and the finished file. A non-null info-hash already notified before is skipped,
   * otherwise it is recorded; the channel's vibration follows the user's preference.
   *
   * @param displayName the name of the download
   * @param file the finished file, opened by the tap
   * @param infoHash 40-character hex info-hash used to avoid duplicates, or null to always notify
   */
  public void notifyDownloadFinished(String displayName, File file, String infoHash) {
    try {
      NotifiedStorage storage = notifiedStorage;
      if (storage != null && storage.contains(infoHash)) {
        return;
      }
      if (storage != null) {
        storage.add(infoHash);
      }

      Context context = getApplicationContext();
      PendingIntent pi = DownloadFinishedActivity.createPendingIntent(context, file);
      NotificationManager manager =
          (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
      Notification notification =
          new NotificationCompat.Builder(context, Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID)
              .setWhen(System.currentTimeMillis())
              .setContentText(getString(R.string.download_finished))
              .setContentTitle(getString(R.string.download_finished))
              .setSmallIcon(getNotificationIcon())
              .setContentIntent(pi)
              .setNumber(TransferManager.instance().getDownloadsToReview())
              .setAutoCancel(true)
              .build();
      if (manager != null) {
        NotificationChannel channel =
            new NotificationChannel(
                Constants.FROSTWIRE_NOTIFICATION_CHANNEL_ID,
                "FrostWire",
                NotificationManager.IMPORTANCE_MIN);
        channel.setSound(null, null);
        channel.setVibrationPattern(
            ConfigurationManager.instance().vibrateOnFinishedDownload() ? VENEZUELAN_VIBE : null);
        manager.createNotificationChannel(channel);
        manager.notify(Constants.NOTIFICATION_DOWNLOAD_TRANSFER_FINISHED, notification);
      }
    } catch (Throwable e) {
      LOG.error("Error creating notification for download finished", e);
    }
  }

  private void updateState(byte newState) {
    stateReference.set(newState);
    state = stateReference.get();
    LOG.info("EngineForegroundService::updateState() - Updated state to: " + newState);
  }

  private int getNotificationIcon() {
    return R.drawable.frostwire_notification_flat;
  }

  private static long[] buildVenezuelanVibe() {

    long shortVibration = 80;
    long mediumVibration = 100;
    long shortPause = 100;
    long mediumPause = 150;
    long longPause = 180;

    return new long[] {
      0,
      shortVibration,
      longPause,
      shortVibration,
      shortPause,
      shortVibration,
      shortPause,
      shortVibration,
      mediumPause,
      mediumVibration
    };
  }
}
