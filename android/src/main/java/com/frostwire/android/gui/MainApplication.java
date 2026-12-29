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

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import androidx.annotation.RequiresApi;
import com.frostwire.android.AndroidPlatform;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.core.DataStoreManager;
import com.frostwire.android.core.Telluride;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.gui.views.AbstractActivity;
import com.frostwire.android.util.FWImageLoader;
import com.frostwire.android.util.GooglePlayServices;
import com.frostwire.android.util.IcebaseReports;
import com.frostwire.android.util.PreviousAnrReporter;
import com.frostwire.android.util.RunStrict;
import com.frostwire.android.util.SavedStateSizes;
import com.frostwire.android.util.StaleWorkManagerJobs;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTContext;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.bittorrent.TorrentNetworkMode;
import com.frostwire.platform.Platforms;
import com.frostwire.platform.SystemPaths;
import com.frostwire.search.OldCrawlCache;
import com.frostwire.util.Logger;
import dalvik.system.ZipPathValidator;
import java.io.File;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.Executor;
import org.apache.commons.io.FileUtils;

/**
 * The {@link Application} subclass. {@code onCreate} runs on the main thread and does only the
 * critical-path work (StrictMode in debug builds, platform and application context, the {@link
 * NetworkManager} singleton); everything else is deferred to a MISC handler thread, including the
 * configuration, the {@link Engine}, the BitTorrent engine thread, theme loading, the image loader
 * and the search components.
 *
 * @author gubatron
 * @author aldenml
 */
public class MainApplication extends Application {

  private static final Logger LOG = Logger.getLogger(MainApplication.class);

  private static final Object appContextLock = new Object();

  private static Context appContext;
  private static volatile Throwable btEngineInitializationFailure;

  private Runnable startReports;

  @Override
  public void onCreate() {
    super.onCreate();
    ImageLoaderLifecycleCallbacks lifecycle = new ImageLoaderLifecycleCallbacks();
    startReports = IcebaseReports.prepare(this, () -> lifecycle.activityCount);

    // CRITICAL PATH ONLY: Keep UI thread work minimal for fast startup

    // Enable StrictMode in debug builds
    RunStrict.enableStrictModePolicies(BuildConfig.DEBUG);
    // Clear ZipPathValidator on Android 14+ (API 34+)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      ZipPathValidator.clearCallback();
    }

    // Set platform - needed early for system paths
    Platforms.set(new AndroidPlatform(this));

    // Store app context - needed early for singletons
    LOG.info("MainApplication::onCreate waiting for appContextLock");
    synchronized (appContextLock) {
      if (appContext == null) {
        appContext = this;
      }
    }
    LOG.info("MainApplication::onCreate DONE waiting for appContextLock");

    // NetworkManager is queried during early activity resume paths, so its singleton
    // must exist before deferred background initialization starts.
    NetworkManager.create(this);

    // DEFERRED INITIALIZATION: Move heavy work off UI thread
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, this::initializeInBackground);

    // Register lifecycle callbacks to handle app background/foreground transitions
    registerActivityLifecycleCallbacks(lifecycle);
  }

  /** Google's libraries bind through here too, see {@link GooglePlayServices}. */
  @Override
  public boolean bindService(Intent service, ServiceConnection conn, int flags) {
    return GooglePlayServices.mayBind(this, service) && super.bindService(service, conn, flags);
  }

  /** The variant for Android 10 and later. */
  @Override
  @RequiresApi(Build.VERSION_CODES.Q)
  public boolean bindService(Intent service, int flags, Executor executor, ServiceConnection conn) {
    return GooglePlayServices.mayBind(this, service)
        && super.bindService(service, flags, executor, conn);
  }

  /**
   * Performs heavy initialization work off the UI thread. This reduces onCreate() time from
   * 200-500ms to <100ms.
   *
   * <p>Note: NotificationUpdateDaemon will be started by EngineForegroundService to avoid duplicate
   * scheduling issues.
   */
  private void initializeInBackground() {
    LOG.info("MainApplication::initializeInBackground starting...");

    // Older versions' WorkManager jobs crash-looped the app at the 100-job limit (#1388).
    StaleWorkManagerJobs.remove(this);

    // Which kind of ANR ended previous runs, for Crashlytics (Android 11+, #1376).
    PreviousAnrReporter.reportPreviousAnrs(this);

    // Initialize DataStore + ConfigurationRepository (reads preferences from DataStore)
    DataStoreManager.initialize(this);
    // A DataStore sync can outlast instance()'s timeout. Resume on the same handler only
    // after the creator has published the migrated preferences.
    ConfigurationManager.create(
        this,
        () ->
            SystemUtils.postToHandler(
                SystemUtils.HandlerThreadName.MISC, this::onConfigurationReady));
  }

  private void onConfigurationReady() {
    startReports.run();
    // Set menu icons visible
    AbstractActivity.setMenuIconsVisible(true);

    // Initialize network state refresh
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> NetworkManager.queryNetworkStatusBackground(NetworkManager.instance()));

    // Start the engine (heavy initialization)
    Engine.instance().onApplicationCreate(this);

    // Start BitTorrent engine on dedicated thread
    // Now safe to start since ConfigurationManager is fully initialized
    new Thread(new BTEngineInitializer()).start();

    // Load theme asynchronously
    ThemeManager.loadSavedThemeModeAsync(ThemeManager::applyThemeMode);

    // Start image loader
    FWImageLoader.start(this);

    // Free the space of a cache that older versions kept
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.SEARCH_PERFORMER, () -> deleteOldCrawlCache(this));

    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.SEARCH_PERFORMER, SearchMediator::instance);

    // Pre-warm Telluride's version, on its own thread, so Settings > About shows it instantly.
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () ->
            LOG.info(
                "MainApplication::initializeInBackground -> Telluride version: "
                    + Telluride.version()));

    // Solve YouTube's player ahead of the first paste (seconds of CPU on a phone, once per player
    // version): on its own low-priority thread, after the app has settled.
    Thread warmUp =
        new Thread(
            () -> {
              try {
                Thread.sleep(8_000);
              } catch (InterruptedException e) {
                return;
              }
              Telluride.warmUp();
            },
            "Telluride-warm-up");
    warmUp.setDaemon(true);
    warmUp.setPriority(Thread.MIN_PRIORITY);
    warmUp.start();

    // Clean temp directory
    SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, MainApplication::cleanTemp);

    LOG.info("MainApplication::initializeInBackground complete");
  }

  /**
   * Returns the application context captured in {@code onCreate}, or null before the application
   * has been created.
   */
  public static Context context() {
    return appContext;
  }

  /**
   * Tells whether starting the BitTorrent engine failed during startup, as recorded by {@link
   * #recordBTEngineInitializationFailure}.
   */
  public static boolean hasBTEngineInitializationFailure() {
    return btEngineInitializationFailure != null;
  }

  /**
   * Remembers and logs the first failure to start the BitTorrent engine. Later calls are ignored,
   * and so is a null failure. Callable from any thread: the stored reference is volatile.
   *
   * @param failure what went wrong, or null (ignored)
   */
  public static void recordBTEngineInitializationFailure(Throwable failure) {
    if (failure == null || btEngineInitializationFailure != null) {
      return;
    }
    btEngineInitializationFailure = failure;
    LOG.error("BitTorrent engine initialization failed", failure);
  }

  @Override
  public void onLowMemory() {
    // Runs on the main thread: free memory only. clear() also wiped the disk cache here (#1389).
    FWImageLoader loader = FWImageLoader.getInstanceIfExists();
    if (loader != null) {
      loader.clearMemoryCache();
    }
    // Ensure FWImageLoader instance is healthy after memory pressure
    FWImageLoader.ensureHealthyInstance(this);
    super.onLowMemory();
  }

  @Override
  @SuppressWarnings("deprecation") // TRIM_MEMORY_MODERATE deprecated API 35; value unchanged
  public void onTrimMemory(int level) {
    super.onTrimMemory(level);
    if (level >= TRIM_MEMORY_MODERATE) {
      // On moderate to severe memory pressure, ensure our FWImageLoader is healthy
      FWImageLoader.ensureHealthyInstance(this);
    }
  }

  /** Deletes the folder in which older versions kept a search cache that no search used. */
  static void deleteOldCrawlCache(Context context) {
    if (context.getExternalFilesDir(null) != null) { // null while the storage isn't available
      OldCrawlCache.delete(SystemUtils.getCacheDir(context, "search"));
    }
  }

  // don't try to refactor this into an async call since this guy runs on a thread
  // outside the Engine thread pool
  static class BTEngineInitializer implements Runnable {
    BTEngineInitializer() {}

    public void run() {
      try {
        SystemPaths paths = Platforms.get().systemPaths();

        BTContext ctx = new BTContext();
        ctx.homeDir = paths.libtorrent();
        ctx.torrentsDir = paths.torrents();
        ctx.dataDir = paths.data();
        ctx.optimizeMemory = true;

        // Get configured port range or use default range [1024, 57000]
        ConfigurationManager cm = ConfigurationManager.instance();
        int configuredStartPort =
            cm.getInt(
                Constants.PREF_KEY_TORRENT_INCOMING_PORT_START,
                Constants.DEFAULT_TORRENT_INCOMING_PORT_START);
        int configuredEndPort =
            cm.getInt(
                Constants.PREF_KEY_TORRENT_INCOMING_PORT_END,
                Constants.DEFAULT_TORRENT_INCOMING_PORT_END);
        if (configuredStartPort < 1
            || configuredEndPort < configuredStartPort
            || configuredEndPort > 65535) {
          configuredStartPort = Constants.DEFAULT_TORRENT_INCOMING_PORT_START;
          configuredEndPort = Constants.DEFAULT_TORRENT_INCOMING_PORT_END;
        }

        int port0, port1;
        if (configuredStartPort == Constants.DEFAULT_TORRENT_INCOMING_PORT_START
            && configuredEndPort == Constants.DEFAULT_TORRENT_INCOMING_PORT_END) {
          // Use default port range [37000, 57000] when user hasn't configured specific ports
          port0 = 37000 + new Random().nextInt(20000);
          port1 = port0 + 10; // 10 retries
        } else {
          // Use user-configured port range
          if (configuredStartPort == configuredEndPort) {
            // Single port specified
            port0 = configuredStartPort;
            port1 = port0 + 1; // Just try the single port
          } else {
            // Port range specified
            port0 = configuredStartPort;
            port1 = configuredEndPort;
          }
        }

        String iface = "0.0.0.0:%1$d,[::]:%1$d";
        ctx.interfaces = String.format(Locale.US, iface, port0);
        ctx.retries = port1 - port0;

        ctx.enableDht =
            ConfigurationManager.instance().getBoolean(Constants.PREF_KEY_NETWORK_ENABLE_DHT);
        // I2P Configuration.
        // Port and tunnel params are stored as Strings (EditTextPreference requires this).
        // Parse them back to int with safe fallbacks.
        ctx.i2pEnabled = cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ENABLED);
        ctx.i2pHostname = cm.getString(Constants.PREF_KEY_NETWORK_I2P_HOSTNAME);
        ctx.i2pPort = parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_PORT), 7656);
        ctx.i2pAllowMixed = cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED);
        ctx.i2pInboundQuantity =
            parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY), 3);
        ctx.i2pOutboundQuantity =
            parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY), 3);
        ctx.i2pInboundLength =
            parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH), 3);
        ctx.i2pOutboundLength =
            parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH), 3);
        // Asked at every add, so a change in Settings applies to the next torrent
        ctx.newTorrentNetworkMode =
            () ->
                TorrentNetworkMode.fromPersisted(
                    ConfigurationManager.instance()
                        .getString(Constants.PREF_KEY_NETWORK_I2P_DEFAULT_NETWORK_MODE));
        ctx.natpmpGateway = cm.getString(Constants.PREF_KEY_NETWORK_NATPMP_GATEWAY);
        ctx.natpmpLeaseDuration =
            parseI2PInt(cm.getString(Constants.PREF_KEY_NETWORK_NATPMP_LEASE_DURATION), 3600);
        ctx.allowMultipleConnectionsPerPid =
            cm.getBoolean(Constants.PREF_KEY_NETWORK_ALLOW_MULTIPLE_CONNECTIONS_PER_PID);
        String[] vStrArray = Constants.FROSTWIRE_VERSION_STRING.split("\\.");
        ctx.version[0] = Integer.parseInt(vStrArray[0]);
        ctx.version[1] = Integer.parseInt(vStrArray[1]);
        ctx.version[2] = Integer.parseInt(vStrArray[2]);
        ctx.version[3] = BuildConfig.VERSION_CODE;

        BTEngine.ctx = ctx;
        BTEngine.onCtxSetupComplete();
        BTEngine.getInstance().start();
      } catch (Throwable t) {
        MainApplication.recordBTEngineInitializationFailure(t);
      }
    }
  }

  /**
   * Parses an I2P integer preference that is stored as a String (because EditTextPreference always
   * reads/writes strings). Returns the fallback value if the stored string is null, empty, or not a
   * valid integer.
   */
  private static int parseI2PInt(String value, int fallback) {
    if (value == null || value.isEmpty()) {
      return fallback;
    }
    try {
      return Integer.parseInt(value.trim());
    } catch (NumberFormatException e) {
      return fallback;
    }
  }

  private static void cleanTemp() {
    try {
      File tmp = Platforms.get().systemPaths().temp();
      if (tmp.exists()) {
        FileUtils.cleanDirectory(tmp);
      }
    } catch (Throwable e) {
      LOG.error("Error during setup of temp directory", e);
    }
  }

  /**
   * Lifecycle callbacks to handle FWImageLoader health during app transitions. This helps prevent
   * crashes when the app is backgrounded and foregrounded.
   */
  static class ImageLoaderLifecycleCallbacks implements Application.ActivityLifecycleCallbacks {
    private int activityCount = 0;

    private static final androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks
        SAVED_STATE_SIZE_CHECK =
            new androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
              @Override
              public void onFragmentSaveInstanceState(
                  @androidx.annotation.NonNull androidx.fragment.app.FragmentManager fm,
                  @androidx.annotation.NonNull androidx.fragment.app.Fragment fragment,
                  @androidx.annotation.NonNull android.os.Bundle outState) {
                SavedStateSizes.check(fragment.getClass().getName(), outState);
              }
            };

    @Override
    public void onActivityCreated(
        android.app.Activity activity, android.os.Bundle savedInstanceState) {
      // frostwire/frostwire#1390: name the fragment whose saved state is too large. Called after
      // each fragment, and child fragment, has finished saving.
      if (activity instanceof androidx.fragment.app.FragmentActivity) {
        ((androidx.fragment.app.FragmentActivity) activity)
            .getSupportFragmentManager()
            .registerFragmentLifecycleCallbacks(SAVED_STATE_SIZE_CHECK, true);
      }
    }

    @Override
    public void onActivityStarted(android.app.Activity activity) {
      activityCount++;
      // When first activity starts, ensure FWImageLoader is healthy
      if (activityCount == 1) {
        LOG.info("App coming to foreground, ensuring FWImageLoader is healthy");
        try {
          FWImageLoader.ensureHealthyInstance(activity.getApplicationContext());
        } catch (Throwable t) {
          LOG.error("Error ensuring FWImageLoader health on app foreground", t);
        }
      }
    }

    @Override
    public void onActivityResumed(android.app.Activity activity) {
      // Ensure FWImageLoader is healthy when activities resume
      try {
        FWImageLoader.ensureHealthyInstance(activity.getApplicationContext());
      } catch (Throwable t) {
        LOG.error("Error ensuring FWImageLoader health on activity resume", t);
      }
    }

    @Override
    public void onActivityPaused(android.app.Activity activity) {
      // No action needed
    }

    @Override
    public void onActivityStopped(android.app.Activity activity) {
      activityCount--;
      // When the last activity stops, free the image memory cache; the disk cache stays.
      if (activityCount == 0) {
        FWImageLoader.onAppBackgrounded();
      }
    }

    @Override
    public void onActivitySaveInstanceState(
        android.app.Activity activity, android.os.Bundle outState) {
      // After the activity's own onSaveInstanceState, so subclasses' keys are included (#1390).
      SavedStateSizes.check(activity.getClass().getName(), outState);
    }

    @Override
    public void onActivityDestroyed(android.app.Activity activity) {
      // No action needed
    }
  }
}
