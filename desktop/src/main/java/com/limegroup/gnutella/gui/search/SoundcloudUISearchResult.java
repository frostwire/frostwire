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

import com.frostwire.gui.tabs.TransfersTab;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.soundcloud.SoundcloudSearchResult;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.util.DesktopParallelExecutor;
import com.limegroup.gnutella.gui.util.PopupUtils;
import javax.swing.*;

/**
 * Table adapter for a SoundCloud track. Download resolves the track's download address on a
 * background thread, then starts the transfer from the EDT and shows the Transfers tab.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SoundcloudUISearchResult extends AbstractUISearchResult {
  private final SoundcloudSearchResult sr;

  SoundcloudUISearchResult(SoundcloudSearchResult sr, SearchEngine se, String query) {
    super(sr, se, query);
    this.sr = sr;
  }

  @Override
  public void download(boolean partial) {
    DesktopParallelExecutor.execute(
        () -> {
          sr.getDownloadUrl();
          GUIMediator.safeInvokeLater(
              () -> {
                GUIMediator.instance().showTransfers(TransfersTab.FilterMode.ALL);
                GUIMediator.instance().openSoundcloudTrackUrl(sr.getDetailsUrl(), sr, false);
                showSearchResultWebPage(false);
              });
        });
  }

  @Override
  public JPopupMenu createMenu(
      JPopupMenu popupMenu, SearchResultDataLine[] lines, SearchResultMediator rp) {
    PopupUtils.addMenuItem(
        SearchMediator.DOWNLOAD_STRING, e -> download(false), popupMenu, lines.length > 0, 1);
    PopupUtils.addMenuItem(
        SearchMediator.SOUNDCLOUD_DETAILS_STRING,
        e -> showSearchResultWebPage(true),
        popupMenu,
        lines.length == 1,
        2);
    return popupMenu;
  }

  @Override
  public String getHash() {
    return null;
  }

  @Override
  public int getSeeds() {
    return 200;
  }
}
