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

import com.frostwire.search.SearchResult;
import com.frostwire.search.engines.SearchEngine;
import javax.swing.*;

/**
 * A single SearchResult. These are used to create {@link SearchResultDataLine}s to show search
 * results.
 */
public interface UISearchResult {
  /**
   * Returns the file name of the result, including its extension when known, as reported by the
   * search source.
   */
  String getFilename();

  /** Returns the size of the result in bytes, or a negative value when the source gave none. */
  long getSize();

  /**
   * Returns when the source created or published the result, in milliseconds since January 1, 1970
   * UTC, or a value of 0 or less when the source did not report a date (the table then shows no
   * date).
   */
  long getCreationTime();

  /**
   * Returns the name of the site or engine that produced the result, as shown in the Source column
   * of the results table.
   */
  String getSource();

  /**
   * Returns the file extension of the result without the dot, derived from {@link #getFilename()},
   * or an empty string when it has none. It decides the media type tab and icon of the row.
   */
  String getExtension();

  /**
   * Starts the transfer of this result, or, for preliminary results such as a video page or a
   * playlist, starts the secondary search that lists what can be downloaded.
   *
   * @param partial {@code true} to let the user choose which files of a torrent to download instead
   *     of taking all of them; implementations that have nothing to choose from ignore it
   */
  void download(boolean partial);

  /**
   * Adds the right-click menu items that apply to this result to {@code popupMenu}.
   *
   * @param popupMenu the menu being built, which is also returned
   * @param lines the table rows currently selected; items that only make sense for a single row are
   *     enabled only when there is exactly one
   * @param rp the results tab that owns the table, for actions that need it
   * @return {@code popupMenu}
   */
  JPopupMenu createMenu(
      JPopupMenu popupMenu, SearchResultDataLine[] lines, SearchResultMediator rp);

  /**
   * Returns the BitTorrent info hash that identifies the result, in hex, or {@code null} for
   * results that are not torrents. It is used to tell whether the item is already being downloaded.
   */
  String getHash();

  /**
   * Returns the popularity number shown in the Seeds column: the seeders the source reports for a
   * torrent, or, for sources of other kinds, a comparable count such as video views; 0 when there
   * is none.
   */
  int getSeeds();

  /** Returns the search engine that produced this result. */
  SearchEngine getSearchEngine();

  /** Returns the underlying search result that this object wraps for display. */
  SearchResult getSearchResult();

  /**
   * Opens the result's details page (see {@link #getDetailsUrl()}) in the system browser. Does
   * nothing when the source gave no page.
   *
   * @param now {@code true} to open it immediately; {@code false} to honor the "show details page
   *     after a download starts" setting, and open it after its configured delay only if that
   *     setting is on
   */
  void showSearchResultWebPage(boolean now);

  /**
   * Returns the URL of the page on the source site that describes this result, or {@code null} or
   * blank when the source has none.
   */
  String getDetailsUrl();

  /**
   * Returns the human readable title of the result shown in the Name column, which can differ from
   * {@link #getFilename()}.
   */
  String getDisplayName();

  /** Returns the text of the search that produced this result, used for relevance ranking. */
  String getQuery();

  /**
   * Plays or previews the result: streams it when the source offers a stream, or opens its page
   * when the result has no playable address. Called when the user clicks the play button of the
   * row, on the EDT.
   */
  void play();

  /**
   * Hex key of the peer that returned this distributed search result, whose karma the table shows;
   * null for every other result.
   */
  default String getDistributedSourcePeerHex() {
    return null;
  }
}
