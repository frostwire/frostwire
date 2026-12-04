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

package com.frostwire.search;

/**
 * Fetches the .torrent metadata that a magnet link points to. It is installed with {@link
 * CrawlCacheManager#setMagnetDownloader(MagnetDownloader)} and used when crawling torrent results
 * that only have a magnet.
 *
 * @author gubatron
 * @author aldenml
 */
public interface MagnetDownloader {
  /**
   * Downloads the torrent metadata of a magnet link; blocks until it has it or the timeout expires.
   *
   * @param magnet the magnet URI
   * @param timeout how long to wait, in seconds (callers pass 20)
   * @return the bencoded torrent metadata, or null if it could not be fetched
   */
  byte[] download(String magnet, int timeout);
}
