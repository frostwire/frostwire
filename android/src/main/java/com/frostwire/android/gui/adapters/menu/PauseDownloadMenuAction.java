/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml), Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.adapters.menu;

import android.content.Context;
import com.frostwire.android.R;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.MenuAction;
import com.frostwire.android.gui.views.TimerObserver;
import com.frostwire.transfers.BittorrentDownload;

/**
 * Menu action that pauses a BitTorrent download if it is not already paused, then asks a {@code
 * TimerObserver} context to refresh immediately.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public final class PauseDownloadMenuAction extends MenuAction {

  private final BittorrentDownload download;

  /**
   * Creates the action.
   *
   * @param context context used for the menu entry; if it is a {@code TimerObserver} it is
   *     refreshed after pausing
   * @param download the download to pause
   */
  public PauseDownloadMenuAction(Context context, BittorrentDownload download) {
    super(
        context,
        R.drawable.contextmenu_icon_pause_transfer,
        R.string.pause_torrent_menu_action,
        UIUtils.getAppIconPrimaryColor(context));
    this.download = download;
  }

  @Override
  public void onClick(Context context) {
    if (!download.isPaused()) {
      download.pause();
      if (context instanceof TimerObserver) {
        ((TimerObserver) context).onTime();
      }
    }
  }
}
