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
import com.frostwire.util.Ref;
import java.lang.ref.WeakReference;
import java.util.*;

/**
 * Holds every result of one search, identified by its token, and keeps the {@link SearchView}s
 * created from it up to date as results arrive. Views are referenced weakly, so a view nobody holds
 * is dropped. Results are added by {@link SearchManager} for each search table registered with it.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchTable {
  private final long token;
  private final LinkedList<SearchResult> data;
  private final LinkedList<WeakReference<SearchView>> views;
  private final Object lock;

  /**
   * Creates an empty table.
   *
   * @param token identifier of the search whose results this table stores
   */
  public SearchTable(long token) {
    this.token = token;
    this.data = new LinkedList<>();
    this.views = new LinkedList<>();
    this.lock = new Object();
  }

  /** Returns the identifier of the search this table belongs to. */
  public long token() {
    return token;
  }

  /** Returns an unmodifiable live view of all the results added so far, in arrival order. */
  public List<SearchResult> data() {
    return Collections.unmodifiableList(data);
  }

  /**
   * Creates a view of this table and keeps it updated with later results.
   *
   * @param filter decides which results the view shows and how it groups them
   * @return the new view, already filled with the current results
   */
  public SearchView view(SearchFilter filter) {
    SearchView v = new SearchView(this, filter);
    synchronized (lock) {
      views.add(Ref.weak(v));
    }
    return v;
  }

  /**
   * Appends results to the table and forwards them to every live view. The result list itself is
   * not synchronized; only the view registry is.
   *
   * @param results the new results
   */
  public void add(List<? extends SearchResult> results) {
    data.addAll(results);
    synchronized (lock) {
      Iterator<WeakReference<SearchView>> it = views.iterator();
      while (it.hasNext()) {
        WeakReference<SearchView> r = it.next();
        if (Ref.alive(r)) {
          r.get().add(results);
        } else {
          it.remove();
        }
      }
    }
  }

  /** Removes all results from the table and clears every live view. */
  public void clear() {
    data.clear();
    synchronized (lock) {
      Iterator<WeakReference<SearchView>> it = views.iterator();
      while (it.hasNext()) {
        WeakReference<SearchView> r = it.next();
        if (Ref.alive(r)) {
          r.get().clear();
        } else {
          it.remove();
        }
      }
    }
  }

  /**
   * This method is implemented calling {@link #add(List)} with a list of a single element.
   *
   * @param sr
   */
  public void add(SearchResult sr) {
    add(Arrays.asList(sr));
  }
}
