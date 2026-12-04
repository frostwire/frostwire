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

package com.limegroup.gnutella.gui.tables;

import java.io.File;

/**
 * Table cell value for a row whose cell shows play, download and share buttons. It pairs the row's
 * {@link DataLine} with the "currently playing" flag so an {@link AbstractActionsRenderer} can
 * decide which buttons to show. Subclasses say whether the row can be played or downloaded and
 * which local file it stands for.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class AbstractActionsHolder {
  private final DataLine<?> dataLine;
  private boolean playing;

  /**
   * Creates a holder.
   *
   * @param dataLine the row this cell belongs to; returned as is by {@link #getDataLine()}
   * @param playing true if the row's media is already being played
   */
  public AbstractActionsHolder(DataLine<?> dataLine, boolean playing) {
    this.playing = playing;
    this.dataLine = dataLine;
  }

  /**
   * Returns whether the row's media is playing; the renderer ignores clicks on Play while this is
   * true.
   */
  public boolean isPlaying() {
    return playing;
  }

  /**
   * Records whether the row's media is playing. The renderer reads it when it paints and when Play
   * is clicked.
   *
   * @param playing true while the row's media is playing
   */
  public void setPlaying(boolean playing) {
    this.playing = playing;
  }

  /** Returns the table row this cell belongs to. */
  public DataLine<?> getDataLine() {
    return dataLine;
  }

  /** Returns whether the Play/Preview button is shown for this row. */
  public abstract boolean isPlayable();

  /** Returns whether the Download button is shown and clickable for this row. */
  public abstract boolean isDownloadable();

  /**
   * Returns the local file this row stands for, used by the share button to build a torrent from
   * it.
   *
   * @return the file
   */
  public abstract File getFile();
}
