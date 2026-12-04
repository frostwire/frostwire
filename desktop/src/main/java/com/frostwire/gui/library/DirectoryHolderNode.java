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

/**
 * A node of the Library's folder tree whose user object is the node's name and that keeps the
 * {@link DirectoryHolder} that supplies its files.
 */
public class DirectoryHolderNode extends LibraryNode {
  private final DirectoryHolder directoryHolder;

  /**
   * Creates the node, labeled with the holder's name at the time of creation.
   *
   * @param directoryHolder the holder that supplies the node's files; must not be null
   */
  public DirectoryHolderNode(DirectoryHolder directoryHolder) {
    super(directoryHolder.getName());
    this.directoryHolder = directoryHolder;
  }

  /** Returns the holder that supplies the files shown when this node is selected. */
  public DirectoryHolder getDirectoryHolder() {
    return directoryHolder;
  }
}
