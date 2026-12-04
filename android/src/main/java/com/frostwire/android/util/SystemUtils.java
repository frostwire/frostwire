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

package com.frostwire.android.util;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import androidx.annotation.NonNull;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.platform.Platforms;
import com.frostwire.util.Logger;
import java.io.File;
import java.util.HashMap;
import java.util.List;

/**
 * Static helpers for Android version checks, main thread checks and posting work to the main thread
 * or to named background handler threads.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SystemUtils {

  private static final Logger LOG = Logger.getLogger(SystemUtils.class);

  // TIP: https://apilevels.com/
  private static final int VERSION_SDK_NOUGAT_7_0_N = 24;
  private static final int VERSION_SDK_ANDROID_10_Q = 29;
  private static final int VERSION_SDK_ANDROID_11_R = 30;
  private static final int VERSION_SDK_ANDROID_12_S = 31;
  private static final int VERSION_SDK_ANDROID_13_TIRAMISU = 33;

  private SystemUtils() {}

  /**
   * Returns the application context, from the running {@code Engine} when available, otherwise from
   * {@code MainApplication.context()}.
   *
   * @return the application context
   */
  public static Context getApplicationContext() {
    Context context;
    try {
      context = Engine.instance().getApplication().getApplicationContext();
      if (context == null) {
        context = MainApplication.context();
      }
    } catch (Throwable ignored) {
      context = MainApplication.context();
    }
    return context;
  }

  /**
   * Returns a cache folder under the app's external files dir: {@code
   * <externalFilesDir>/cache/<directory>}. The folder is not created.
   *
   * @param context the context used to find the external files dir
   * @param directory the sub folder name
   * @return the folder path
   */
  public static File getCacheDir(Context context, String directory) {
    return new File(context.getExternalFilesDir(null), "cache" + File.separator + directory);
  }

  /**
   * returns true if the media is present and mounted at its mount point with read/write access.
   *
   * @see android.os.Environment#MEDIA_MOUNTED
   */
  public static boolean isPrimaryExternalStorageMounted() {
    return Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState());
  }

  /**
   * Returns whether a path is inside the primary external storage directory ({@code
   * Environment.getExternalStorageDirectory()}), as opposed to an SD card or app private storage.
   *
   * @param path the file to test, may be null
   * @return true if the absolute path starts with the primary external storage path, false for null
   */
  @SuppressWarnings("BooleanMethodIsAlwaysInverted")
  public static boolean isPrimaryExternalPath(File path) {
    String primary = Environment.getExternalStorageDirectory().getAbsolutePath();
    return path != null && path.getAbsolutePath().startsWith(primary);
  }

  private static boolean hasSdkOrNewer(int versionCode) {
    return Build.VERSION.SDK_INT >= versionCode;
  }

  @SuppressWarnings("SameParameterValue")
  private static boolean hasSdk(int versionCode) {
    return Build.VERSION.SDK_INT == versionCode;
  }

  /**
   * Used to determine if the device is running Nougat (Android 7.0) or greater.
   *
   * @return {@code true} if the device is running KitKat or greater, {@code false} otherwise
   */
  public static boolean hasNougatOrNewer() {
    return hasSdkOrNewer(VERSION_SDK_NOUGAT_7_0_N);
  }

  /** Used to determine if the device is running Android10 or greater */
  public static boolean hasAndroid10OrNewer() {
    return hasSdkOrNewer(VERSION_SDK_ANDROID_10_Q);
  }

  /**
   * Returns true only on Android 10 (API 29) exactly, the one version where scoped storage applies
   * without the Android 11 File access.
   *
   * @return whether the device runs exactly API 29
   */
  public static boolean hasAndroid10() {
    return hasSdk(VERSION_SDK_ANDROID_10_Q);
  }

  /** Used to determine if the device is running Android11 or greater */
  public static boolean hasAndroid11OrNewer() {
    return hasSdkOrNewer(VERSION_SDK_ANDROID_11_R);
  }

  /**
   * Used to determine if the device is running Android12 or greater
   *
   * @noinspection unused
   */
  public static boolean hasAndroid12OrNewer() {
    return hasSdkOrNewer(VERSION_SDK_ANDROID_12_S);
  }

  /**
   * Returns true on Android 13 (API 33, Tiramisu) or newer, where e.g. runtime notification
   * permission applies.
   *
   * @return whether the device runs API 33 or later
   */
  public static boolean hasAndroid13OrNewer() {
    return hasSdkOrNewer(VERSION_SDK_ANDROID_13_TIRAMISU);
  }

  /**
   * We call it "safe" because if any exceptions are thrown, they are caught in order to not crash
   * the handler thread.
   */
  public static void exceptionSafePost(Handler handler, Runnable r) {
    if (handler != null) {
      // We are already in the Handler thread, just go!
      if (Thread.currentThread() == handler.getLooper().getThread()) {
        try {
          r.run();
        } catch (Throwable t) {
          LOG.error("safePost() " + t.getMessage(), t);
        }
      } else {
        handler.post(() -> exceptionSafePost(handler, r));
      }
    }
  }

  /**
   * Throws if called on the main thread. Use at the top of methods that do blocking work.
   *
   * @param classAndMethodNames text naming the caller, included in the exception message
   * @throws RuntimeException if the current thread is the UI thread
   */
  public static void ensureBackgroundThreadOrCrash(String classAndMethodNames) {
    if (isUIThread()) {
      throw new RuntimeException(
          "ensureBackgroundThreadOrCrash: "
              + classAndMethodNames
              + " should not be on main thread.");
    }
  }

  /**
   * Throws if not called on the main thread. Use at the top of methods that touch views.
   *
   * @param classAndMethodNames text naming the caller, included in the exception message together
   *     with the offending thread
   * @throws RuntimeException if the current thread is not the UI thread
   */
  @SuppressWarnings("deprecation")
  public static void ensureUIThreadOrCrash(String classAndMethodNames) {
    if (!isUIThread()) {
      Thread t = Thread.currentThread();
      //noinspection deprecation — Thread.getId() deprecated in Java 19 but always works on Android
      throw new RuntimeException(
          "ensureUIThreadOrCrash: "
              + classAndMethodNames
              + " should be on main thread. Invoked from tid="
              + t.getId()
              + ":"
              + t.getName());
    }
  }

  /**
   * Queues a runnable on the main looper. Errors are logged, not thrown.
   *
   * @param runnable the work to run on the main thread
   */
  public static void postToUIThread(Runnable runnable) {
    try {
      Handler handler = new Handler(Looper.getMainLooper());
      handler.post(runnable);
    } catch (Throwable t) {
      LOG.error("UIUtils.postToUIThread error: " + t.getMessage());
    }
  }

  /**
   * Queues a runnable on the main looper after a delay. Errors are logged, not thrown.
   *
   * @param runnable the work to run on the main thread
   * @param delayMillis the delay in milliseconds
   */
  public static void postToUIThreadDelayed(Runnable runnable, long delayMillis) {
    try {
      Handler handler = new Handler(Looper.getMainLooper());
      handler.postDelayed(runnable, delayMillis);
    } catch (Throwable t) {
      LOG.error("UIUtils.postToUIThreadDelayed error: " + t.getMessage());
    }
  }

  /**
   * Queues a runnable at the front of the main looper's queue, so it runs before already pending
   * messages. Errors are logged, not thrown.
   *
   * @param runnable the work to run on the main thread
   */
  public static void postToUIThreadAtFront(Runnable runnable) {
    try {
      Handler handler = new Handler(Looper.getMainLooper());
      handler.postAtFrontOfQueue(runnable);
    } catch (Throwable t) {
      LOG.error("UIUtils.postToUIThreadAtFront error: " + t.getMessage());
    }
  }

  /**
   * Returns whether the calling thread is the main thread, as reported by the current platform.
   *
   * @return true on the main thread
   */
  public static boolean isUIThread() {
    return Platforms.get().isUIThread();
  }

  /**
   * Returns whether one of this app's processes is in the foreground importance state. Only
   * computed on Android 10 (API 29) or newer; older versions always return false.
   *
   * @param context used to reach the activity manager and the package name
   * @return true if the app is in the foreground
   */
  public static boolean isAppInForeground(Context context) {
    ActivityManager activityManager =
        (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      List<ActivityManager.RunningAppProcessInfo> appProcesses =
          activityManager.getRunningAppProcesses();
      if (appProcesses == null) {
        return false;
      }
      for (ActivityManager.RunningAppProcessInfo appProcess :
          activityManager.getRunningAppProcesses()) {
        if (appProcess.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
            && appProcess.processName.equals(context.getPackageName())) {
          return true;
        }
      }
    }
    return false;
  }

  /**
   * HandlerThreadName enum for background task execution strategies.
   *
   * <p>HISTORY: In early 2020s refactor, many `new Thread()` calls were replaced with
   * `postToHandler(MISC, ...)` for code uniformity. However, this introduced UI lag because
   * interactive user actions (play button, open file) were queued behind slow background tasks on
   * the MISC pool.
   *
   * <p>Thread pools (SEARCH_PERFORMER, DOWNLOADER, CONFIG_MANAGER, MISC): - Tasks are QUEUED and
   * executed sequentially per pool (single-threaded) - Good for background work where order matters
   * or high concurrency isn't critical - Can introduce 3-5+ second delays if pool is backed up with
   * slow tasks - Use for: search indexing, configuration saves, cleanup tasks, non-urgent I/O
   *
   * <p>HIGH_PRIORITY: - Spawns a DEDICATED thread per task (not queued, immediate execution) - Use
   * ONLY for interactive user-facing actions that need instant response (<100ms) - Examples:
   * playing media on tap, opening files, responding to user button clicks - Never use for bulk
   * operations, loops, or anything that can be delayed - Trade-off: More threads = more memory, but
   * acceptable for infrequent user actions
   *
   * <p>CRITICAL: Do not refactor HIGH_PRIORITY back to queued execution - it will reintroduce the
   * 3-5 second UI lag that users perceive as ANR or "app is frozen".
   */
  public enum HandlerThreadName {
    /** Single-threaded queue for running searches. */
    SEARCH_PERFORMER,
    /** Single-threaded queue for download related background work. */
    DOWNLOADER,
    /** Single-threaded queue for saving and loading configuration. */
    CONFIG_MANAGER,
    /**
     * Shared single-threaded queue for non-urgent background work. Tasks wait their turn, so it can
     * be backed up by slow tasks.
     */
    MISC,
    /** User-facing interactive actions - spawns dedicated thread, never queued */
    HIGH_PRIORITY
  }

  /**
   * Runs a task off the main thread. {@link HandlerThreadName#HIGH_PRIORITY} starts a dedicated
   * thread per task; every other name queues the task on that name's single handler thread, which
   * is recreated if it died. Errors are logged, not thrown.
   *
   * @param threadName which thread or queue to use
   * @param r the task
   */
  public static void postToHandler(final HandlerThreadName threadName, final Runnable r) {
    if (threadName == HandlerThreadName.HIGH_PRIORITY) {
      // HIGH_PRIORITY spawns dedicated thread instead of using queue
      // This ensures interactive user actions (play, open file) get immediate execution
      // and don't wait behind slow tasks in MISC/other pools
      new Thread(r, "HIGH_PRIORITY-" + System.currentTimeMillis()).start();
    } else {
      HandlerFactory.postTo(threadName, r);
    }
  }

  /**
   * Queues a task on the named handler thread after a delay. Unlike {@link
   * #postToHandler(HandlerThreadName, Runnable)}, {@code HIGH_PRIORITY} is not special-cased here
   * and also gets its own queued handler thread.
   *
   * @param threadName which queue to use
   * @param r the task
   * @param delayMillis the delay in milliseconds
   */
  @SuppressWarnings("unused")
  public static void postToHandlerDelayed(
      final HandlerThreadName threadName, final Runnable r, long delayMillis) {
    HandlerFactory.postDelayedTo(threadName, r, delayMillis);
  }

  /**
   * Quits all the handler threads that were started; pending tasks that were not yet running are
   * dropped. Threads are created again lazily by later posts.
   */
  public static void stopAllHandlerThreads() {
    HandlerFactory.stopAll();
  }

  private static class HandlerFactory {
    private static final HashMap<String, Handler> handlers = new HashMap<>();

    public static void postTo(final HandlerThreadName threadName, final Runnable r) {
      try {
        // post returns false when the looper has quit; a thread an uncaught exception killed
        // still says true, and drops the task. Either way a new thread takes over.
        Handler handler = get(threadName.name());
        if (!isAlive(handler) || !handler.post(r)) {
          replace(threadName.name(), handler).post(r);
        }
      } catch (Throwable t) {
        LOG.error(t.getMessage(), t);
      }
    }

    public static void postDelayedTo(
        final HandlerThreadName threadName, final Runnable r, long delayMillis) {
      try {
        Handler handler = get(threadName.name());
        if (!isAlive(handler) || !handler.postDelayed(r, delayMillis)) {
          replace(threadName.name(), handler).postDelayed(r, delayMillis);
        }
      } catch (Throwable t) {
        LOG.error(t.getMessage(), t);
      }
    }

    /**
     * Whether {@code handler}'s thread still runs tasks. An uncaught exception in a task ends the
     * thread without quitting its looper, so post() keeps accepting tasks that never run: one
     * crashing MISC task stopped all MISC work for the rest of the process.
     */
    private static boolean isAlive(Handler handler) {
      return handler.getLooper().getThread().isAlive();
    }

    private static synchronized Handler get(@NonNull final String threadName) {
      Handler handler = handlers.get(threadName);
      if (handler == null) {
        HandlerThread handlerThread =
            new HandlerThread("SystemUtils::HandlerThread - " + threadName);
        handlerThread.start();
        handler = new Handler(handlerThread.getLooper());
        handlers.put(threadName, handler);
      }
      return handler;
    }

    /**
     * Replaces {@code dead}, a Handler whose looper has quit, with one on a new thread, unless
     * another caller already replaced it.
     */
    private static synchronized Handler replace(@NonNull final String threadName, Handler dead) {
      if (handlers.get(threadName) == dead) {
        handlers.remove(threadName);
      }
      return get(threadName);
    }

    public static synchronized void stopAll() {
      try {
        handlers
            .values()
            .forEach(handler -> ((HandlerThread) handler.getLooper().getThread()).quitSafely());
        handlers.clear();
      } catch (Throwable t) {
        LOG.error("HandlerFactory.stopAll() error " + t.getMessage(), t);
      }
    }
  }
}
