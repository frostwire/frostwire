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

package com.frostwire.gui.bittorrent;

import com.frostwire.bittorrent.CopyrightLicenseBroker;
import com.frostwire.bittorrent.PaymentOptions;
import com.frostwire.transfers.TransferState;
import java.io.File;
import java.util.Date;

/**
 * One row of the Transfers table, as the Swing UI sees it: a BitTorrent download backed by
 * libtorrent ({@link BittorrentDownload}), a torrent or magnet that is still being fetched ({@link
 * TorrentFetcherDownload}), or a plain HTTP download. Getters are polled by the table's data lines
 * on every update tick, so implementations return cached or cheap values; calls that reach into
 * libtorrent or the network are called out on the individual methods.
 *
 * @author gubatron
 * @author aldenml
 */
public interface BTDownload {
  /**
   * Returns the total size of the transfer in bytes, or -1 when it is not known yet (for example
   * while a torrent is still being fetched).
   */
  long getSize();

  /**
   * Returns the underlying torrent's name as libtorrent reports it, or null when the transfer has
   * no torrent yet. Use {@link #getDisplayName()} for what the user sees.
   */
  @SuppressWarnings("unused")
  String getName();

  /**
   * Returns the name shown in the Transfers table, which can differ from the torrent's own name (a
   * handpicked single file or a search result's title, for example).
   */
  String getDisplayName();

  /**
   * Returns true when {@link #resume()} would do something, that is when the transfer is paused.
   */
  boolean isResumable();

  /**
   * Returns true when {@link #pause()} would do something, that is when the transfer is running.
   */
  boolean isPausable();

  /**
   * Returns true once every wanted byte has been downloaded, even if the transfer is still seeding.
   */
  boolean isCompleted();

  /**
   * Returns the current lifecycle state (downloading, seeding, paused, one of the error states and
   * so on), which the Status column maps to text.
   */
  TransferState getState();

  /**
   * Returns whether an error, such as a full disk, stopped a torrent that can go on from there.
   * Other downloads that fail are over.
   */
  default boolean isStoppedByError() {
    return false;
  }

  /**
   * Removes the transfer from the session, deleting the .torrent and the downloaded data according
   * to the last {@link #setDeleteTorrentWhenRemove(boolean)} and {@link
   * #setDeleteDataWhenRemove(boolean)} values.
   */
  void remove();

  /**
   * Pauses the transfer. The libtorrent implementation queues the call on a worker thread, so the
   * transfer may report its old state for a moment after this returns.
   */
  void pause();

  /**
   * Returns the file or folder where the transfer's data is saved, or null when it is not known
   * yet. For a handpicked single file of a multi-file torrent this is that file, otherwise the
   * torrent's save folder.
   */
  File getSaveLocation();

  /**
   * Resumes a paused transfer. The libtorrent implementation queues the call on a worker thread, so
   * the state does not change until it has run.
   */
  void resume();

  /**
   * Returns the completion percentage, from 0 to 100, or -1 for an HTTP transfer whose size is not
   * known.
   */
  int getProgress();

  /**
   * Returns the number of payload bytes downloaded so far, including bytes from earlier sessions of
   * the same torrent.
   */
  long getBytesReceived();

  /**
   * Returns the number of bytes uploaded to other peers for this transfer, 0 for transfers that do
   * not seed.
   */
  long getBytesSent();

  /**
   * Returns the current download rate in kilobytes per second, 0 when nothing is being downloaded.
   * The libtorrent implementation divides by 1024, the HTTP one by 1000.
   */
  double getDownloadSpeed();

  /** Returns the current upload rate in kilobytes per second, 0 for transfers that do not seed. */
  double getUploadSpeed();

  /**
   * Returns the estimated seconds until the wanted data is downloaded, 0 when there is nothing left
   * (or nothing is known yet) and -1 when the download is stalled, so no estimate is possible.
   */
  long getETA();

  /**
   * Returns the text of the Peers column, {@code "connected/total"} peers for a torrent, empty for
   * transfers that have none.
   */
  String getPeersString();

  /**
   * Returns the text of the Seeds column, {@code "connected/total"} seeds for a torrent, empty for
   * transfers that have none.
   */
  String getSeedsString();

  /**
   * Chooses whether {@link #remove()} also deletes the .torrent file.
   *
   * @param deleteTorrentWhenRemove true to delete the .torrent on removal
   */
  void setDeleteTorrentWhenRemove(boolean deleteTorrentWhenRemove);

  /**
   * Chooses whether {@link #remove()} also deletes the downloaded data.
   *
   * @param deleteDataWhenRemove true to delete the data on removal
   */
  void setDeleteDataWhenRemove(boolean deleteDataWhenRemove);

  /**
   * Returns the torrent's info-hash as a hex string, or an empty string when the transfer is not a
   * torrent or the hash is not known (a fetcher for a {@code .torrent} URL rather than a magnet).
   */
  String getHash();

  /**
   * Returns the text of the Seeds/Peers column, {@code "totalSeeds/totalPeers"}, empty when it does
   * not apply.
   */
  String getSeedToPeerRatio();

  /**
   * Returns the share ratio (bytes uploaded divided by bytes downloaded) as text for the Share
   * Ratio column, empty when it does not apply.
   */
  String getShareRatio();

  /**
   * Returns true when the user handpicked a subset of the torrent's files, so this row stands for
   * only those files.
   */
  boolean isPartialDownload();

  /** Returns when the transfer was added, which the Started On column shows. */
  Date getDateCreated();

  /**
   * Returns the tip and donation options the torrent's creator embedded in its metadata, or null
   * when there are none or the metadata has not been read yet.
   */
  PaymentOptions getPaymentOptions();

  /**
   * Returns the copyright license declared in the torrent's metadata, or null when there is none or
   * the metadata has not been read yet.
   */
  CopyrightLicenseBroker getCopyrightLicenseBroker();

  /**
   * Returns true when enough of the transfer has been downloaded to start playing it while it
   * downloads. It checks the file on disk: not on the EDT.
   */
  boolean canPreview();

  /**
   * Returns the file that can be played while the transfer downloads, or null when nothing is ready
   * yet. For a torrent that is its biggest file, once it is playable and about 30 percent (or 10
   * MB) is contiguous from the start.
   */
  File getPreviewFile();

  /**
   * The magnet link to copy for this transfer, or null if it has none. It can ask the libtorrent
   * session, so never call it on the EDT.
   */
  default String getMagnetUri() {
    return null;
  }
}
