/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import androidx.datastore.core.DataStore;
import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The first start after an upgrade imports the old SharedPreferences into the DataStore and runs
 * the one-time migrations. The repository initializes once per process, so {@link #forgetTheStart}
 * takes it back to before a start; the SDK level gives this class a class loader no other test
 * shares.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 31, application = Application.class)
public class ConfigurationRepositoryMigrationTest {

  private static final String STORE = "frostwire_prefs";

  private final Context context = ApplicationProvider.getApplicationContext();
  private final SharedPreferences legacy = PreferenceManager.getDefaultSharedPreferences(context);

  /** Each test has its own files folder, so its own store. */
  @Before
  public void setUp() throws Exception {
    forgetTheStart();
    ((Map<?, ?>) field(DataStoreManager.class, "dataStores").get(null)).clear();
  }

  @Test
  public void icebaseOptOutSurvivesFailedWriteAndRestartUntilExplicitOptIn() throws Exception {
    String key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
    ConfigurationRepository.initialize(context);
    awaitStored(key, "true");
    letBackgroundWritesEnd();
    File blocker = blockWrites(STORE);
    try {
      ConfigurationRepository.setBoolean(key, false);
      assertFalse(ConfigurationRepository.getBoolean(key));
      letBackgroundWritesEnd();
    } finally {
      unblock(blocker);
    }
    assertEquals("true", stored(key));
    forgetTheStart();
    ConfigurationRepository.initialize(context);
    assertFalse(ConfigurationRepository.getBoolean(key));

    ConfigurationRepository.setBoolean(key, true);
    letBackgroundWritesEnd();
    forgetTheStart();
    ConfigurationRepository.initialize(context);
    assertTrue(ConfigurationRepository.getBoolean(key));
  }

  @Test
  public void icebaseOptOutSurvivesRapidChangesResetAndRestart() throws Exception {
    String key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
    ConfigurationRepository.initialize(context);
    assertTrue(ConfigurationRepository.getBoolean(key));
    ConfigurationRepository.setBoolean(key, false);
    ConfigurationRepository.setBoolean(key, true);
    ConfigurationRepository.setBoolean(key, false);
    ConfigurationRepository.resetToDefaults();
    assertFalse(ConfigurationRepository.getBoolean(key));
    awaitStored(key, "false");
    forgetTheStart();
    ConfigurationRepository.initialize(context);
    assertFalse(ConfigurationRepository.getBoolean(key));
  }

  @Test
  @SuppressWarnings("unchecked")
  public void unreadablePreferencesDoNotEnableIcebase() throws Exception {
    String key = Constants.PREF_KEY_GUI_ICEBASE_ENABLED;
    var store = DataStoreManager.dataStore(context, STORE);
    DataStoreManager.putBoolean(store, key, false);
    ((Map<String, Object>) field(DataStoreManager.class, "dataStores").get(null))
        .put(
            STORE,
            Proxy.newProxyInstance(
                DataStore.class.getClassLoader(),
                new Class<?>[] {DataStore.class},
                (proxy, method, args) -> {
                  if (method.getName().equals("getData"))
                    throw new IllegalStateException("read failed");
                  return method.invoke(store, args);
                }));
    ConfigurationRepository.initialize(context);
    assertFalse(ConfigurationRepository.getBoolean(key));
    awaitStored(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG, "true");
    assertEquals("false", stored(key));
  }

  @Test
  public void anUpgradeImportsLegacyPreferencesAndRunsTheMigrations() {
    legacy
        .edit()
        .putBoolean(Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD, false)
        .putString(Constants.PREF_KEY_GUI_FINISHED_DOWNLOADS_BETWEEN_RATINGS_REMINDER, "7")
        .putString(Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS, "9")
        .putString(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY, "true")
        .putString(Constants.PREF_KEY_TORRENT_INCOMING_PORT_START, "not-a-number")
        .putString(Constants.PREF_KEY_GUI_THEME_MODE, "dark")
        .putString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT, "6889")
        .putString(Constants.PREF_KEY_ICEBRIDGE_ROLE, "CLIENT")
        .putBoolean(Constants.PREF_KEY_SEARCH_USE_DISTRIBUTED, false)
        .putInt(Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_RESULT, 99)
        .commit();

    ConfigurationRepository.initialize(context);
    ConfigurationRepository.awaitInitialization(1);

    assertFalse(
        ConfigurationRepository.getBoolean(Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD));
    assertEquals(
        "an int saved as text is read back as an int",
        7,
        ConfigurationRepository.getInt(
            Constants.PREF_KEY_GUI_FINISHED_DOWNLOADS_BETWEEN_RATINGS_REMINDER));
    assertEquals(9L, ConfigurationRepository.getLong(Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS));
    assertTrue(
        "a boolean saved as text is read back as a boolean",
        ConfigurationRepository.getBoolean(Constants.PREF_KEY_NETWORK_USE_WIFI_ONLY));
    assertEquals(
        "an unreadable number keeps its default",
        1024,
        ConfigurationRepository.getInt(Constants.PREF_KEY_TORRENT_INCOMING_PORT_START));
    assertEquals("dark", ConfigurationRepository.getString(Constants.PREF_KEY_GUI_THEME_MODE));

    assertEquals(
        "the legacy default rUDP port becomes automatic",
        "0",
        ConfigurationRepository.getString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT));
    assertEquals(
        "a stored leaf-only role is upgraded once",
        "BOTH",
        ConfigurationRepository.getString(Constants.PREF_KEY_ICEBRIDGE_ROLE));
    assertFalse(
        "participation follows the old distributed-search switch",
        ConfigurationRepository.getBoolean(Constants.PREF_KEY_ICEBRIDGE_ENABLED));
    assertEquals(
        "volatile keys always start from their default",
        20,
        ConfigurationRepository.getInt(Constants.PREF_KEY_SEARCH_MIN_SEEDS_FOR_TORRENT_RESULT));

    assertTrue(legacy.contains("_migrated_to_datastore"));
    assertFalse(
        "imported keys leave the legacy store", legacy.contains(Constants.PREF_KEY_GUI_THEME_MODE));
  }

  /** GitHub #1757: most settings were lost, and the port's write ended the app. */
  @Test
  public void settingsThatCannotBeSavedAreUsedAndMovedAtTheNextStart() throws Exception {
    legacy
        .edit()
        .putString(Constants.PREF_KEY_GUI_THEME_MODE, "dark")
        .putString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT, "5123")
        .putBoolean(Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD, false)
        .commit();
    File blocker = blockWrites(STORE);

    ConfigurationRepository.initialize(context);

    assertOldSettings();
    letBackgroundWritesEnd();
    assertFalse("not done", legacy.contains("_migrated_to_datastore"));
    assertEquals("dark", legacy.getString(Constants.PREF_KEY_GUI_THEME_MODE, null));
    unblock(blocker);

    forgetTheStart();
    ConfigurationRepository.initialize(context);

    assertOldSettings();
    assertEquals("dark", stored(Constants.PREF_KEY_GUI_THEME_MODE));
    assertEquals("5123", stored(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT));
    assertTrue(legacy.contains("_migrated_to_datastore"));
    assertFalse(legacy.contains(Constants.PREF_KEY_GUI_THEME_MODE));
  }

  private static void assertOldSettings() {
    assertEquals("dark", ConfigurationRepository.getString(Constants.PREF_KEY_GUI_THEME_MODE));
    assertEquals("5123", ConfigurationRepository.getString(Constants.PREF_KEY_ICEBRIDGE_RUDP_PORT));
    assertFalse(
        ConfigurationRepository.getBoolean(Constants.PREF_KEY_GUI_VIBRATE_ON_FINISHED_DOWNLOAD));
  }

  /** The disk has room again while the app still runs, so all it writes from then on is saved. */
  @Test
  public void theNextStartKeepsNewerChangesAndDoesNotTakeDefaultsForThem() throws Exception {
    legacy
        .edit()
        .putString(Constants.PREF_KEY_GUI_THEME_MODE, "dark")
        .putString(Constants.PREF_KEY_CORE_UUID, "old-uuid")
        .putString(Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS, "9")
        .commit();
    failOnlyTheFirstWrite();

    ConfigurationRepository.initialize(context);
    awaitStored(Constants.PREF_KEY_GUI_SHOW_NEW_TRANSFER_DIALOG, "true"); // a default
    assertFalse("the move failed", legacy.contains("_migrated_to_datastore"));
    ConfigurationRepository.setString(Constants.PREF_KEY_GUI_THEME_MODE, "light");
    awaitStored(Constants.PREF_KEY_GUI_THEME_MODE, "light");

    forgetTheStart();
    ConfigurationRepository.initialize(context);

    assertEquals("light", ConfigurationRepository.getString(Constants.PREF_KEY_GUI_THEME_MODE));
    assertEquals("light", stored(Constants.PREF_KEY_GUI_THEME_MODE));
    assertEquals("old-uuid", stored(Constants.PREF_KEY_CORE_UUID));
    assertEquals("9", stored(Constants.PREF_KEY_TORRENT_MAX_DOWNLOADS));
    assertTrue(legacy.contains("_migrated_to_datastore"));
  }

  @Test
  public void anEarlierMoveMarkedAsDoneIsLeftAlone() throws Exception {
    legacy
        .edit()
        .putBoolean("_migrated_to_datastore", true)
        .putString(Constants.PREF_KEY_GUI_THEME_MODE, "dark")
        .commit();

    ConfigurationRepository.initialize(context);

    assertEquals("system", ConfigurationRepository.getString(Constants.PREF_KEY_GUI_THEME_MODE));
    assertEquals("dark", legacy.getString(Constants.PREF_KEY_GUI_THEME_MODE, null));
  }

  private static Field field(Class<?> type, String name) throws Exception {
    Field field = type.getDeclaredField(name);
    field.setAccessible(true);
    return field;
  }

  private static void forgetTheStart() throws Exception {
    field(ConfigurationRepository.class, "initialized").set(null, false);
    ((Map<?, ?>) field(ConfigurationRepository.class, "cache").get(null)).clear();
  }

  /** The first write goes to a store on a full disk, all others to the real one. */
  @SuppressWarnings("unchecked")
  private void failOnlyTheFirstWrite() throws Exception {
    Object store = DataStoreManager.dataStore(context, STORE);
    Object full = DataStoreManager.dataStore(context, "full");
    blockWrites("full");
    AtomicBoolean failed = new AtomicBoolean();
    ((Map<String, Object>) field(DataStoreManager.class, "dataStores").get(null))
        .put(
            STORE,
            Proxy.newProxyInstance(
                DataStore.class.getClassLoader(),
                new Class<?>[] {DataStore.class},
                (proxy, method, args) ->
                    method.invoke(
                        method.getName().equals("updateData") && !failed.getAndSet(true)
                            ? full
                            : store,
                        args)));
  }

  /** Makes writes fail for real: DataStore puts its new file where this folder is now. */
  private File blockWrites(String store) throws Exception {
    File blocker = new File(context.getFilesDir(), "datastore/" + store + ".preferences_pb.tmp");
    assertTrue(blocker.mkdirs());
    assertTrue(new File(blocker, "x").createNewFile());
    return blocker;
  }

  private static void unblock(File blocker) {
    assertTrue(new File(blocker, "x").delete());
    assertTrue(blocker.delete());
  }

  /** The repository saves most values in the background and tells nobody when it is done. */
  private static void letBackgroundWritesEnd() throws Exception {
    Thread.sleep(1000);
  }

  /** Waits for a background write, however slow the machine is. */
  private void awaitStored(String key, String expected) throws Exception {
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
    while (!expected.equals(stored(key)) && System.nanoTime() < end) {
      Thread.sleep(20);
    }
    assertEquals(key, expected, stored(key));
  }

  private String stored(String key) {
    AtomicReference<Object> value = new AtomicReference<>();
    DataStoreManager.edit(
        DataStoreManager.dataStore(context, STORE),
        values ->
            values
                .asMap()
                .forEach(
                    (name, stored) -> {
                      if (name.getName().equals(key)) {
                        value.set(stored);
                      }
                    }));
    return value.get() == null ? null : value.get().toString();
  }
}
