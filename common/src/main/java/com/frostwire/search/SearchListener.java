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

import java.util.List;

/**
 * Receives the results, errors and end of searches run through a {@link SearchManager} or a
 * performer. Callbacks arrive on search worker threads, not on a UI thread.
 *
 * @author gubatron
 * @author aldenml
 */
public interface SearchListener {
  /**
   * Called when a performer found results.
   *
   * @param token identifier of the search
   * @param results the results, in the order found
   */
  void onResults(long token, List<? extends SearchResult> results);

  /**
   * Called when the search with this token was stopped. {@link SearchManager} calls it once no task
   * of the search is left, whether they finished or were stopped.
   *
   * @param token identifier of the search
   */
  void onStopped(long token);

  /**
   * Called when a search failed.
   *
   * @param token identifier of the search
   * @param error what went wrong
   */
  void onError(long token, SearchError error);
}
