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

/**
 * A transfer backed by a torrent: adds torrent-specific information (info hash, peers and seeds),
 * pause and resume, and a removal that can also delete the {@code .torrent}.
 *
 * @author gubatron
 * @author aldenml
 */
public interface BittorrentDownload extends Transfer {
  /**
   * Returns the info hash of the torrent as a hexadecimal string, or null when it cannot be read.
   */
  String getInfoHash();

  /**
   * Generates a magnet URI using the current information in the torrent. If the underlying torrent
   * handle is invalid, null is returned.
   *
   * @return
   */
  String magnetUri();

  /** Returns the number of peers currently connected, seeds included. */
  int getConnectedPeers();

  /** Returns the number of peers known for the torrent, connected or not. */
  int getTotalPeers();

  /** Returns the number of connected peers that have the complete torrent. */
  int getConnectedSeeds();

  /** Returns the number of seeds known for the torrent, connected or not. */
  int getTotalSeeds();

  /**
   * For multi files torrents, returns the folder containing the files (savePath/torrentName) For
   * single file torrents, returns the path to the single file of the torrent (savePath/singleFile)
   *
   * @return
   */
  File getContentSavePath();

  /** Returns whether the torrent is paused. */
  boolean isPaused();

  /**
   * Returns whether all wanted data is complete and the torrent is being uploaded to other peers.
   */
  boolean isSeeding();

  /** Returns whether all the data the user selected is downloaded. */
  boolean isFinished();

  /** Pauses the torrent. */
  void pause();

  /** Resumes a paused torrent. */
  void resume();

  /**
   * Removes the torrent from the session.
   *
   * @param deleteTorrent also delete the saved {@code .torrent} file
   * @param deleteData also delete the downloaded files from disk
   */
  void remove(boolean deleteTorrent, boolean deleteData);

  /**
   * Adds up the number of bytes per file extension and returns the winning file extension for the
   * torrent.
   *
   * <p>If the files are not known, then it returns "torrent"
   *
   * @return
   */
  String getPredominantFileExtension();
}
