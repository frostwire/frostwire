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

package com.frostwire.gui.filters;

import com.limegroup.gnutella.gui.search.UISearchResult;

/**
 * Search filter that is the conjunction of other filters: a result is allowed only if every
 * delegate allows it.
 */
public class CompositeFilter implements SearchFilter {
  private final SearchFilter[] _delegates;

  /**
   * Creates a filter over {@code filters}; the array is used as is, not copied, and an empty array
   * allows everything.
   *
   * @param filters the delegates, none of them null
   */
  public CompositeFilter(SearchFilter[] filters) {
    _delegates = filters;
  }

  /**
   * Returns true when every delegate allows the result, stopping at the first one that rejects it.
   *
   * @param m the search result to test
   */
  public boolean allow(UISearchResult m) {
    for (SearchFilter delegate : _delegates) {
      if (!delegate.allow(m)) return false;
    }
    return true;
  }
}
