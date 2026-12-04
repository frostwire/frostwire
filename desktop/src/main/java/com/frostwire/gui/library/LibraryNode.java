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

import javax.swing.tree.DefaultMutableTreeNode;

/**
 * Base class of the nodes of the Library's folder tree: either a plain text heading ({@link
 * TextNode}) or a folder-like entry backed by a {@link DirectoryHolder} ({@link
 * DirectoryHolderNode}).
 */
public abstract class LibraryNode extends DefaultMutableTreeNode {

  LibraryNode(Object userObject) {
    super(userObject);
  }
}
