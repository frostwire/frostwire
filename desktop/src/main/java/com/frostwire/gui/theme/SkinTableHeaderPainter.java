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
 * Paints Nimbus table headers with a flat surface and inset column dividers.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinTableHeaderPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the header cell state to paint
   */
  public SkinTableHeaderPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    g.setColor(
        switch (state) {
          case Enabled -> SkinColors.TABLE_HEADER_BACKGROUND;
          case MouseOver -> SkinColors.TABLE_HEADER_HOVER;
          case Pressed -> SkinColors.TABLE_HEADER_PRESSED;
        });
    g.fillRect(0, 0, width, height);
    g.setColor(SkinColors.TABLE_HEADER_BORDER_COLOR);
    g.fillRect(0, height - 1, width, 1);
    g.fillRect(width - 1, 5, 1, height - 10);
  }

  /** The table header states with a registered painter. */
  public enum State {
    /** A header cell at rest, painted with the table header background. */
    Enabled,
    /** A header cell under the pointer, painted with the hover color. */
    MouseOver,
    /** A header cell being clicked, painted with the pressed color. */
    Pressed
  }
}
