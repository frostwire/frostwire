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

package com.frostwire.android.gui.adapters.menu;

import android.content.Context;
import com.frostwire.android.R;
import com.frostwire.android.gui.dialogs.TorrentNetworkChooser;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.gui.views.MenuAction;
import com.frostwire.android.gui.views.TimerObserver;

/**
 * Context menu entry "Network": opens the chooser for the torrent's networks (Mixed, I2P only or
 * Clearnet only) and refreshes the list when a new one was applied.
 */
public final class TransferNetworkMenuAction extends MenuAction {

  private final UIBittorrentDownload download;

  /**
   * Creates the action.
   *
   * @param context context used for the menu entry; if it is a {@code TimerObserver} it is
   *     refreshed after a choice
   * @param download the torrent whose networks are chosen
   */
  public TransferNetworkMenuAction(Context context, UIBittorrentDownload download) {
    super(
        context,
        R.drawable.contextmenu_icon_send,
        R.string.transfer_network,
        UIUtils.getAppIconPrimaryColor(context));
    this.download = download;
  }

  @Override
  public void onClick(Context context) {
    TorrentNetworkChooser.show(
        context,
        download,
        () -> {
          if (context instanceof TimerObserver) {
            ((TimerObserver) context).onTime();
          }
        });
  }
}
