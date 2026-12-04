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
 * Persistent byte cache for crawl results (for example downloaded .torrent files or crawled pages),
 * keyed by string. It is installed with {@link CrawlCacheManager#setCache(CrawlCache)}; the desktop
 * backs it with a database and Android with disk files.
 *
 * @author gubatron
 * @author aldenml
 */
public interface CrawlCache {
  /**
   * Returns the data stored under {@code key}, or null when there is none.
   *
   * @param key the cache key
   */
  byte[] get(String key);

  /**
   * Stores {@code data} under {@code key}, replacing or ignoring an existing entry as the
   * implementation decides.
   *
   * @param key the cache key
   * @param data the bytes to keep
   */
  void put(String key, byte[] data);

  /**
   * Removes the entry stored under {@code key}, if any.
   *
   * @param key the cache key
   */
  void remove(String key);

  /** Removes every entry from the cache. */
  void clear();

  /** Returns the number of entries currently stored. */
  long numEntries();

  /** Returns the total size of the stored data in bytes. */
  long sizeInBytes();
}
