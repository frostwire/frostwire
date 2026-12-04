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

package com.frostwire.android.gui.transfers;

/**
 * Describes a torrent that is about to be downloaded, independently of where it came from (a search
 * result or a plain URL). Any value that is not known for a given source is returned as null (or -1
 * for the size).
 *
 * @author gubatron
 * @author aldenml
 */
public interface TorrentDownloadInfo {

  /** Returns a magnet URI for the torrent, or null when the source does not provide one. */
  String makeMagnetUri();

  /** Returns the URL (a {@code .torrent} file URL or magnet link) the torrent is fetched from. */
  String getTorrentUrl();

  /** Returns the web page that describes the torrent, or null if unknown. */
  String getDetailsUrl();

  /**
   * Returns the name to show for the transfer; for a plain URL without a name it is the last
   * segment of the URL.
   */
  String getDisplayName();

  /** Returns the total size of the torrent's content in bytes, or -1 when unknown. */
  long getSize();

  /**
   * Returns the torrent's info hash as 40 hexadecimal characters, or null when not known or not a
   * valid hex hash.
   */
  String getHash();

  /**
   * Returns the path of the single file inside the torrent to download (crawled results), or null
   * to download the whole torrent.
   */
  String getRelativePath();

  /**
   * Returns the URL of the page that referred to the torrent, sent as the HTTP referrer when
   * fetching it, or null.
   */
  String getReferrerUrl();

  /** Verified distributed-search peer whose result initiated this transfer, if applicable. */
  default byte[] getDistributedSourcePeerPub() {
    return null;
  }
}
