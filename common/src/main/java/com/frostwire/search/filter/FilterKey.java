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

/**
 * Identifies a group of results produced by a {@link SearchFilter}, and decides the order of the
 * groups in a {@link SearchView}.
 *
 * @author gubatron
 * @author aldenml
 */
public interface FilterKey extends Comparable<FilterKey> {
  /**
   * The key of results that belong to no particular group; it displays as an empty string and is
   * only equal to itself, any other key compares as smaller than it.
   */
  FilterKey NULL =
      new FilterKey() {
        @Override
        public String display() {
          return "";
        }

        @Override
        public int compareTo(FilterKey o) {
          if (this.equals(o)) {
            return 0;
          }
          return 1;
        }
      };

  /** Returns the label to show for the group. */
  String display();
}
