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

import com.frostwire.gui.filters.TableLineFilter;
import com.frostwire.util.Logger;
import com.limegroup.gnutella.settings.SearchSettings;
import java.util.ArrayList;
import java.util.List;

/**
 * Filters out certain rows from the data model.
 *
 * @author Sumeet Thadani, Sam Berlin
 */
public class TableRowFilteredModel extends ResultPanelModel {
  private static final Logger LOG = Logger.getLogger(TableRowFilteredModel.class);

  /** A list of all filtered results. */
  private final List<SearchResultDataLine> HIDDEN;

  /** The filter to use in this row filter. */
  private final TableLineFilter<SearchResultDataLine> FILTER;

  /** The Junk Filter */
  private TableLineFilter<SearchResultDataLine> junkFilter = AllowFilter.instance();

  private int _numResults;

  /** Constructs a TableRowFilter with the specified TableLineFilter. */
  public TableRowFilteredModel(TableLineFilter<SearchResultDataLine> f) {
    super();
    if (f == null) {
      throw new NullPointerException("null filter");
    }
    FILTER = f;
    HIDDEN = new ArrayList<>();
    _numResults = 0;
  }

  /**
   * Returns true if Table is sorted which means either it is really sorted OR 'move junk to bottom'
   * is selected which is also some kind of sorting!
   */
  public boolean isSorted() {
    return super.isSorted() || SearchSettings.moveJunkToBottom();
  }

  /** Determines whether this line should be added. */
  public int add(SearchResultDataLine tl, int row) {
    if (isShown(tl)) {
      return super.add(tl, row);
    }
    hide(tl);
    return -1;
  }

  /** Whether the line passes the junk setting and the filter. */
  private boolean isShown(SearchResultDataLine line) {
    return (junkFilter.allow(line) || !SearchSettings.hideJunk()) && allow(line);
  }

  /**
   * Counts a line that isn't shown. Junk hidden by the junk setting is dropped, lines the filter
   * rejects are kept so a later filter can show them again.
   */
  private void hide(SearchResultDataLine line) {
    if (junkFilter.allow(line) || !SearchSettings.hideJunk()) {
      HIDDEN.add(line);
    }
    _numResults += 1;
  }

  /** Intercepts to clear the hidden map. */
  protected void simpleClear() {
    _numResults = 0;
    HIDDEN.clear();
    super.simpleClear();
  }

  @Override
  public void clear() {
    _numResults = 0;
    HIDDEN.clear();
    super.clear();
  }

  /** Notification that the filters have changed. Fires one table-changed event. */
  void filtersChanged() {
    rebuild();
  }

  /**
   * Gives the line of torrent {@code hash}, shown or filtered out, the signed copy {@code
   * distributed} that a distributed-search peer returned, unless that line already names a peer.
   * Only the peer's copy carries the peer that the finished download endorses, and regular search
   * engines answer before peers do, so dropping the later duplicate lost every endorsement.
   *
   * @param hash the torrent's info hash, compared whatever its case
   * @param distributed the peer's copy; a copy that names no peer replaces nothing
   * @return true if a line now holds {@code distributed}
   */
  boolean preferDistributedSource(String hash, UISearchResult distributed) {
    if (hash == null || distributed == null || distributed.getDistributedSourcePeerHex() == null) {
      return false;
    }
    int row = -1;
    SearchResultDataLine target = null;
    synchronized (getListLock()) {
      for (int i = 0; i < _list.size(); i++) {
        if (takesPeerCopy(_list.get(i), hash)) {
          row = i;
          target = _list.get(i);
          break;
        }
      }
    }
    if (target == null) {
      for (SearchResultDataLine line : HIDDEN) {
        if (takesPeerCopy(line, hash)) {
          target = line;
          break;
        }
      }
    }
    if (target == null) {
      return false;
    }
    target.initialize(distributed);
    if (row >= 0) {
      fireTableRowsUpdated(row, row);
    }
    return true;
  }

  /** Whether {@code line} shows torrent {@code hash} from a source that names no peer. */
  private static boolean takesPeerCopy(SearchResultDataLine line, String hash) {
    UISearchResult current = line.getInitializeObject();
    return current != null
        && hash.equalsIgnoreCase(current.getHash())
        && current.getDistributedSourcePeerHex() == null;
  }

  /** Sets the Junk Filter. Pass null as argument to disable the filter */
  void setJunkFilter(TableLineFilter<SearchResultDataLine> junkFilter) {
    if (junkFilter != null) {
      this.junkFilter = junkFilter;
    } else {
      this.junkFilter = AllowFilter.instance();
    }
  }

  /** Determines whether or not the specified line is allowed by the filter. */
  private boolean allow(SearchResultDataLine line) {
    return FILTER.allow(line);
  }

  /**
   * Re-applies the filters to every line, shown or hidden. The shown lines replace the rows in one
   * step, sorted once and indexed once, instead of being re-added one by one: that sorted insert
   * and re-index per line was O(N²) on the EDT, plus one table event per line.
   */
  private void rebuild() {
    List<SearchResultDataLine> lines;
    synchronized (getListLock()) {
      lines = new ArrayList<>(_list.size() + HIDDEN.size());
      lines.addAll(_list);
    }
    lines.addAll(HIDDEN);
    HIDDEN.clear();
    _numResults = 0;
    List<SearchResultDataLine> shown = new ArrayList<>(lines.size());
    for (SearchResultDataLine line : lines) {
      if (isShown(line)) {
        shown.add(line);
      } else {
        hide(line);
      }
    }
    setRows(shown);
  }

  private int getFilteredResults() {
    return super.getTotalResults();
  }

  /**
   * Returns the number of results received by this tab, counting both the rows shown and the ones
   * currently hidden by filters.
   */
  public int getTotalResults() {
    return getFilteredResults() + _numResults;
  }
}
