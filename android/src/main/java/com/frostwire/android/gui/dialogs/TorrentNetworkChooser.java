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

package com.frostwire.android.gui.dialogs;

import android.app.Dialog;
import android.content.Context;
import androidx.appcompat.app.AlertDialog;
import com.frostwire.android.R;
import com.frostwire.android.gui.transfers.UIBittorrentDownload;
import com.frostwire.android.gui.util.TorrentNetworkChoice;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.TorrentNetworkMode;
import java.util.concurrent.Executor;

/**
 * The dialog that lets the user choose which networks one torrent may use: Mixed, I2P only or
 * Clearnet only. Used by the transfer's context menu and by the Details tab. The choice is applied
 * through {@link UIBittorrentDownload#setNetworkMode}, off the main thread (it reads the torrent's
 * hash through libtorrent), and the caller is told on the main thread when it is applied.
 */
public final class TorrentNetworkChooser {

  private TorrentNetworkChooser() {}

  /**
   * Shows the chooser with the torrent's current mode selected.
   *
   * @param context an activity context
   * @param download the torrent
   * @param onChanged run on the main thread after a new mode was applied; may be null
   * @return the dialog, so the caller can track and dismiss it
   */
  public static Dialog show(Context context, UIBittorrentDownload download, Runnable onChanged) {
    CharSequence[] labels = new CharSequence[TorrentNetworkChoice.MODES.size()];
    for (int i = 0; i < labels.length; i++) {
      labels[i] =
          context.getString(TorrentNetworkChoice.labelRes(TorrentNetworkChoice.MODES.get(i)));
    }
    int current = TorrentNetworkChoice.indexOf(download.getCachedNetworkMode());
    return new AlertDialog.Builder(context)
        .setTitle(R.string.transfer_network)
        .setSingleChoiceItems(
            labels,
            current,
            (dialog, which) -> {
              TorrentNetworkMode chosen = TorrentNetworkChoice.modeAt(which);
              dialog.dismiss();
              if (chosen != download.getCachedNetworkMode()) {
                apply(
                    download,
                    chosen,
                    r -> SystemUtils.postToHandler(SystemUtils.HandlerThreadName.MISC, r),
                    SystemUtils::postToUIThread,
                    onChanged);
              }
            })
        .setNegativeButton(android.R.string.cancel, null)
        .show();
  }

  /**
   * Applies a chosen mode: the engine call runs on {@code background}, then {@code onChanged} runs
   * on {@code ui} (only when the engine recorded the choice).
   */
  static void apply(
      UIBittorrentDownload download,
      TorrentNetworkMode mode,
      Executor background,
      Executor ui,
      Runnable onChanged) {
    background.execute(
        () -> {
          if (download.setNetworkMode(mode) && onChanged != null) {
            ui.execute(onChanged);
          }
        });
  }
}
