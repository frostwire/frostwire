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

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.search.SearchResult;
import com.frostwire.search.torrent.TorrentSearchResult;
import java.util.function.Supplier;

/**
 * The file that a search result offers, whichever class its engine uses for results. The tools for
 * AI agents describe, filter and sort results by it.
 *
 * @param torrent true for a torrent, false for a file with a web address
 * @param filename the file's name
 * @param size the size in bytes, or -1 if the engine doesn't tell
 * @param seeds the torrent's seeds; 0 for a file with a web address
 * @param hash the torrent's info hash; may be null
 * @param url gives the address of the .torrent, the magnet link or the address of the file, or
 *     null. It can wait for the network: SoundCloud looks up the address of a song when asked
 */
public record FoundFile(
    boolean torrent, String filename, long size, int seeds, String hash, Supplier<String> url) {

  /**
   * Returns the file of a result, or null if it has none to download yet, like the page of a video.
   *
   * @param result the result of any engine
   */
  public static FoundFile of(SearchResult result) {
    if (result instanceof CompositeFileSearchResult c) {
      if (c.isTorrent()) {
        return new FoundFile(
            true,
            c.getFilename(),
            c.getSize(),
            c.getSeeds().orElse(0),
            c.getTorrentHash().orElse(null),
            () -> c.getTorrentUrl().orElse(null));
      }
      return c.getHttpDownloadUrl()
          .map(url -> new FoundFile(false, c.getFilename(), c.getSize(), 0, null, () -> url))
          .orElse(null);
    }
    if (result instanceof TorrentSearchResult t) {
      return new FoundFile(
          true, t.getFilename(), t.getSize(), t.getSeeds(), t.getHash(), t::getTorrentUrl);
    }
    if (result instanceof HttpSearchResult h) {
      return new FoundFile(false, h.getFilename(), h.getSize(), 0, null, h::getDownloadUrl);
    }
    return null;
  }
}
