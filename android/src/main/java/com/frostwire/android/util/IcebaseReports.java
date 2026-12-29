/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.util;

import android.app.ActivityManager;
import android.app.Application;
import android.app.Service;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import com.frostwire.android.BuildConfig;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.icebase.IcebaseAndroid;
import com.frostwire.util.Logger;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntSupplier;

/** Process-wide reporting independent of Firebase. */
public final class IcebaseReports {
  private static final Logger LOG = Logger.getLogger(IcebaseReports.class);
  private static final Set<Service> foreground = new HashSet<>();

  private IcebaseReports() {}

  /**
   * Called from Application.onCreate. Run the result on the configuration worker once preferences
   * are ready. Installing disabled while waiting would erase the last crash and exit history.
   */
  public static Runnable prepare(Application app, IntSupplier startedActivities) {
    return prepare(app, startedActivities, "https://icebase.frostwire.com");
  }

  static Runnable prepare(Application app, IntSupplier startedActivities, String origin) {
    try {
      IcebaseAndroid adapter = IcebaseAndroid.configure(app).url(origin).app("android");
      if (BuildConfig.DEBUG) adapter.tag("dev");
      return () -> {
        try {
          if (isMainProcess(app)) {
            ConfigurationManager settings = ConfigurationManager.instance();
            new Handler(Looper.getMainLooper())
                .post(() -> install(adapter, settings, startedActivities));
          }
        } catch (Throwable failure) {
          LOG.warn("Icebase unavailable", failure);
        }
      };
    } catch (Throwable failure) {
      LOG.warn("Icebase unavailable", failure);
      return () -> {};
    }
  }

  private static boolean isMainProcess(Application app) {
    if (Build.VERSION.SDK_INT >= 28)
      return app.getPackageName().equals(Application.getProcessName());
    ActivityManager manager = app.getSystemService(ActivityManager.class);
    for (ActivityManager.RunningAppProcessInfo info : manager.getRunningAppProcesses()) {
      if (info.pid == Process.myPid()) return app.getPackageName().equals(info.processName);
    }
    return false;
  }

  private static synchronized void install(
      IcebaseAndroid adapter, ConfigurationManager settings, IntSupplier startedActivities) {
    try {
      String key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
      settings.registerOnPreferenceChange(
          changed -> {
            if (key.equals(changed)) updateConsent(settings);
          });
      Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
      adapter.enabled(settings.getBoolean(key)).install();
      // In 1.2.0 the newly registered handler is also the activity counter. Replay starts missed
      // during configuration on the lifecycle thread. The adapter only counts, never reads the
      // Activity.
      Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
      if (handler != previous
          && handler instanceof Application.ActivityLifecycleCallbacks callbacks) {
        for (int n = startedActivities.getAsInt(); n > 0; n--) callbacks.onActivityStarted(null);
      }
      if (!foreground.isEmpty()) IcebaseAndroid.working(true);
    } catch (Throwable failure) {
      LOG.warn("Icebase installation failed", failure);
    }
  }

  private static synchronized void updateConsent(ConfigurationManager settings) {
    IcebaseAndroid.setEnabled(settings.getBoolean(Constants.PREF_KEY_GUI_ICEBASE_ENABLED));
  }

  /** Count each service instance once, including promotions before configuration is ready. */
  public static synchronized void working(Service service, boolean active) {
    try {
      boolean wasIdle = foreground.isEmpty();
      if (active) foreground.add(service);
      else foreground.remove(service);
      if (wasIdle != foreground.isEmpty()) IcebaseAndroid.working(!foreground.isEmpty());
    } catch (Throwable failure) {
      LOG.warn("Icebase service update failed", failure);
    }
  }
}
