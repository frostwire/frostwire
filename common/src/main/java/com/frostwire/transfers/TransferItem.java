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

package com.frostwire.transfers;

import java.io.File;

/**
 * One file of a multi-file transfer, typically a file inside a torrent.
 *
 * @author gubatron
 * @author aldenml
 */
public interface TransferItem {
  /** Returns the file's name, as given by the torrent. */
  String getName();

  /** Returns the name shown to the user for this file. */
  String getDisplayName();

  /**
   * Actual file in the file system to which the data is saved. Ideally it should be inside the save
   * path of the parent transfer.
   *
   * @return
   */
  File getFile();

  /** Returns the size of the file in bytes. */
  long getSize();

  /** Returns whether the user chose not to download this file. */
  boolean isSkipped();

  /** Returns the number of bytes of this file already downloaded. */
  long getDownloaded();

  /**
   * [0..100]
   *
   * @return
   */
  int getProgress();

  /** Returns whether all the bytes of this file are downloaded. */
  boolean isComplete();

  /**
   * Returns the download priority of the file as the integer value of libtorrent's priority; the
   * value of {@code Priority.IGNORE} when the file is skipped.
   */
  int getPriority();
}
