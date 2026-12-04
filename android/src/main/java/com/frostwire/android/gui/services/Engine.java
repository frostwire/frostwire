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

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.telephony.TelephonyManager;
import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.player.CoreMediaPlayer;
import com.frostwire.android.gui.AndroidSearchEngines;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Process-wide facade over {@link EngineForegroundService}. It starts and stops the foreground
 * service on request, remembers a start asked for before the service exists and replays it once the
 * service is created, tracks whether the user shut the app down or the network was lost ({@code
 * disconnected}), and exposes the shared thread pool and media player. Most methods are
 * synchronized.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Engine implements IEngineService {

  private static final Logger LOG = Logger.getLogger(Engine.class);

  private static final ExecutorService MAIN_THREAD_POOL = new EngineThreadPool();

  private EngineBroadcastReceiver receiver;

  // the startServices call is a special call that can be made
  // to early (relatively speaking) during the application startup
  // the creation of the service is not (and can't be) synchronized
  // with the main activity resume.
  private boolean pendingStartServices = false;

  // startForegroundService() was called and the service has neither promoted itself with
  // startForeground() nor been destroyed. Stopping it in that window crashes the app with
  // ForegroundServiceDidNotStartInTimeException (frostwire/frostwire#1387).
  private boolean foregroundStartPending;

  private EngineForegroundService engineForegroundService;

  private volatile boolean wasShutdown;
  private volatile boolean disconnected;

  private CoreMediaPlayer mediaPlayer;

  private Engine() {}

  /**
   * Returns true after the engine was stopped by {@link #shutdown()} or an explicit stop, until a
   * later start clears the flag. Volatile, readable from any thread.
   */
  public boolean wasShutdown() {
    return wasShutdown;
  }

  private static class Loader {
    static final Engine INSTANCE = new Engine();
  }

  /** Returns the singleton, created lazily by class initialization. */
  public static Engine instance() {
    return Engine.Loader.INSTANCE;
  }

  /**
   * Initialize Engine during application creation.
   *
   * @param application the Application context
   */
  public void onApplicationCreate(Application application) {
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          LOG.info("Engine::onApplicationCreate(): Starting EngineForegroundService...");
          mediaPlayer = new ApolloMediaPlayer();
          synchronized (this) {
            if (!wasShutdown) startEngineService(application);
          }
        });
  }

  @Override
  public CoreMediaPlayer getMediaPlayer() {
    return mediaPlayer;
  }

  private synchronized EngineForegroundService getForegroundService() {
    EngineForegroundService liveService = EngineForegroundService.getInstance();
    engineForegroundService =
        liveService != null && liveService.acceptsStarts() ? liveService : null;
    return engineForegroundService;
  }

  synchronized void onForegroundServiceCreated(EngineForegroundService service) {
    foregroundStartPending = false;
    if (service == null || !service.acceptsStarts()) return;
    engineForegroundService = service;
    if (pendingStartServices) {
      boolean restartAfterShutdown = wasShutdown;
      pendingStartServices = false;
      wasShutdown = false;
      service.startServices(restartAfterShutdown);
    }
  }

  synchronized void onForegroundServiceDestroyed(EngineForegroundService service) {
    foregroundStartPending = false;
    if (engineForegroundService == service) {
      engineForegroundService = null;
    }
    if (pendingStartServices && EngineForegroundService.getInstance() == null) {
      startEngineService(getApplication());
    }
  }

  /**
   * Returns the state of the foreground service, one of the {@code IEngineService.STATE_*}
   * constants, or {@code STATE_INVALID} when no usable service exists.
   */
  public byte getState() {
    EngineForegroundService service = getForegroundService();
    return service != null ? service.getState() : IEngineService.STATE_INVALID;
  }

  /** Returns true if the foreground service exists and its state is {@code STATE_STARTED}. */
  public boolean isStarted() {
    EngineForegroundService service = getForegroundService();
    return service != null && service.isStarted();
  }

  /** Returns true if the foreground service exists and its state is {@code STATE_STARTING}. */
  public boolean isStarting() {
    EngineForegroundService service = getForegroundService();
    return service != null && service.isStarting();
  }

  /** Returns true if the foreground service exists and its state is {@code STATE_STOPPED}. */
  public boolean isStopped() {
    EngineForegroundService service = getForegroundService();
    return service != null && service.isStopped();
  }

  /** Returns true if the foreground service exists and its state is {@code STATE_STOPPING}. */
  public boolean isStopping() {
    EngineForegroundService service = getForegroundService();
    return service != null && service.isStopping();
  }

  /**
   * Returns true when services were stopped because the network is not allowed (no connection, or
   * Wi-Fi-only and VPN-only rules), as opposed to a user stop.
   */
  public boolean isDisconnected() {
    EngineForegroundService service = getForegroundService();
    return disconnected || (service != null && service.isDisconnected());
  }

  /**
   * IceBridge distributed search and TORRENT_FETCH must work after the user leaves and comes back
   * hours later. If the stack was reaped or never started, bring it up and wait until the search
   * transport is wired (or {@code timeoutMs} elapses). Call from a background thread — never the UI
   * thread. No-op when already ready.
   */
  public void ensureDistributedSearchReady(long timeoutMs) {
    if (wasShutdown
        || !com.frostwire.android.search.AndroidRelayStack.isParticipationEnabled()
        || AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID).isReady()) {
      return;
    }
    LOG.info("Engine: IceBridge down at search time — restarting");
    long budgetMs = Math.max(0L, timeoutMs);
    long startedAt = System.nanoTime();
    ensureServicesRunning();
    EngineForegroundService svc = getForegroundService();
    if (svc != null && !svc.isRelayStackRunning()) {
      CountDownLatch latch = new CountDownLatch(1);
      svc.ensureRelayStack(false, latch::countDown);
      try {
        long remaining =
            Math.max(0L, budgetMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        if (remaining > 0 && !latch.await(remaining, TimeUnit.MILLISECONDS)) {
          LOG.warn("Engine: IceBridge restart timed out");
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    while (!wasShutdown
        && com.frostwire.android.search.AndroidRelayStack.isParticipationEnabled()
        && !AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID).isReady()
        && TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt) < budgetMs) {
      if (getForegroundService() == null) {
        ensureServicesRunning();
      }
      try {
        long remaining = budgetMs - TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);
        if (remaining > 0) {
          Thread.sleep(Math.min(200L, remaining));
        }
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return;
      }
    }
    if (!AndroidSearchEngines.byId(SearchEngineID.DISTRIBUTED_ID).isReady()) {
      LOG.warn("Engine: IceBridge still not ready after " + timeoutMs + "ms");
    }
  }

  @Override
  public synchronized void startServices() {
    LOG.info("Engine::startServices(): Requesting startServices from EngineForegroundService");
    if (!com.frostwire.android.search.AndroidRelayStack.isNetworkAllowed()) {
      if (!wasShutdown) disconnected = true;
      return;
    }
    disconnected = false;
    EngineForegroundService service = getForegroundService();
    if (service != null) {
      boolean restartAfterShutdown = wasShutdown;
      pendingStartServices = false;
      wasShutdown = false;
      service.startServices(restartAfterShutdown);
    } else {
      pendingStartServices = true;
      // A stopped instance may still be awaiting onDestroy. Never reuse it.
      if (EngineForegroundService.getInstance() == null) {
        startEngineService(getApplication());
      }
    }
  }

  private synchronized void ensureServicesRunning() {
    if (!wasShutdown) startServices();
  }

  /**
   * Starts the services again if they were stopped because the network was not allowed; does
   * nothing otherwise.
   */
  public synchronized void resumeServicesIfDisconnected() {
    if (disconnected) startServices();
  }

  /**
   * Stops the BitTorrent and relay services and marks the engine as shut down. An automatic stop
   * caused by the network ({@code disconnected} true) is ignored after an explicit shutdown, so a
   * late connectivity broadcast cannot revive it.
   *
   * @param disconnected true when stopping because the network is not allowed, which makes the
   *     engine start again when the network returns
   */
  public synchronized void stopServices(boolean disconnected) {
    // A later connectivity broadcast must not turn an explicit stop into auto-resume.
    if (disconnected && wasShutdown && !this.disconnected) return;
    LOG.info("Stopping Engine services...");
    this.disconnected = disconnected;
    stopEngineService(disconnected);
  }

  private synchronized void startEngineService(Context context) {
    if (context == null) return;
    Intent serviceIntent = new Intent(context, EngineForegroundService.class);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      // Check if conditions are appropriate for starting the service
      if (!SystemUtils.isAppInForeground(context)) {
        LOG.warn("Engine::startEngineService() - App is not in foreground, delaying start.");
        return; // Delay or prevent the start if app is not in foreground
      }
    }
    try {
      ContextCompat.startForegroundService(context, serviceIntent);
      foregroundStartPending = true;
      registerStatusReceiver(context);

    } catch (Throwable t) {
      LOG.error(
          "Engine::startEngineService() - Failed starting foreground service: " + t.getMessage(),
          t);
    }
  }

  private synchronized void stopEngineService(boolean disconnected) {
    wasShutdown = true;
    pendingStartServices = false;
    EngineForegroundService service = getForegroundService();
    if (service != null) {
      service.stopServices(disconnected);
    }
    if (foregroundStartPending) {
      // Don't stop a service that still owes startForeground(): the system kills the app for it.
      // The service checks wasShutdown() right after promoting itself and stops itself then.
      LOG.info("Engine::stopEngineService() - start pending, the service will stop once promoted");
      return;
    }
    Context context = getApplication();
    if (context != null) {
      Intent serviceIntent = new Intent(context, EngineForegroundService.class);
      context.stopService(serviceIntent);
    }
  }

  @Override
  public Application getApplication() {
    return (Application) MainApplication.context();
  }

  /**
   * Tip: Try using SystemUtils.HandlerFactory.postTo(one of few predetermined threads, run) if
   * possible
   */
  public ExecutorService getThreadPool() {
    return MAIN_THREAD_POOL;
  }

  /**
   * Posts the "download finished" notification through the foreground service, if it is running.
   * The same info-hash is notified only once, tracked in persistent storage.
   *
   * @param displayName the name shown for the download
   * @param file the finished file, whose path travels in the notification intent
   * @param optionalInfoHash 40-character hex info-hash used to avoid repeating the notification, or
   *     null to notify unconditionally
   */
  public void notifyDownloadFinished(String displayName, File file, String optionalInfoHash) {
    EngineForegroundService service = getForegroundService();
    if (service != null) {
      service.notifyDownloadFinished(displayName, file, optionalInfoHash);
    }
  }

  /**
   * Posts the "download finished" notification without an info-hash, so it is never deduplicated.
   * See {@link #notifyDownloadFinished(String, File, String)}.
   */
  public void notifyDownloadFinished(String displayName, File file) {
    notifyDownloadFinished(displayName, file, null);
  }

  @Override
  public synchronized void shutdown() {
    LOG.info("Engine::shutdown() Shutting down EngineForegroundService...");
    disconnected = false;
    stopEngineService(false);
  }

  private void registerStatusReceiver(Context context) {
    if (receiver != null) return;
    receiver = new EngineBroadcastReceiver();

    IntentFilter fileFilter = new IntentFilter();

    fileFilter.addAction(Intent.ACTION_MEDIA_BUTTON);
    fileFilter.addAction(Intent.ACTION_MEDIA_EJECT);
    fileFilter.addAction(Intent.ACTION_MEDIA_MOUNTED);
    fileFilter.addAction(Intent.ACTION_MEDIA_UNMOUNTED);
    fileFilter.addDataScheme("file");

    IntentFilter audioFilter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);

    IntentFilter telephonyFilter = new IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED);

    try {
      ContextCompat.registerReceiver(
          context, receiver, fileFilter, ContextCompat.RECEIVER_EXPORTED);
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }

    // Connectivity is now monitored through NetworkManager using modern NetworkCallback API
    // (replaces deprecated CONNECTIVITY_ACTION)
    // Register for local broadcasts from NetworkManager about network changes
    try {
      LocalBroadcastManager.getInstance(context)
          .registerReceiver(
              receiver, new IntentFilter(Constants.ACTION_NOTIFY_DATA_INTERNET_CONNECTION));
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }

    try {
      ContextCompat.registerReceiver(
          context, receiver, audioFilter, ContextCompat.RECEIVER_EXPORTED);
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }

    try {
      ContextCompat.registerReceiver(
          context, receiver, telephonyFilter, ContextCompat.RECEIVER_EXPORTED);
    } catch (Throwable t) {
      LOG.error(t.getMessage(), t);
    }
  }
}
