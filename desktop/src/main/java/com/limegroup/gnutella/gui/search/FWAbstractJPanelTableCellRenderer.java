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

import com.frostwire.gui.theme.SkinTableUI;
import com.limegroup.gnutella.gui.tables.AbstractTableMediator;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import javax.swing.*;
import javax.swing.plaf.TableUI;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;

/**
 * Checklist for Editable/Interactive cell renderers (which will need a corresponding {@link
 * AbstractCellEditor} implementation)
 *
 * <p>If you are writing a renderer for a cell editor, remember to: 1. Make sure the Model for your
 * table <code>isCellEditable()</code> method returns true for that column. 2. Make sure to add the
 * proper default cell editors on your mediator's setDefaultEditors class (on that particular
 * column). 3. Make sure to add the proper default cell renderer on {@link AbstractTableMediator}
 * <code>setDefaultRenderers()</code> 4. Avoid using FlowLayout as it will wrap if your component
 * won't fit into the column. 5. If your renderer is an editor, make sure to invoke `cancelEdit()`
 * before performing any updates on your inner components, otherwise you may get blank cells.
 *
 * @author gubatron
 */
public abstract class FWAbstractJPanelTableCellRenderer extends JPanel
    implements TableCellRenderer {
  private JTable table;
  private boolean isSelected;

  /**
   * Installs the cancel-on-move listener once. It used to be added from
   * getTableCellRendererComponent(), guarded by getMouseListeners() while adding a motion listener,
   * so every rendered cell added another listener and the chain grew without bound.
   */
  protected FWAbstractJPanelTableCellRenderer() {
    addMouseMotionListener(
        new MouseAdapter() {
          @Override
          public void mouseMoved(MouseEvent e) {
            cancelEdit();
          }
        });
  }

  @Override
  public Component getTableCellRendererComponent(
      final JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
    this.table = table;
    this.isSelected = isSelected;
    updateUIData(value, table, row, column);
    setOpaque(true);
    setEnabled(table.isEnabled());
    updateRowBackgroundColor(isSelected, row);
    return this;
  }

  private void updateRowBackgroundColor(boolean isSelected, int row) {
    if (isSelected) {
      /* Ask the JTable – it already knows the correct colors for the
      current Look‑and‑Feel (FlatLaf, Nimbus, etc.)                  */
      setBackground(table.getSelectionBackground());
      setForeground(table.getSelectionForeground());
    } else {
      //            /* Alternate rows: try UIManager key first, fall back to table bg */
      //            Color alt = UIManager.getColor("Table.alternateRowColor");
      //            if (alt == null) {
      //                alt = table.getBackground().darker();
      //            }
      //            setBackground((row & 1) == 1 ? alt : table.getBackground());
      setBackground(table.getBackground());
      setForeground(table.getForeground());
    }
  }

  /**
   * Cancels the edit in progress on the table this renderer last painted for, if any. Called when
   * the mouse moves over the renderer and before refreshing it, so a cell editor sharing the same
   * look does not leave blank cells.
   */
  protected void cancelEdit() {
    if (table != null && table.isEditing()) {
      TableCellEditor editor = table.getCellEditor();
      editor.cancelCellEditing();
    }
  }

  /**
   * Refreshes the child components for the cell about to be painted. Called from {@code
   * getTableCellRendererComponent} on every paint of every cell, on the EDT, so it must be cheap.
   *
   * @param dataHolder the cell value, the holder object the column's model returns; may be {@code
   *     null}
   * @param table the table being painted
   * @param row the row index in view coordinates
   * @param column the column index in view coordinates
   */
  protected abstract void updateUIData(Object dataHolder, JTable table, int row, int column);

  /**
   * Returns whether the mouse pointer is currently over {@code row}. Only tables whose UI is a
   * {@code SkinTableUI} track the pointer; for any other table this is always {@code false}.
   */
  protected boolean mouseIsOverRow(JTable table, int row) {
    boolean mouseOver = false;
    try {
      TableUI ui = table.getUI();
      if (ui instanceof SkinTableUI) {
        mouseOver = ((SkinTableUI) ui).getRowAtMouse() == row;
      }
    } catch (Throwable e) {
      // e.printStackTrace();
    }
    return mouseOver;
  }

  /**
   * Gives {@code c} the table's font size, keeping the component's own font family and style. Does
   * nothing if the sizes already match.
   */
  protected void syncFontSize(JTable table, JComponent c) {
    Font tableFont = table.getFont();
    if (tableFont != null && !tableFont.equals(c.getFont())) {
      Font syncedFont = c.getFont().deriveFont((float) table.getFont().getSize());
      c.setFont(syncedFont);
    }
  }

  /**
   * Lays out the children without the rest of {@link Container#validate()}.
   *
   * <p>{@code CellRendererPane} validates this renderer for every painted cell, and {@code
   * updateUIData} usually invalidates it. {@code Container.validate()} then ends with {@code
   * updateCursorImmediately()}, which on macOS is a synchronous round-trip to the AppKit thread
   * ({@code CCursorManager.nativeGetCursorPosition}) and stalled the EDT while painting. A renderer
   * only needs its layout; it never owns the cursor.
   */
  @Override
  public void validate() {
    synchronized (getTreeLock()) {
      if (!isValid()) {
        validateTree();
      }
    }
  }

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void revalidate() {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void repaint(long tm, int x, int y, int width, int height) {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void repaint(Rectangle r) {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   *
   * @since 1.5
   */
  public void repaint() {}

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  protected void firePropertyChange(String propertyName, Object oldValue, Object newValue) {
    // Strings get interned...
    if (propertyName == "text"
        || propertyName == "labelFor"
        || propertyName == "displayedMnemonic"
        || ((propertyName == "font" || propertyName == "foreground")
            && oldValue != newValue
            && getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey) != null)) {
      super.firePropertyChange(propertyName, oldValue, newValue);
    }
  }

  /**
   * Overridden for performance reasons. See the <a href="#override">Implementation Note</a> for
   * more information.
   */
  public void firePropertyChange(String propertyName, boolean oldValue, boolean newValue) {}

  @Override
  public String getToolTipText(MouseEvent event) {
    /*
     * This is a Java Swing lesson on how to obtain the coordinates of the current cell
     * as you hover with the mouse on a JTable.
     *
     * You cannot use the renderer component, since it seems that once the table is done
     * stamping the cells with it, the instance of the renderer is not the one under the mouse
     * as it will always yield negative coordinates, for example, our debugger showed that this
     * renderer's coordinates were always (-95,-25)...
     *
     * What we did in this case, to show labels for the specific components inside the renderer
     * was to get the mouse coordinates, and translate its coordinates to the coordinates of the
     * current Cell Rectangle.
     *
     * One interesting gotcha in the process is that you cannot alter the event coordinates and then
     * try to use event.getPoint() since event.getPoint() will always give you a new instance of Point
     * so we keep a copy of that Point and then translate that point.
     *
     * tags: java, swing, table, get current cell coordinates, get table cell coordinates under mouse
     */
    try {
      Component[] components = this.getComponents();
      Point p = event.getPoint();
      int row = table.rowAtPoint(p);
      int col = table.columnAtPoint(p);
      Rectangle currentCell = table.getCellRect(row, col, false);
      p.translate(-currentCell.x, -currentCell.y);
      for (Component c : components) {
        JComponent jc = (JComponent) c;
        if (jc.isVisible() && jc.getBounds().contains(p)) {
          return jc.getToolTipText(event);
        }
      }
    } catch (Throwable t) {
      // don't risk painting the table over a tooltip
    }
    return super.getToolTipText(event);
  }
}
