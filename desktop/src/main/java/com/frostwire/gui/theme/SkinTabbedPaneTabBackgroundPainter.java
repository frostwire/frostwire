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
import java.awt.geom.Path2D;
import javax.swing.*;

/**
 * Paints one tab of a tabbed pane. Selected states (any value ending in {@code Selected}) get the
 * light background with an open-bottomed border, so the tab merges with the content; every other
 * state gets a border-colored tab that is four pixels narrower than its region, with the same
 * border outline. Registered under {@code TabbedPane:TabbedPaneTab[...].backgroundPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinTabbedPaneTabBackgroundPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the tab state to paint
   */
  public SkinTabbedPaneTabBackgroundPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    switch (state) {
      case FocusedMouseOverSelected:
      case FocusedPressedSelected:
      case FocusedSelected:
      case MouseOverSelected:
      case PressedSelected:
      case Selected:
        paintSelectedTab(g, width, height);
        break;
      default:
        paintDefaultTab(g, width, height);
        break;
    }
  }

  private void paintSelectedTab(Graphics2D g, int width, int height) {
    if (testValid(0, 0, width, height)) {
      Shape s = shapeGenerator.createRectangle(0, 0, width, height);
      g.setPaint(SkinColors.LIGHT_BACKGROUND_COLOR);
      fillShapeNoAA(g, s);
      paintBorder(g, width, height);
    }
  }

  private void paintDefaultTab(Graphics2D g, int width, int height) {
    int w = width - 4;
    if (testValid(0, 0, w, height)) {
      Shape s = shapeGenerator.createRectangle(0, 0, w, height);
      g.setPaint(SkinColors.GENERAL_BORDER_COLOR);
      fillShapeNoAA(g, s);
      paintBorder(g, width, height);
    }
  }

  private void paintBorder(Graphics2D g, int width, int height) {
    Path2D path = new Path2D.Double(Path2D.WIND_EVEN_ODD);
    path.reset();
    int w = width - 4;
    int h = height - 1;
    path.moveTo(0, h);
    path.lineTo(0, 0);
    path.lineTo(w, 0);
    path.lineTo(w, h);
    path.lineTo(width, h);
    g.setPaint(SkinColors.GENERAL_BORDER_COLOR);
    drawShapeNoAA(g, path);
  }

  /** The tab states with a registered painter. */
  public enum State {
    /** Nimbus state {@code [Disabled+Selected]}: the selected tab of a disabled tabbed pane. */
    DisabledSelected,
    /** Nimbus state {@code [Disabled]}: an unselected tab of a disabled tabbed pane. */
    Disabled,
    /** Nimbus state {@code [Enabled+MouseOver]}: an unselected tab under the pointer. */
    EnabledMouseOver,
    /** Nimbus state {@code [Enabled+Pressed]}: an unselected tab being pressed. */
    EnabledPressed,
    /** Nimbus state {@code [Enabled]}: a resting unselected tab. */
    Enabled,
    /**
     * Nimbus state {@code [Focused+MouseOver+Selected]}: the focused selected tab under the
     * pointer.
     */
    FocusedMouseOverSelected,
    /** Nimbus state {@code [Focused+Pressed+Selected]}: the focused selected tab being pressed. */
    FocusedPressedSelected,
    /**
     * Nimbus state {@code [Focused+Selected]}: the selected tab while the tabbed pane has focus.
     */
    FocusedSelected,
    /** Nimbus state {@code [MouseOver+Selected]}: the selected tab under the pointer. */
    MouseOverSelected,
    /** Nimbus state {@code [Pressed+Selected]}: the selected tab being pressed. */
    PressedSelected,
    /** Nimbus state {@code [Selected]}: the selected tab. */
    Selected
  }
}
