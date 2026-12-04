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

package com.frostwire.platform;

import java.io.File;

/**
 * The well-known folders of the application, which differ per operating system. Use the shortcuts
 * in {@link Platforms} instead of calling this directly.
 *
 * @author gubatron
 * @author aldenml
 */
public interface SystemPaths {
  /** Returns the folder where finished downloads are saved (Downloads/FrostWire on Android). */
  File data();

  /**
   * Returns the folder where {@code .torrent} files are stored (the Torrents folder inside the data
   * folder on Android).
   */
  File torrents();

  /** Returns the folder for partial downloads and other temporary files. */
  File temp();

  /** Returns the folder holding libtorrent's own state and files (a private folder on Android). */
  File libtorrent();
}
