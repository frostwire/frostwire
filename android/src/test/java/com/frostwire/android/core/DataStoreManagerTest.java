/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;
import androidx.datastore.core.DataStore;
import androidx.datastore.preferences.core.Preferences;
import androidx.datastore.preferences.core.PreferencesKeys;
import androidx.test.core.app.ApplicationProvider;
import java.io.File;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class DataStoreManagerTest {

  private final Context context = ApplicationProvider.getApplicationContext();

  @Test
  public void namedStoresAreCreatedOnceAndReused() {
    DataStore<Preferences> first = DataStoreManager.dataStore(context, "dsm_test_reuse");
    assertSame(first, DataStoreManager.dataStore(context, "dsm_test_reuse"));
  }

  @Test
  public void valuesRoundTripAndMissingKeysGiveTheDefault() {
    DataStore<Preferences> store = DataStoreManager.dataStore(context, "dsm_test_values");
    assertEquals("d", DataStoreManager.getString(store, "s", "d"));
    assertEquals(3, DataStoreManager.getInt(store, "i", 3));
    assertEquals(4L, DataStoreManager.getLong(store, "l", 4L));
    assertFalse(DataStoreManager.getBoolean(store, "b", false));
    assertFalse(DataStoreManager.containsKey(store, "s"));

    DataStoreManager.putString(store, "s", "v");
    DataStoreManager.putInt(store, "i", 30);
    DataStoreManager.putLong(store, "l", 40L);
    DataStoreManager.putBoolean(store, "b", true);

    assertEquals("v", DataStoreManager.getString(store, "s", "d"));
    assertEquals(30, DataStoreManager.getInt(store, "i", 3));
    assertEquals(40L, DataStoreManager.getLong(store, "l", 4L));
    assertTrue(DataStoreManager.getBoolean(store, "b", false));
    assertTrue(DataStoreManager.containsKey(store, "s"));
    assertNull(DataStoreManager.getString(store, "other", null));
  }

  @Test
  public void anEditChangesSeveralValuesAndKeepsTheOthers() {
    DataStore<Preferences> store = DataStoreManager.dataStore(context, "dsm_test_edit");
    DataStoreManager.putString(store, "s", "v");
    DataStoreManager.putInt(store, "i", 1);

    DataStoreManager.edit(
        store,
        values -> {
          values.set(PreferencesKeys.intKey("i"), 2);
          values.set(PreferencesKeys.longKey("l"), 3L);
        });

    assertEquals("v", DataStoreManager.getString(store, "s", null));
    assertEquals(2, DataStoreManager.getInt(store, "i", 0));
    assertEquals(3L, DataStoreManager.getLong(store, "l", 0));
  }

  /** A real failed write: a folder is where the store puts its new file first. */
  @Test
  public void anEditThatCannotBeWrittenSaysSoAndLeavesTheValues() throws Exception {
    DataStore<Preferences> store = storeWithValueOne("dsm_test_full_edit");
    File blocker = blockWrites("dsm_test_full_edit");

    assertFalse(DataStoreManager.edit(store, v -> v.set(PreferencesKeys.intKey("i"), 2)));
    assertEquals(1, DataStoreManager.getInt(store, "i", 0));

    unblock(blocker);
    assertTrue(DataStoreManager.edit(store, v -> v.set(PreferencesKeys.intKey("i"), 3)));
    assertEquals(3, DataStoreManager.getInt(store, "i", 0));
  }

  /** GitHub #1754: with a full disk each of these ended the app. */
  @Test
  public void aValueThatCannotBeWrittenDoesNotThrow() throws Exception {
    DataStore<Preferences> store = storeWithValueOne("dsm_test_full_put");
    File blocker = blockWrites("dsm_test_full_put");

    DataStoreManager.putInt(store, "i", 2);
    DataStoreManager.putString(store, "s", "v");
    DataStoreManager.putLong(store, "l", 2L);
    DataStoreManager.putBoolean(store, "b", true);

    assertEquals(1, DataStoreManager.getInt(store, "i", 0));
    assertFalse(DataStoreManager.containsKey(store, "s"));
    assertFalse(DataStoreManager.containsKey(store, "l"));
    assertFalse(DataStoreManager.containsKey(store, "b"));
    unblock(blocker);
    DataStoreManager.putInt(store, "i", 3);
    assertEquals(3, DataStoreManager.getInt(store, "i", 0));
  }

  private DataStore<Preferences> storeWithValueOne(String name) {
    DataStore<Preferences> store = DataStoreManager.dataStore(context, name);
    DataStoreManager.putInt(store, "i", 1);
    return store;
  }

  private File blockWrites(String name) throws Exception {
    File blocker = new File(context.getFilesDir(), "datastore/" + name + ".preferences_pb.tmp");
    assertTrue(blocker.mkdir());
    assertTrue(new File(blocker, "x").createNewFile());
    return blocker;
  }

  private static void unblock(File blocker) {
    assertTrue(new File(blocker, "x").delete());
    assertTrue(blocker.delete());
  }

  @Test
  public void initializeCreatesTheServiceAndNotifiedStores() {
    DataStoreManager.initialize(context);
    DataStoreManager.initialize(context);
    assertNotNull(DataStoreManager.getServiceDataStore());
    assertNotNull(DataStoreManager.getNotifiedDataStore());
    assertSame(
        DataStoreManager.getServiceDataStore(),
        DataStoreManager.dataStore(context, "service_prefs"));
  }
}
