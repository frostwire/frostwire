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

import java.io.File;
import java.io.FileFilter;
import javax.swing.*;

/** Interface for the directory data model behind a node in the library tree. */
public interface DirectoryHolder extends FileFilter {
  /**
   * Returns the label of the node in the Library's folder tree.
   *
   * @return Returns the name of the directory.
   */
  String getName();

  /**
   * Returns the text of the node's tooltip, normally the folder's path or a short explanation of
   * what the node lists.
   *
   * @return Returns an additional description which is displayed as a tooltip.
   */
  String getDescription();

  /**
   * Returns the real folder behind this node, or null when the node lists files from several places
   * (the media-type nodes, which are filled from a scan).
   *
   * @return Returns the physical directory behind this virtual directory holder.
   */
  File getDirectory();

  /**
   * Returns the files to show in the table when this node is selected. Implementations may read the
   * disk, so call it off the EDT; the abstract implementation returns an empty array when called on
   * the EDT.
   *
   * @return Returns the files that should be displayed when this directory holder is selected.
   */
  File[] getFiles();

  /**
   * Returns the number of files this node holds, 0 when it cannot say cheaply.
   *
   * @return Returns the number of files that this directory holder contains.
   */
  int size();

  /**
   * Returns the icon of the node in the tree, or null for the default folder icon.
   *
   * @return Returns a display item for the folder.
   */
  Icon getIcon();
}
