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

import com.frostwire.util.Logger;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.table.TableCellEditor;

/**
 * Cell editor that turns the icon part of an {@code ActionIconAndNameHolder} cell into a button. It
 * renders the cell as usual and, when the left mouse button is released inside the action region,
 * runs the holder's {@code ActionListener}. A double click outside the region is forwarded to the
 * table as a click, and a right click is re-posted to the table as a popup trigger so the table's
 * popup menu still opens. Errors thrown by the action are logged, not propagated.
 *
 * @author gubatron
 * @author aldenml
 */
public class ActionIconAndNameEditor extends AbstractCellEditor implements TableCellEditor {
  private static final Logger LOG = Logger.getLogger(ActionIconAndNameEditor.class);
  private final Rectangle actionRegion;
  private ActionListener action;

  private ActionIconAndNameEditor(Rectangle actionRegion) {
    this.actionRegion = actionRegion;
  }

  private ActionIconAndNameEditor() {
    this(null);
  }

  /** Returns null: the editor never changes the cell's value. */
  public Object getCellEditorValue() {
    return null;
  }

  /**
   * Returns the renderer component for the cell with a mouse listener attached and remembers the
   * holder's action.
   *
   * @param table the table being edited
   * @param value the cell value, which must be an {@code ActionIconAndNameHolder}
   * @param isSelected whether the row is selected
   * @param row the view row index
   * @param column the view column index
   * @throws ClassCastException if {@code value} is not an {@code ActionIconAndNameHolder}
   */
  public Component getTableCellEditorComponent(
      final JTable table, Object value, boolean isSelected, int row, int column) {
    ActionIconAndNameHolder in = (ActionIconAndNameHolder) value;
    action = in.getAction();
    final Component component =
        new ActionIconAndNameRenderer()
            .getTableCellRendererComponent(table, value, isSelected, true, row, column);
    component.addMouseListener(
        new MouseAdapter() {
          @Override
          public void mouseReleased(MouseEvent e) {
            if (e.getButton() == MouseEvent.BUTTON1) {
              if (actionRegion == null) {
                component_mousePressed(e);
              } else {
                if (actionRegion.contains(e.getPoint())) {
                  component_mousePressed(e);
                } else {
                  if (e.getClickCount() >= 2) {
                    Toolkit.getDefaultToolkit()
                        .getSystemEventQueue()
                        .postEvent(
                            new MouseEvent(
                                table,
                                MouseEvent.MOUSE_CLICKED,
                                e.getWhen(),
                                e.getModifiersEx(),
                                component.getX() + e.getX(),
                                component.getY() + e.getY(),
                                e.getClickCount(),
                                false));
                  }
                }
              }
            } else if (e.getButton() == MouseEvent.BUTTON3) {
              Toolkit.getDefaultToolkit()
                  .getSystemEventQueue()
                  .postEvent(
                      new MouseEvent(
                          table,
                          e.getID(),
                          e.getWhen(),
                          e.getModifiersEx(),
                          component.getX() + e.getX(),
                          component.getY() + e.getY(),
                          e.getClickCount(),
                          true));
            }
          }
        });
    return component;
  }

  private void component_mousePressed(MouseEvent e) {
    if (action != null) {
      try {
        action.actionPerformed(new ActionEvent(e.getSource(), e.getID(), ""));
      } catch (Throwable e1) {
        LOG.error("Error performing action", e1);
      }
    }
  }
}
