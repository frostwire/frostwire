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
 * A {@code java.io.FileFilter} that also receives each file visited by {@link FileSystem#walk(File,
 * FileFilter)}: {@code accept} decides which entries of a directory are considered and {@code file}
 * is the visitor callback.
 *
 * @author gubatron
 * @author aldenml
 */
public interface FileFilter extends java.io.FileFilter {
  /**
   * Tells whether a directory entry is selected, as in {@code java.io.FileFilter}.
   *
   * @param file the entry being tested
   * @return true to select it
   */
  boolean accept(File file);

  /**
   * Called by a walk once for each selected entry.
   *
   * @param file the selected file or directory
   */
  void file(File file);
}
