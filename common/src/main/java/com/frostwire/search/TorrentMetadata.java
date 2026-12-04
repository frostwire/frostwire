/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.search;

/**
 * Torrent capability composed into a {@link CompositeFileSearchResult}.
 *
 * @param url the .torrent or magnet URL
 * @param hash the info hash, as the source reports it
 * @param seeds number of seeds the source reports
 * @param referrerUrl page the torrent was found on, sent as referrer when downloading
 *     <p>Torrent-specific metadata composed into FileSearchResult. Represents the optional torrent
 *     capability.
 * @author gubatron
 */
public record TorrentMetadata(String url, String hash, int seeds, String referrerUrl) {
  /** Returns the .torrent or magnet URL. */
  public String getUrl() {
    return url;
  }

  /** Returns the info hash as the source reported it. */
  public String getHash() {
    return hash;
  }

  /** Returns the number of seeds the source reported. */
  public int getSeeds() {
    return seeds;
  }

  /** Returns the page the torrent was found on. */
  public String getReferrerUrl() {
    return referrerUrl;
  }
}
