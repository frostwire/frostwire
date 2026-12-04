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

import com.frostwire.search.AbstractFileSearchResult;
import com.frostwire.search.engines.SearchEngine;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.util.PopupUtils;
import javax.swing.*;

/**
 * Table adapter for a preliminary result of a Telluride (video site) search, such as a video page
 * that has not been resolved into downloadable formats yet. Its download starts a new, video-typed
 * search on the page's URL to list the formats; its seed count is the video's view count and it has
 * no info hash.
 */
public class TelluridePartialUISearchResult<S extends AbstractFileSearchResult>
    extends AbstractUISearchResult {
  /**
   * Wraps a partial result.
   *
   * @param sr the result from the site search
   * @param se the engine that produced it
   * @param query the text of the search
   */
  public TelluridePartialUISearchResult(S sr, SearchEngine se, String query) {
    super(sr, se, query);
  }

  @Override
  public void download(boolean partial) {
    SearchInformation searchInformation =
        SearchInformation.createTitledKeywordSearch(
            getSearchResult().getDetailsUrl(),
            null,
            MediaType.getVideoMediaType(),
            "yt:" + getQuery()); // title
    SearchMediator.instance().triggerSearch(searchInformation);
  }

  @Override
  public JPopupMenu createMenu(
      JPopupMenu popupMenu, SearchResultDataLine[] lines, SearchResultMediator rp) {
    PopupUtils.addMenuItem(
        SearchMediator.DOWNLOAD_STRING, e -> download(false), popupMenu, lines.length > 0, 2);
    PopupUtils.addMenuItem(
        SearchMediator.TELLURIDE_DETAILS_STRING + " " + getSearchResult().getSource(),
        e -> showSearchResultWebPage(true),
        popupMenu,
        lines.length == 1,
        3);
    return popupMenu;
  }

  @Override
  public String getHash() {
    return null;
  }

  @SuppressWarnings("unchecked")
  @Override
  public int getSeeds() {
    return ((S) getSearchResult()).getViewCount();
  }
}
