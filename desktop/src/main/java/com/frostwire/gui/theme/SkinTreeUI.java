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

package com.frostwire.gui.theme;

import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthTreeUI;
import javax.swing.tree.TreePath;

/**
 * Synth delegate for trees ({@code TreeUI} key). It paints every row with a full-width striped
 * background (selected-row color, alternate-row color, or white) from its own cell renderer pane,
 * and selects the row nearest the pointer on mouse press, so clicking blank space beside a node
 * selects it.
 *
 * @author gubatron
 * @author aldenml
 */
@SuppressWarnings("unused")
public final class SkinTreeUI extends SynthTreeUI {
  /** Client property for navigation trees with a single background and accented selection. */
  public static final String NAVIGATION_TREE = "FrostWire.navigationTree";

  private SkinMouseListener mouseListener;

  /**
   * Creates the UI delegate for a tree. Not called directly: {@code UIManager} (through {@code
   * UIDefaults.getUI}) looks this method up reflectively when a component's {@code updateUI()}
   * runs, using the class name that {@link ThemeMediator} registers under the {@code TreeUI} key.
   * Fails with a UI-threading violation exception unless called on the EDT, see {@code
   * ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinTreeUI();
  }

  @Override
  protected CellRendererPane createCellRendererPane() {
    return new SkinCellRendererPane();
  }

  @Override
  protected MouseListener createMouseListener() {
    if (mouseListener == null) {
      mouseListener = new SkinMouseListener(super.createMouseListener());
    }
    return mouseListener;
  }

  private void paintRowBackground(Graphics g, int x, int y, int w, int h) {
    try {
      TreePath path = getClosestPathForLocation(tree, 0, y);
      int row = treeState.getRowForPath(path);
      boolean selected = tree.isRowSelected(row);
      if (Boolean.TRUE.equals(tree.getClientProperty(NAVIGATION_TREE))) {
        g.setColor(selected ? SkinColors.TABLE_HEADER_HOVER : tree.getBackground());
      } else if (selected) {
        g.setColor(SkinColors.TABLE_SELECTED_BACKGROUND_ROW_COLOR);
      } else if (row % 2 == 1) {
        g.setColor(SkinColors.TABLE_ALTERNATE_ROW_COLOR);
      } else if (row % 2 == 0) {
        g.setColor(Color.WHITE);
      }
      g.fillRect(0, y, tree.getWidth(), h);
    } catch (Throwable e) {
      // just eat, not critical
    }
  }

  private final class SkinCellRendererPane extends CellRendererPane {
    // the following code is copied from the parent method
    @Override
    public void paintComponent(
        Graphics g, Component c, Container p, int x, int y, int w, int h, boolean shouldValidate) {
      if (c == null) {
        if (p != null) {
          Color oldColor = g.getColor();
          g.setColor(p.getBackground());
          g.fillRect(x, y, w, h);
          g.setColor(oldColor);
        }
        return;
      }
      if (c.getParent() != this) {
        this.add(c);
      }
      c.setBounds(x, y, w, h);
      if (shouldValidate) {
        c.validate();
      }
      boolean wasDoubleBuffered = false;
      if ((c instanceof JComponent) && c.isDoubleBuffered()) {
        wasDoubleBuffered = true;
        ((JComponent) c).setDoubleBuffered(false);
      }
      paintRowBackground(g, x, y, w, h);
      Graphics cg = g.create(x, y, w, h);
      try {
        c.paint(cg);
      } finally {
        cg.dispose();
      }
      if (wasDoubleBuffered && (c instanceof JComponent)) {
        ((JComponent) c).setDoubleBuffered(true);
      }
      c.setBounds(-w, -h, 0, 0);
    }
  }

  private final class SkinMouseListener implements MouseListener {
    private final MouseListener delegate;

    public SkinMouseListener(MouseListener delegate) {
      this.delegate = delegate;
    }

    @Override
    public void mouseClicked(MouseEvent e) {
      delegate.mouseClicked(e);
    }

    @Override
    public void mousePressed(MouseEvent e) {
      TreePath path = getClosestPathForLocation(tree, e.getX(), e.getY());
      if (path != null) {
        tree.setSelectionPath(path);
      }
      delegate.mousePressed(e);
    }

    @Override
    public void mouseReleased(MouseEvent e) {
      delegate.mouseReleased(e);
    }

    @Override
    public void mouseEntered(MouseEvent e) {
      delegate.mouseEntered(e);
    }

    @Override
    public void mouseExited(MouseEvent e) {
      delegate.mouseExited(e);
    }
  }
}
