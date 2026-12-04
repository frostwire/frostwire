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

import android.content.Context;
import androidx.datastore.core.DataStore;
import androidx.datastore.preferences.core.Preferences;
import com.frostwire.android.core.DataStoreManager;
import com.frostwire.android.gui.MainApplication;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.jlibtorrent.Vectors;
import com.frostwire.jlibtorrent.swig.bloom_filter_256;
import com.frostwire.jlibtorrent.swig.byte_vector;
import com.frostwire.jlibtorrent.swig.sha1_hash;
import com.frostwire.util.Hex;

/**
 * Remembers which torrents already produced a "download finished" notification, so a restart or
 * re-announce does not notify again. The info-hashes live in a 256-bit bloom filter persisted as
 * hex in a DataStore preference, which makes lookups probabilistic: a false positive suppresses a
 * notification, a false negative cannot happen. If native setup fails the storage disables itself.
 */
public final class NotifiedStorage {

  private static final com.frostwire.util.Logger LOG =
      com.frostwire.util.Logger.getLogger(NotifiedStorage.class);

  private static final String PREF_KEY_NOTIFIED_HASHES = "frostwire.prefs.gui.notified_hashes";

  private final DataStore<Preferences> preferences;
  private bloom_filter_256 hashes;

  NotifiedStorage(Context context) {
    SystemUtils.ensureBackgroundThreadOrCrash("EngineService::NotifiedStorage::Constructor");
    preferences = DataStoreManager.getNotifiedDataStore();
    if (MainApplication.hasBTEngineInitializationFailure()) {
      LOG.warn(
          "Skipping NotifiedStorage native setup because BTEngine initialization already failed");
      return;
    }

    try {
      hashes = new bloom_filter_256();
      loadHashes();
    } catch (Throwable t) {
      MainApplication.recordBTEngineInitializationFailure(t);
      LOG.warn("Disabling NotifiedStorage because native bloom filter setup failed", t);
      hashes = null;
    }
  }

  /**
   * Tells whether the info-hash was recorded.
   *
   * @param infoHash 40-character hex SHA-1 info-hash
   * @return true if it was probably added before; false if not, if the argument is null or not 40
   *     characters, or if the storage is disabled
   */
  public boolean contains(String infoHash) {
    if (hashes == null || infoHash == null || infoHash.length() != 40) {
      return false;
    }

    try {

      byte[] arr = Hex.decode(infoHash);
      sha1_hash ih = new sha1_hash(Vectors.bytes2byte_vector(arr));
      return hashes.find(ih);

    } catch (Throwable e) {
      LOG.warn("Error checking if info hash was notified", e);
    }

    return false;
  }

  /**
   * Records an info-hash and writes the whole filter to the preferences. Ignores null, wrong-length
   * values and a disabled storage.
   *
   * @param infoHash 40-character hex SHA-1 info-hash
   */
  public void add(String infoHash) {
    if (hashes == null || infoHash == null || infoHash.length() != 40) {
      return;
    }

    try {

      byte[] arr = Hex.decode(infoHash);
      sha1_hash ih = new sha1_hash(Vectors.bytes2byte_vector(arr));
      hashes.set(ih);

      byte_vector v = hashes.to_bytes();
      arr = Vectors.byte_vector2bytes(v);
      String s = Hex.encode(arr);

      DataStoreManager.putString(preferences, PREF_KEY_NOTIFIED_HASHES, s);

    } catch (Throwable e) {
      LOG.warn("Error adding info hash to notified storage", e);
    }
  }

  private void loadHashes() {
    SystemUtils.ensureBackgroundThreadOrCrash("EngineService::NotifiedStorage::loadHashes");
    if (hashes == null) {
      return;
    }
    String s = DataStoreManager.getString(preferences, PREF_KEY_NOTIFIED_HASHES, null);
    if (s != null) {
      try {
        byte[] arr = Hex.decode(s);
        hashes.from_bytes(Vectors.bytes2byte_vector(arr));
      } catch (Throwable e) {
        LOG.warn("Error loading notified storage from preference data", e);
      }
    }
  }
}
