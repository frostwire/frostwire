/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.android.core;

import android.annotation.SuppressLint;
import android.content.Context;
import androidx.annotation.NonNull;
import com.frostwire.util.Logger;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Central configuration access point. Delegates to {@link ConfigurationRepository} which uses an
 * in-memory ConcurrentHashMap cache backed by Jetpack DataStore.
 *
 * @author gubatron
 * @author aldenml
 */
@SuppressLint("CommitPrefEdits")
public final class ConfigurationManager {
  private static final CountDownLatch creationLatch;
  private static final Logger LOG = Logger.getLogger(ConfigurationManager.class);

  private static volatile ConfigurationManager instance;
  private static volatile Thread creatorThread;

  static {
    creationLatch = new CountDownLatch(1);
  }

  /**
   * Starts the asynchronous creation of the singleton: a max-priority thread initializes {@link
   * ConfigurationRepository} (loading the DataStore into memory) and then publishes the instance.
   * Must be called exactly once, early in application startup; {@link #instance()} waits for the
   * creation to finish.
   *
   * @param context used to initialize the underlying repository
   * @throws RuntimeException if creation is in progress or the instance already exists
   */
  public static void create(@NonNull Context context) {
    create(context, () -> {});
  }

  /** Runs onReady on the creator thread after publishing the fully migrated preferences. */
  public static synchronized void create(@NonNull Context context, @NonNull Runnable onReady) {
    if ((creatorThread != null && creatorThread.isAlive()) || instance != null) {
      throw new RuntimeException(
          "CHECK YOUR LOGIC: ConfigurationManager.create(ctx) can only be called once.");
    }
    creatorThread =
        new Thread(
            () -> {
              ConfigurationRepository.initialize(context);
              instance = new ConfigurationManager();
              creationLatch.countDown();
              onReady.run();
            });
    creatorThread.setName("ConfigurationManager::creator");
    creatorThread.setPriority(Thread.MAX_PRIORITY);
    creatorThread.start();
  }

  /**
   * Returns the singleton, blocking the caller for up to 4 seconds on the creation latch and then
   * up to 5 more seconds joining the creator thread if it is still running.
   *
   * @throws RuntimeException if the instance still does not exist after waiting, or if {@link
   *     #create(Context)} was never called
   */
  public static ConfigurationManager instance() {
    if (instance == null) {
      try {
        creationLatch.await(4, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        e.printStackTrace();
      }
    }

    if (instance == null) {
      waitForCreatorThread();
      if (instance == null) {
        throw new RuntimeException(
            "The ConfigurationManager instance() creation timed out, try reinstalling the app or notify FrostWire developers");
      }
    }
    return instance;
  }

  private static void waitForCreatorThread() {
    try {
      if (creatorThread != null && creatorThread.isAlive()) {
        creatorThread.join(5000);
      }
    } catch (InterruptedException e) {
      e.printStackTrace();
    }
  }

  private ConfigurationManager() {}

  /**
   * Returns the string stored under {@code key}. When nothing is stored, {@code defValue} is
   * returned if it is non-null, otherwise the repository default of that key, otherwise null.
   *
   * @param defValue fallback for an unset key; may be null
   */
  public String getString(String key, String defValue) {
    String result = ConfigurationRepository.getString(key, defValue);
    return result != null ? result : defValue;
  }

  /** Returns the string stored under {@code key}, falling back to its default, or null. */
  public String getString(String key) {
    return getString(key, null);
  }

  /**
   * Stores a string preference and notifies the preference change listeners. A failure is logged as
   * a warning and swallowed.
   */
  public void setString(String key, String value) {
    try {
      ConfigurationRepository.setString(key, value);
    } catch (Throwable ignore) {
      LOG.warn("setString(key=" + key + ", value=" + value + ") failed", ignore);
    }
  }

  /**
   * Returns the int stored under {@code key}. A stored string that is not an integer gives {@code
   * defValue}; when nothing is stored the repository default of the key is used if it has one,
   * otherwise {@code defValue}.
   */
  public int getInt(String key, int defValue) {
    return ConfigurationRepository.getInt(key, defValue);
  }

  /** Same as {@link #getInt(String, int)} with a fallback of 0. */
  public int getInt(String key) {
    return getInt(key, 0);
  }

  /** Stores an int preference; a failure is logged as a warning and swallowed. */
  public void setInt(String key, int value) {
    try {
      ConfigurationRepository.setInt(key, value);
    } catch (Throwable ignore) {
      LOG.warn("setInt(key=" + key + ", value=" + value + ") failed", ignore);
    }
  }

  /**
   * Returns the long stored under {@code key}; when nothing is stored the repository default of the
   * key is used if it has one, otherwise {@code defValue}.
   */
  public long getLong(String key, long defValue) {
    return ConfigurationRepository.getLong(key, defValue);
  }

  /** Same as {@link #getLong(String, long)} with a fallback of 0. */
  public long getLong(String key) {
    return getLong(key, 0);
  }

  /** Stores a long preference; a failure is logged as a warning and swallowed. */
  public void setLong(String key, long value) {
    try {
      ConfigurationRepository.setLong(key, value);
    } catch (Throwable ignore) {
      LOG.warn("setLong(key=" + key + ", value=" + value + ") failed", ignore);
    }
  }

  /**
   * Stores several long preferences in one write, so they are saved together, and notifies the
   * preference change listeners of each; a failure is logged as a warning and swallowed.
   *
   * @param values the keys and their values
   */
  public void setLongs(Map<String, Long> values) {
    try {
      ConfigurationRepository.setLongs(values);
    } catch (Throwable ignore) {
      LOG.warn("setLongs(keys=" + values.keySet() + ") failed", ignore);
    }
  }

  /**
   * Returns the boolean stored under {@code key}; when nothing is stored, the repository default of
   * the key, or false if it has none.
   */
  public boolean getBoolean(String key) {
    return ConfigurationRepository.getBoolean(key, false);
  }

  /** Stores a boolean preference; a failure is logged as a warning and swallowed. */
  public void setBoolean(String key, boolean value) {
    try {
      ConfigurationRepository.setBoolean(key, value);
    } catch (Throwable ignore) {
      LOG.warn("setBoolean(key=" + key + ", value=" + value + ") failed", ignore);
    }
  }

  /**
   * Overwrites every preference that has a default in {@code ConfigurationRepository} with that
   * default (the values documented on the {@code PREF_KEY_*} constants of {@link Constants}) and
   * persists them. Unlike the setters it does not notify the preference change listeners.
   */
  public void resetToDefaults() {
    ConfigurationRepository.resetToDefaults();
  }

  /**
   * Returns this installation's random UUID as 32 hex digits, generated the first time the app runs
   * ({@link Constants#PREF_KEY_CORE_UUID}).
   */
  public String getUUIDString() {
    return getString(Constants.PREF_KEY_CORE_UUID);
  }

  /**
   * Returns the id of the media type last chosen in the search filter ({@link
   * Constants#PREF_KEY_GUI_LAST_MEDIA_TYPE_FILTER}); the default is {@link
   * Constants#FILE_TYPE_TORRENTS}.
   */
  public int getLastMediaTypeFilter() {
    return getInt(Constants.PREF_KEY_GUI_LAST_MEDIA_TYPE_FILTER);
  }

  /** Remembers {@code mediaTypeId} as the last media type used in the search filter. */
  public void setLastMediaTypeFilter(int mediaTypeId) {
    setInt(Constants.PREF_KEY_GUI_LAST_MEDIA_TYPE_FILTER, mediaTypeId);
  }

  /** Returns true (the default) when the device should vibrate as a download finishes. */
  public boolean vibrateOnFinishedDownload() {
    return getBoolean(Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD);
  }

  /**
   * Returns the string array stored under {@code key} (kept as a JSON string), or null when it is
   * unset or cannot be parsed.
   */
  public String[] getStringArray(String key) {
    return ConfigurationRepository.getStringArray(key);
  }

  /**
   * Stores a string array preference, serialized as a JSON array in a string preference; a failure
   * is logged as a warning and swallowed.
   */
  public void setStringArray(String key, String[] values) {
    try {
      ConfigurationRepository.setStringArray(key, values);
    } catch (Throwable ignore) {
      LOG.warn(
          "setStringArray(key=" + key + ", value=" + Arrays.toString(values) + ") failed", ignore);
    }
  }

  /**
   * Returns true (the default) when the app should switch to the transfers screen as soon as a
   * download starts.
   */
  public boolean showTransfersOnDownloadStart() {
    return getBoolean(Constants.PREF_KEY_GUI_SHOW_TRANSFERS_ON_DOWNLOAD_START);
  }

  /**
   * Registers a listener that is told the key of every preference that changes. It stays registered
   * until {@link #unregisterOnPreferenceChange} is called with the same instance.
   */
  public void registerOnPreferenceChange(
      ConfigurationRepository.OnPreferenceChangeListener listener) {
    ConfigurationRepository.addListener(listener);
  }

  /** Removes a listener added with {@link #registerOnPreferenceChange}. */
  public void unregisterOnPreferenceChange(
      ConfigurationRepository.OnPreferenceChangeListener listener) {
    ConfigurationRepository.removeListener(listener);
  }

  /**
   * Returns the absolute path of the folder where downloads are stored; by default the root of the
   * external storage.
   */
  public String getStoragePath() {
    return getString(Constants.PREF_KEY_STORAGE_PATH);
  }

  /** Sets the download folder; null or empty paths are ignored. */
  public void setStoragePath(String path) {
    if (path != null && path.length() > 0) {
      setString(Constants.PREF_KEY_STORAGE_PATH, path);
    }
  }

  /** Returns true when finished torrents keep seeding; false by default. */
  public boolean isSeedFinishedTorrents() {
    return getBoolean(Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS);
  }

  /** Sets whether finished torrents keep seeding. */
  public void setSeedFinishedTorrents(boolean value) {
    setBoolean(Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS, value);
  }

  /** Returns true (the default) when finished torrents may only seed over Wi-Fi. */
  public boolean isSeedingEnabledOnlyForWifi() {
    return getBoolean(Constants.PREF_KEY_TORRENT_SEED_FINISHED_TORRENTS_WIFI_ONLY);
  }
}
