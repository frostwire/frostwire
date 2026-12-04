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
import javax.swing.*;

/**
 * Paints the strip behind the tabs of a tabbed pane: just a one-pixel line along the bottom edge in
 * the general border color, in every state. Registered under {@code
 * TabbedPane:TabbedPaneTabArea[...].backgroundPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinTabbedPaneTabAreaBackgroundPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the tab area state to paint
   */
  public SkinTabbedPaneTabAreaBackgroundPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    switch (state) {
      case Disabled:
      case EnableMouseOver:
      case EnablePressed:
      case Enable:
        paintBorder(g, width, height);
        break;
    }
  }

  private void paintBorder(Graphics2D g, int width, int height) {
    g.setPaint(SkinColors.GENERAL_BORDER_COLOR);
    int y = height - 1;
    g.drawLine(0, y, width, y);
  }

  /** The tab area states with a registered painter. */
  public enum State {
    /** Nimbus state {@code [Disabled]}. */
    Disabled,
    /** Nimbus state {@code [Enabled+MouseOver]} (the name misspells Enabled). */
    EnableMouseOver,
    /** Nimbus state {@code [Enabled+Pressed]} (the name misspells Enabled). */
    EnablePressed,
    /** Nimbus state {@code [Enabled]} (the name misspells Enabled). */
    Enable
  }
}
