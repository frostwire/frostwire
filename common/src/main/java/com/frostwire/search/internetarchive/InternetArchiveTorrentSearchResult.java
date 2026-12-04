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

package com.frostwire.search.internetarchive;

import com.frostwire.search.torrent.TorrentSearchResult;

/**
 * The {@code .torrent} file Archive.org generates for an item, offered as a torrent result. It has
 * no info-hash up front ({@code getHash} is null) and reports a fixed 3 seeds.
 *
 * @author gubatron
 * @author aldenml
 */
public class InternetArchiveTorrentSearchResult extends InternetArchiveCrawledSearchResult
    implements TorrentSearchResult {
  private final long size;

  /**
   * Creates the torrent result for an item.
   *
   * @param sr the parent Archive.org item
   * @param file the item's torrent file entry
   * @param size the total size in bytes of the item's files, which is the size of the torrent's
   *     payload rather than of the {@code .torrent} file
   */
  public InternetArchiveTorrentSearchResult(
      InternetArchiveSearchResult sr, InternetArchiveFile file, long size) {
    super(sr, file);
    this.size = size;
  }

  @Override
  public String getTorrentUrl() {
    return getDownloadUrl();
  }

  @Override
  public String getReferrerUrl() {
    return getDetailsUrl();
  }

  @Override
  public int getSeeds() {
    return 3;
  }

  @Override
  public String getHash() {
    return null;
  }

  @Override
  public long getSize() {
    return size;
  }
}
