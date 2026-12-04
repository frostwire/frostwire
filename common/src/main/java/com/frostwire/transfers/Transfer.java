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

package com.frostwire.transfers;

import java.io.File;
import java.util.Date;
import java.util.List;

/**
 * A download or upload shown in the transfers list, whether it is a torrent or an HTTP download.
 *
 * @author gubatron
 * @author aldenml
 */
public interface Transfer {
  /**
   * Returns the transfer's identifier-like name: the torrent name for a torrent, the URL for an
   * HTTP download.
   */
  String getName();

  /** Returns the name shown to the user. */
  String getDisplayName();

  /** Returns where the data is, or will be, saved on disk. */
  File getSavePath();

  /**
   * Returns the file that can be previewed or played, or null when none is available yet (for an
   * HTTP download, only once it is complete).
   */
  File previewFile();

  /** Returns the total size in bytes of the data to download; 0 or negative when unknown. */
  long getSize();

  /** Returns when the transfer was created or added. */
  Date getCreated();

  /** Returns the current state of the transfer. */
  TransferState getState();

  /** Returns the number of bytes downloaded so far. */
  long getBytesReceived();

  /** Returns the number of bytes uploaded so far; 0 for transfers that never upload. */
  long getBytesSent();

  /**
   * Returns the current download speed in bytes per second; 0 when the transfer is idle or
   * complete.
   */
  long getDownloadSpeed();

  /** Returns the current upload speed in bytes per second; 0 when nothing is being uploaded. */
  long getUploadSpeed();

  /** Returns whether the transfer is actively downloading data right now. */
  boolean isDownloading();

  /**
   * Returns the estimated seconds until the download completes; 0 when there is nothing left and -1
   * when it cannot be estimated because the speed is zero.
   */
  long getETA();

  /**
   * [0..100]
   *
   * @return
   */
  int getProgress();

  /** Returns whether the transfer finished, successfully or not, and will not change anymore. */
  boolean isComplete();

  /** Returns the individual files of the transfer; empty for a single-file transfer. */
  List<TransferItem> getItems();

  /**
   * Cancels the transfer and removes it from the list.
   *
   * @param deleteData also delete the downloaded data from disk
   */
  void remove(boolean deleteData);
}
