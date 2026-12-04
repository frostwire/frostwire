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

package com.frostwire.search.filter;

import com.frostwire.search.SearchResult;
import java.util.List;

/**
 * Receives the changes of a {@link SearchView}, on whatever thread added the results.
 *
 * @author gubatron
 * @author aldenml
 */
public interface SearchViewListener {
  /**
   * Called after the view was cleared.
   *
   * @param view the view that changed
   */
  void viewChanged(SearchView view);

  /**
   * Called after results were added to the view.
   *
   * @param view the view that changed
   * @param results only the results that the filter accepted
   */
  void viewAdded(SearchView view, List<SearchResult> results);
}
