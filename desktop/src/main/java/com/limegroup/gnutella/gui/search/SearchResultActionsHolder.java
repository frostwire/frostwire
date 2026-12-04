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

package com.limegroup.gnutella.gui.search;

import com.limegroup.gnutella.gui.tables.AbstractTableMediator;

/**
 * Value of the Actions column of the results table: it carries the {@link UISearchResult} so the
 * cell renderer can show its play, download and browse icons, and sorts by display name.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchResultActionsHolder implements Comparable<SearchResultActionsHolder> {
  private final UISearchResult sr;
  private final String displayName;

  /** Creates the holder for {@code sr}, remembering its display name at this moment. */
  public SearchResultActionsHolder(final UISearchResult sr) {
    this.sr = sr;
    this.displayName = sr.getDisplayName();
  }

  /** Orders holders by the display name of their results, using the table's string comparison. */
  public int compareTo(SearchResultActionsHolder o) {
    return AbstractTableMediator.compare(sr.getDisplayName(), o.sr.getDisplayName());
  }

  /** Returns the search result this Actions cell stands for. */
  public UISearchResult getSearchResult() {
    return sr;
  }

  /** Returns the display name captured when the holder was created. */
  public String toString() {
    return displayName;
  }
}
