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
import java.util.*;

/**
 * A filtered, grouped projection of a {@link SearchTable}: results the filter accepts are put in
 * groups by the filter's key, groups ordered by key. A {@link SearchViewListener} is told when it
 * changes. Not synchronized.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchView {
  private final SearchTable table;
  private final SearchFilter filter;
  private final SortedMap<FilterKey, SearchGroup> groups;
  private SearchViewListener listener;

  /**
   * Creates a view and fills it with the results the table already has. Use {@link
   * SearchTable#view(SearchFilter)} to also receive later results.
   *
   * @param table the table to project
   * @param filter the filter that selects, groups and orders the results
   */
  public SearchView(SearchTable table, SearchFilter filter) {
    this.table = table;
    this.filter = filter;
    this.groups = new TreeMap<>();
    add(table.data());
  }

  /** Returns the filter this view applies. */
  public SearchFilter filter() {
    return filter;
  }

  /** Returns an unmodifiable live view of the groups, ordered by key. */
  public SortedMap<FilterKey, SearchGroup> groups() {
    return Collections.unmodifiableSortedMap(groups);
  }

  /**
   * Adds the results the filter accepts to their groups and tells the listener which ones were
   * added; the listener is not called if none was accepted.
   *
   * @param results candidate results
   */
  public void add(List<? extends SearchResult> results) {
    LinkedList<SearchResult> added = new LinkedList<>();
    for (SearchResult sr : results) {
      if (filter.accept(sr)) {
        FilterKey key = filter.key(sr);
        SearchGroup group = groups.get(key);
        if (group == null) {
          group = new SearchGroup(filter);
          groups.put(key, group);
        }
        group.add(sr);
        added.add(sr);
      }
    }
    if (listener != null && added.size() > 0) {
      listener.viewAdded(this, added);
    }
  }

  /**
   * Clears the view and rebuilds it from the table, to apply changes in what the filter would
   * answer.
   */
  public void refresh() {
    clear();
    add(table.data());
  }

  /** Returns the listener, or null if none is set. */
  public SearchViewListener getListener() {
    return listener;
  }

  /**
   * Sets the single listener notified of changes.
   *
   * @param listener the listener, or null to remove it
   */
  public void setListener(SearchViewListener listener) {
    this.listener = listener;
  }

  /** Empties every group and tells the listener that the view changed. */
  public void clear() {
    for (SearchGroup g : groups.values()) {
      g.clear();
    }
    groups.clear();
    if (listener != null) {
      listener.viewChanged(this);
    }
  }
}
