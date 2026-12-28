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

import com.frostwire.util.SafeText;
import com.limegroup.gnutella.gui.PlainText;
import java.awt.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Default cell renderer of the tables: strings are sanitized with {@code SafeText.sanitize} before
 * display, and each cell gets a 3-pixel empty border. Exceptions thrown by the superclass while
 * painting the border are swallowed.
 */
public class DefaultTableBevelledCellRenderer extends DefaultTableCellRenderer {
  /** Creates a renderer that shows text as it is, never as HTML. */
  public DefaultTableBevelledCellRenderer() {
    PlainText.only(this);
  }

  @Override
  public Component getTableCellRendererComponent(
      JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
    if (value instanceof String) {
      value = SafeText.sanitize((String) value);
    }
    return super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
  }

  @Override
  protected void paintBorder(Graphics g) {
    try {
      super.paintBorder(g);
    } catch (Throwable t) {
    }
    setBorder(new EmptyBorder(3, 3, 3, 3));
  }
}
