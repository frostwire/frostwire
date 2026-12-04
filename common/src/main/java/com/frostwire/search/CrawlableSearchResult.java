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
 * A result that may need a second, deeper request (a crawl) before it can be shown. {@link
 * SearchManager} hands results whose {@link #isComplete()} is false to the performer's {@code
 * crawl} method instead of delivering them to the listeners.
 *
 * @author gubatron
 * @author aldenml
 */
public interface CrawlableSearchResult extends SearchResult {
  /**
   * Returns true if this result is ready to be shown as is, false if it still has to be crawled
   * first.
   */
  boolean isComplete();
}
