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
import java.util.Comparator;

/**
 * Decides which results a {@link SearchView} shows, in which group each one goes and how the
 * results inside a group are ordered.
 *
 * @author gubatron
 * @author aldenml
 */
public interface SearchFilter {
  /**
   * Filter that accepts everything, puts it all in the {@link FilterKey#NULL} group and does not
   * order it (its comparator treats all results as equal).
   */
  SearchFilter NONE =
      new SearchFilter() {
        private Comparator<SearchResult> CMP = (o1, o2) -> 0;

        @Override
        public FilterKey key(SearchResult sr) {
          return FilterKey.NULL;
        }

        @Override
        public boolean accept(SearchResult sr) {
          return true;
        }

        @Override
        public Comparator<SearchResult> comparator() {
          return CMP;
        }
      };

  /**
   * Returns the group the result belongs to.
   *
   * @param sr the result
   */
  FilterKey key(SearchResult sr);

  /**
   * Returns true if the result should appear in the view.
   *
   * @param sr the result
   */
  boolean accept(SearchResult sr);

  /**
   * Returns the order of results inside a group. Groups keep their results in a sorted set built on
   * this comparator, so results it considers equal are stored only once.
   */
  Comparator<SearchResult> comparator();
}
