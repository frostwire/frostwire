/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.util;

import android.content.Context;
import androidx.annotation.NonNull;
import com.frostwire.android.R;
import com.frostwire.transfers.TransferState;
import java.util.HashMap;
import java.util.Map;

/**
 * Localized, user-visible text for each {@code TransferState}, loaded once from the string
 * resources of the first context it was created with.
 *
 * @author aldenml
 * @author gubatron
 * @author marcelinkaaa
 */
public final class TransferStateStrings {

  private final Map<TransferState, String> stringsMap;

  private static final Object singletonLock = new Object();
  private static TransferStateStrings INSTANCE;

  private TransferStateStrings(Context ctx) {
    stringsMap = initTransferStateStringMap(ctx);
  }

  /**
   * Returns the singleton, building it on first use. Thread-safe.
   *
   * @param context any context; its string resources are read on the first call only
   */
  public static TransferStateStrings getInstance(@NonNull Context context) {
    synchronized (singletonLock) {
      if (INSTANCE == null) {
        INSTANCE = new TransferStateStrings(context);
      }
      return INSTANCE;
    }
  }

  /**
   * Returns the localized label of a state.
   *
   * @return the text, an empty string for {@code UNKNOWN}, or null for a state without a label
   */
  public String get(TransferState stateEnum) {
    return stringsMap.get(stateEnum);
  }

  private Map<TransferState, String> initTransferStateStringMap(Context c) {
    Map<TransferState, String> map = new HashMap<>();
    map.put(TransferState.FINISHING, c.getString(R.string.finishing));
    map.put(TransferState.CHECKING, c.getString(R.string.checking_ellipsis));
    map.put(TransferState.DOWNLOADING_METADATA, c.getString(R.string.downloading_metadata));
    map.put(
        TransferState.DOWNLOADING_TORRENT,
        c.getString(R.string.torrent_fetcher_download_status_downloading_torrent));
    map.put(TransferState.DOWNLOADING, c.getString(R.string.azureus_manager_item_downloading));
    map.put(TransferState.FINISHED, c.getString(R.string.azureus_peer_manager_status_finished));
    map.put(TransferState.SEEDING, c.getString(R.string.azureus_manager_item_seeding));
    map.put(TransferState.PAUSED, c.getString(R.string.azureus_manager_item_paused));
    map.put(TransferState.WAITING_FOR_I2P, c.getString(R.string.transfer_state_waiting_for_i2p));
    map.put(TransferState.ERROR, c.getString(R.string.azureus_manager_item_error));
    map.put(TransferState.ERROR_MOVING_INCOMPLETE, c.getString(R.string.error_moving_incomplete));
    map.put(TransferState.ERROR_HASH_MD5, c.getString(R.string.error_wrong_md5_hash));
    map.put(TransferState.ERROR_SIGNATURE, c.getString(R.string.error_wrong_signature));
    map.put(TransferState.ERROR_NOT_ENOUGH_PEERS, c.getString(R.string.error_not_enough_peers));
    map.put(TransferState.ERROR_NO_INTERNET, c.getString(R.string.error_no_internet_connection));
    map.put(
        TransferState.ERROR_SAVE_DIR, c.getString(R.string.http_download_status_save_dir_error));
    map.put(
        TransferState.ERROR_TEMP_DIR, c.getString(R.string.http_download_status_temp_dir_error));
    map.put(TransferState.STOPPED, c.getString(R.string.azureus_manager_item_stopped));
    map.put(TransferState.PAUSING, c.getString(R.string.pausing));
    map.put(TransferState.CANCELING, c.getString(R.string.canceling));
    map.put(TransferState.CANCELED, c.getString(R.string.torrent_fetcher_download_status_canceled));
    map.put(TransferState.WAITING, c.getString(R.string.waiting));
    map.put(TransferState.COMPLETE, c.getString(R.string.peer_http_download_status_complete));
    map.put(TransferState.UPLOADING, c.getString(R.string.peer_http_upload_status_uploading));
    map.put(TransferState.UNCOMPRESSING, c.getString(R.string.http_download_status_uncompressing));
    map.put(TransferState.DEMUXING, c.getString(R.string.transfer_status_demuxing));
    map.put(TransferState.ERROR_DISK_FULL, c.getString(R.string.error_no_space_left_on_device));
    map.put(TransferState.SCANNING, c.getString(R.string.scanning));
    map.put(
        TransferState.ERROR_CONNECTION_TIMED_OUT, c.getString(R.string.error_connection_timed_out));
    map.put(TransferState.UNKNOWN, "");
    return map;
  }
}
