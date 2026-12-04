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
import com.frostwire.bittorrent.BTEngine;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.jlibtorrent.swig.info_hash_t;
import java.io.File;

/**
 * Menu action that copies a torrent's magnet URI, or its info hash, to the clipboard. The value is
 * computed lazily when the action is clicked by loading the {@code .torrent} file from a plain file
 * path, so it does not work for files reached through the Storage Access Framework.
 *
 * @author gubatron
 * @author aldenml
 * @author marcelinkaaa
 */
public final class CopyMagnetMenuAction extends CopyToClipboardMenuAction {

  private final String filePath;
  private final boolean magnet;

  /**
   * Context context, int drawable, Creates the action.
   *
   * @param context context used for the menu entry
   * @param drawable icon resource id
   * @param actionNameId string resource id of the menu label
   * @param messageId string resource id of the message toast shown after copying
   * @param filePath path of the {@code .torrent} file; null makes the copied text empty
   * @param magnet true to copy a magnet URI (with the engine's peer hints appended), false to copy
   *     only the info hash: v2 if the torrent has one, else v1
   */
  public CopyMagnetMenuAction(
      Context context,
      int drawable,
      int actionNameId,
      int messageId,
      String filePath,
      boolean magnet) {
    super(context, drawable, actionNameId, messageId, null);
    this.filePath = filePath;
    this.magnet = magnet;
  }

  /**
   * Context context, int drawable, int actionNameId, int messageId, String filePath) { Creates an
   * action that copies the magnet URI of the torrent at {@code filePath}; see the six-argument
   * constructor for the parameters.
   *
   * @param context context used for the menu entry
   * @param drawable icon resource id
   * @param actionNameId string resource id of the menu label
   * @param messageId string resource id of the toast shown after copying
   * @param filePath path of the {@code .torrent} file
   */
  public CopyMagnetMenuAction(
      Context context, int drawable, int actionNameId, int messageId, String filePath) {
    this(context, drawable, actionNameId, messageId, filePath, true);
  }

  @Override
  protected Object getData() {
    return readInfoFromTorrent(filePath, magnet);
  }

  // TODO: this will not work with SAF files
  private static String readInfoFromTorrent(String torrent, boolean magnet) {
    if (torrent == null) {
      return "";
    }

    String result = "";

    try {
      TorrentInfo ti = new TorrentInfo(new File(torrent));

      if (magnet) {
        result = ti.makeMagnetUri() + BTEngine.getInstance().magnetPeers();
      } else {
        info_hash_t infoHashT = ti.infoHashType();
        if (infoHashT.has_v2()) {
          result = ti.infoHashV2().toString();
        } else if (infoHashT.has_v1()) {
          result = ti.infoHashV1().toString();
        }
      }
    } catch (Throwable e) {
      // not using log, since this method should be moved to a better place
      // with it's LOG
      e.printStackTrace();
    }

    return result;
  }
}
