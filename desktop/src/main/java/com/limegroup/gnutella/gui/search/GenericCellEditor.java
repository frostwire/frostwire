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

package com.limegroup.gnutella.gui.search;

import java.awt.*;
import javax.swing.*;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

/**
 * Cell editor that shows exactly what its renderer shows, so the clickable components inside a
 * renderer, such as the action icons of a result row, receive mouse events while the cell is being
 * edited. It never produces a value.
 *
 * @author gubatron
 * @author aldenml
 */
public class GenericCellEditor extends AbstractCellEditor implements TableCellEditor {
  private final TableCellRenderer renderer;

  /**
   * Creates an editor that reuses {@code searchResultNameRenderer}, which must be a renderer
   * instance of its own and not one shared with non-editable cells.
   */
  public GenericCellEditor(TableCellRenderer searchResultNameRenderer) {
    renderer = searchResultNameRenderer;
  }

  /** Always returns {@code null}: the editor edits nothing. */
  public Object getCellEditorValue() {
    return null;
  }

  /** Returns the renderer's component for the cell, painted as focused. */
  public Component getTableCellEditorComponent(
      final JTable table, Object value, boolean isSelected, int row, int column) {
    return renderer.getTableCellRendererComponent(table, value, isSelected, true, row, column);
  }
}
