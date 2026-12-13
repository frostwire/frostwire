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

/**
 * The state of a transfer, shared by torrents and HTTP downloads. Every state has a text in the
 * transfers list of both apps; {@link #isErrored(TransferState)} tells the failure states apart.
 *
 * @author gubatron
 * @author aldenml
 */
public enum TransferState {
  /** All the data was received and the download is being post-processed before it completes. */
  FINISHING,
  /** The torrent engine is verifying the files on disk or the resume data. */
  CHECKING,
  /**
   * A torrent is fetching its metadata (the info dictionary) from peers, as happens with a magnet
   * link.
   */
  DOWNLOADING_METADATA,
  /** The {@code .torrent} file itself is being downloaded, before the torrent starts. */
  DOWNLOADING_TORRENT,
  /** Data is being downloaded. */
  DOWNLOADING,
  /**
   * libtorrent's finished state: everything the user selected is downloaded, but the torrent is not
   * seeding.
   */
  FINISHED,
  /** The torrent is complete and is being uploaded to other peers. */
  SEEDING,
  /** The transfer is paused, by the user or by the engine. */
  PAUSED,
  /** Generic failure with no more specific cause. */
  ERROR,
  /** The downloaded file could not be copied from the temporary location to its final place. */
  ERROR_MOVING_INCOMPLETE,
  /** The MD5 of the downloaded file did not match the expected one. */
  ERROR_HASH_MD5,
  /** The signature of the downloaded file was wrong. */
  ERROR_SIGNATURE,
  /**
   * The torrent could not be fetched because not enough peers were found; the desktop offers a
   * retry for this state.
   */
  ERROR_NOT_ENOUGH_PEERS,
  /** The host name could not be resolved, which is taken as no Internet access. */
  ERROR_NO_INTERNET,
  /** The directory where the file is saved could not be created. */
  ERROR_SAVE_DIR,
  /** The temporary directory could not be created. */
  ERROR_TEMP_DIR,
  /** The torrent engine is not running. */
  STOPPED,
  /** A pause was requested and is being carried out. */
  PAUSING,
  /** A cancel was requested and is being carried out. */
  CANCELING,
  /** The transfer was canceled or removed by the user. */
  CANCELED,
  /** The transfer was created but has not started. */
  WAITING,
  /** An HTTP download finished and its file is in its final place. */
  COMPLETE,
  /** Data is being sent to a peer. */
  UPLOADING,
  /** A post-download step ("Uncompressing" in the lists) that unpacks a compressed file. */
  UNCOMPRESSING,
  /**
   * A post-download step ("Demuxing" in the lists) that processes the audio and video streams of
   * the downloaded media.
   */
  DEMUXING,
  /** The state could not be determined from the underlying engine. */
  UNKNOWN,
  /** The disk ran out of space ("No space left on device"). */
  ERROR_DISK_FULL,
  /**
   * The transfer is being redirected ("Redirecting" in the desktop list); nothing in this code base
   * sets it at the moment.
   */
  REDIRECTING,
  /**
   * Meant for a transfer being played while it downloads; nothing in this code base sets it at the
   * moment.
   */
  STREAMING,
  /**
   * Set by HTTP downloads right after the file was moved to its final place and just before {@code
   * COMPLETE}; the lists show it as "scanning".
   */
  SCANNING,
  /** The connection timed out or failed its SSL handshake. */
  ERROR_CONNECTION_TIMED_OUT,
  /**
   * An I2P only torrent paused because the I2P router it uses is not usable; it resumes by itself
   * when the router is usable again.
   */
  WAITING_FOR_I2P;

  /**
   * Tells whether a state is one of the failure states: {@code ERROR} and every {@code ERROR_*}
   * constant.
   *
   * @param state the state to test, not null
   * @return true for a failure state
   */
  public static boolean isErrored(TransferState state) {
    return state.equals(TransferState.ERROR)
        || state.equals(TransferState.ERROR_MOVING_INCOMPLETE)
        || state.equals(TransferState.ERROR_HASH_MD5)
        || state.equals(TransferState.ERROR_SIGNATURE)
        || state.equals(TransferState.ERROR_NOT_ENOUGH_PEERS)
        || state.equals(TransferState.ERROR_NO_INTERNET)
        || state.equals(TransferState.ERROR_SAVE_DIR)
        || state.equals(TransferState.ERROR_TEMP_DIR)
        || state.equals(TransferState.ERROR_DISK_FULL)
        || state.equals(TransferState.ERROR_CONNECTION_TIMED_OUT);
  }
}
