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
 * Created on 4/20/16.
 *
 * @author gubatron
 * @author aldenml
 */
public interface TorrentFetcherListener {
  /**
   * Called once the metadata of a torrent has been fetched for a {@code TorrentFetcherDownload}
   * that was given this listener; the listener, not the fetcher, then decides whether and how to
   * start the transfer. Called from the fetcher's callback thread, not the main thread, and at most
   * once per fetcher.
   *
   * @param torrentInfoData the bencoded torrent info bytes
   * @param magnetUri the magnet URI the metadata was fetched for
   * @param torrentFetcherDownloadTokenId identifier of the fetcher download that produced the data,
   *     matching the id it was created with
   */
  void onTorrentInfoFetched(
      byte[] torrentInfoData, String magnetUri, long torrentFetcherDownloadTokenId);
}
