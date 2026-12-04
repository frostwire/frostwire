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

package com.frostwire.bittorrent;

import java.io.File;
import java.util.Set;

/**
 * Callbacks of a single {@link BTDownload}, registered with {@link
 * BTDownload#setListener(BTDownloadListener)}. They are invoked from libtorrent alert handling, not
 * from a UI thread, so implementations that touch a UI must hand the work over to it.
 *
 * @author gubatron
 * @author aldenml
 */
public interface BTDownloadListener {
  /**
   * The torrent finished downloading all the data the user selected.
   *
   * @param dl the download that finished
   */
  void finished(BTDownload dl);

  /**
   * The torrent was removed from the session.
   *
   * @param dl the removed download
   * @param incompleteFiles the partially downloaded files that were on disk when the removal was
   *     requested, so the listener can delete them if the user asked to discard the data
   */
  void removed(BTDownload dl, Set<File> incompleteFiles);

  /** A torrent changed libtorrent state (checking, downloading, seeding, or paused). */
  default void stateChanged(BTDownload dl) {}
}
