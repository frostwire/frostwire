/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml),
 *  *            Marcelina Knitter (@marcelinkaaa)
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

package com.frostwire.android.gui.views;

import android.content.Context;
import android.view.View;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.R;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownloadItem;
import com.frostwire.transfers.TransferItem;
import java.io.File;
import java.lang.ref.WeakReference;

/** Opens the file bound to a transfer row without querying libtorrent on the UI thread. */
public final class OpenTransferFileClickListener extends ClickAdapter<Context> {
  /**
   * Creates a listener for the rows of one screen.
   *
   * @param context the screen the files are opened from; held weakly
   */
  public OpenTransferFileClickListener(Context context) {
    super(context);
  }

  @Override
  public void onClick(Context context, View view) {
    Object tag = view.getTag();
    if (tag instanceof File file) {
      open(context, file);
    } else if (tag instanceof TransferItem item) {
      WeakReference<View> button = new WeakReference<>(view);
      SystemUtils.postToHandler(
          SystemUtils.HandlerThreadName.HIGH_PRIORITY,
          () -> {
            File file = playableFile(item);
            String missing = file == null ? missingFileName(item) : null;
            if (file != null || missing != null) {
              SystemUtils.postToUIThread(
                  () -> {
                    View current = button.get();
                    Context owner = ownerRef.get();
                    if (owner != null && current != null && current.getTag() == item) {
                      if (file != null) {
                        open(owner, file);
                      } else {
                        UIUtils.showShortMessage(
                            owner, R.string.cant_open_file_does_not_exist, missing);
                      }
                    }
                  });
            }
          });
    }
  }

  private static File playableFile(TransferItem item) {
    if (item.isComplete()) {
      return item.getFile();
    }
    if (item instanceof BTDownloadItem torrent && torrent.getSize() > 0) {
      long downloaded = torrent.getSequentialDownloaded();
      if (100 * downloaded / torrent.getSize() > 30 || downloaded > 10 * 1024 * 1024) {
        return torrent.getFile();
      }
    }
    return null;
  }

  /**
   * The name of the item's file when it is not on disk (deleted from the phone, or never written),
   * so a tap can say why nothing opens; null when the file exists and is only not far enough along.
   */
  private static String missingFileName(TransferItem item) {
    File file = item.getFile();
    if (file == null) {
      return item.getName();
    }
    return file.exists() ? null : file.getName();
  }

  private static void open(Context context, File file) {
    if (UIUtils.isAudioFile(file.getAbsolutePath())) {
      MusicUtils.playFileFromUserItemClick(context, file);
    } else {
      UIUtils.openFile(context, file);
    }
  }
}
