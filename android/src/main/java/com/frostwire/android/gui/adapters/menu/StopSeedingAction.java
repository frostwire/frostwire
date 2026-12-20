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
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.Sha1Hash;
import com.frostwire.transfers.BittorrentDownload;
import com.frostwire.util.Logger;

/**
 * Menu action that stops seeding a torrent by pausing it, provided the engine still knows the
 * torrent.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public class StopSeedingAction extends MenuAction {
  private static final Logger LOG = Logger.getLogger(StopSeedingAction.class);
  private final BittorrentDownload btDownload;

  /**
   * Creates the action.
   *
   * @param context context used for the menu entry
   * @param download the seeding download to pause
   */
  public StopSeedingAction(Context context, BittorrentDownload download) {
    super(
        context,
        R.drawable.contextmenu_icon_seed,
        R.string.seed_stop,
        UIUtils.getAppIconPrimaryColor(context));
    this.btDownload = download;
  }

  @Override
  public void onClick(Context context) {
    BittorrentDownload download = btDownload;
    if (download != null) {
      // Both find and pause can wait for the native session.
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.DOWNLOADER, () -> stopSeedingBTDownload(download));
    }
    UIUtils.showTransfersOnDownloadStart(getContext());
  }

  private static void stopSeedingBTDownload(BittorrentDownload download) {
    final Object torrentHandle = BTEngine.getInstance().find(new Sha1Hash(download.getInfoHash()));
    if (torrentHandle != null) {
      download.pause();
    } else {
      LOG.warn("stopSeedingBTDownload() could not find torrentHandle for existing torrent.");
    }
  }
}
