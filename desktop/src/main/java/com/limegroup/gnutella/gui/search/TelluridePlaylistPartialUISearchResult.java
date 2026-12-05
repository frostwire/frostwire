/*
 *     Created by Angel Leon (@gubatron)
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

import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.limegroup.gnutella.MediaType;
import com.limegroup.gnutella.gui.util.PopupUtils;
import javax.swing.*;

/**
 * Table adapter for an entry listed from a video website playlist or channel page. Download starts
 * a new video-typed search on the entry's URL to resolve its formats, and play opens its page. It
 * reports the extension {@code mp4} so it is counted and shown under the Video media type, and has
 * no info hash and 0 seeds.
 */
public class TelluridePlaylistPartialUISearchResult extends AbstractUISearchResult {
  /**
   * Wraps a playlist entry.
   *
   * @param sr the entry listed from the playlist
   * @param se the engine that produced it
   * @param query the text of the search
   */
  public TelluridePlaylistPartialUISearchResult(
      TellurideSearchResult sr, SearchEngine se, String query) {
    super(sr, se, query);
  }

  @Override
  public void download(boolean partial) {
    SearchInformation searchInformation =
        SearchInformation.createTitledKeywordSearch(
            getSearchResult().getDetailsUrl(),
            null,
            MediaType.getVideoMediaType(),
            "yt:" + getQuery());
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
  public String getExtension() {
    // Playlist partial results are video website videos — no filename extension is set on the
    // underlying TellurideSearchResult, so we explicitly report "mp4" so that:
    //  (a) SchemaBox.updateCounters() increments the Video tab counter, and
    //  (b) MediaTypeFilter allows the result through when the Video tab is selected.
    return "mp4";
  }

  @Override
  public String getHash() {
    return null;
  }

  @Override
  public void play() {
    showSearchResultWebPage(true);
  }

  @Override
  public int getSeeds() {
    return 0;
  }
}
