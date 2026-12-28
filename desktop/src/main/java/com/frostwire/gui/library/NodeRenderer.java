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

import com.frostwire.gui.theme.IconRepainter;
import com.limegroup.gnutella.gui.PlainText;
import java.awt.*;
import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.border.EmptyBorder;
import javax.swing.tree.DefaultTreeCellRenderer;

/**
 * Renders the entries of the Library's folder tree: the holder's icon and name, with room on the
 * left for the selected row's accent bar ({@link LibraryIconTree}) and the same padding on every
 * row, whatever kind of icon the entry has.
 *
 * @author gubatron
 * @author aldenml
 */
class NodeRenderer extends DefaultTreeCellRenderer {
  /** Left padding, clear of the selected row's accent bar. */
  static final int LEFT_PADDING = LibraryIconTree.ACCENT_BAR_WIDTH + 9;

  /** Space between an entry's icon and its name. */
  static final int ICON_TEXT_GAP = 8;

  /**
   * Shared by every row. Vertical padding is left to the tree's row height, so the text and icon
   * stay centered whatever the font size.
   */
  static final Border ENTRY_BORDER = new EmptyBorder(0, LEFT_PADDING, 0, 10);

  NodeRenderer() {
    super();
    PlainText.only(this);
    setIconTextGap(ICON_TEXT_GAP);
  }

  @Override
  public Component getTreeCellRendererComponent(
      JTree tree,
      Object value,
      boolean sel,
      boolean expanded,
      boolean leaf,
      int row,
      boolean hasFocus) {
    super.getTreeCellRendererComponent(tree, value, sel, expanded, leaf, row, hasFocus);
    // Set on every call: this component is reused for each row, and a border set only for some
    // entries used to stick to the others painted after them.
    setBorder(ENTRY_BORDER);
    if (value instanceof DirectoryHolderNode) {
      DirectoryHolderNode node = (DirectoryHolderNode) value;
      DirectoryHolder dh = node.getDirectoryHolder();
      setText(dh.getName());
      setToolTipText(dh.getDescription());
      Icon icon = dh.getIcon();
      if (icon instanceof ImageIcon) {
        // Filtered once per icon and cached by IconRepainter.
        setIcon(IconRepainter.brightenIfDarkTheme((ImageIcon) icon));
      }
    }
    return this;
  }
}
