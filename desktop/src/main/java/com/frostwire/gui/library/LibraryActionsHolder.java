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

package com.frostwire.gui.library;

import com.limegroup.gnutella.gui.tables.AbstractActionsHolder;
import com.limegroup.gnutella.gui.tables.DataLine;
import java.io.File;

/**
 * Data holder of the Actions cell of a Library table row, read by {@link LibraryActionsRenderer}
 * while painting. It says whether the row's file can be played; it can never be downloaded, since
 * Library files are already on disk.
 *
 * @author gubatron
 * @author aldenml
 */
public final class LibraryActionsHolder extends AbstractActionsHolder {
  /**
   * isPlayable() runs for every painted row on the EDT, so it never touches the disk: the data line
   * decides by file name first and confirms with its background file check.
   */
  private volatile boolean playable;

  LibraryActionsHolder(DataLine<?> dataLine, boolean playing, boolean playable) {
    super(dataLine, playing);
    this.playable = playable;
  }

  @Override
  public boolean isPlayable() {
    return playable;
  }

  void setPlayable(boolean playable) {
    this.playable = playable;
  }

  @Override
  public boolean isDownloadable() {
    return false;
  }

  @Override
  @SuppressWarnings("unchecked")
  public File getFile() {
    AbstractLibraryTableDataLine<File> dl = (AbstractLibraryTableDataLine<File>) getDataLine();
    if (dl == null) {
      return null;
    }
    return dl.getFile();
  }
}
