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
 * Insets only the painted thumb so the full drag target stays available.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinScrollBarThumbPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the thumb state to paint
   */
  public SkinScrollBarThumbPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    if (width <= 4 || height <= 4) return;
    g.setColor(
        switch (state) {
          case Enabled -> SkinColors.SCROLL_THUMB;
          case MouseOver -> SkinColors.SCROLL_THUMB_HOVER;
          case Pressed -> SkinColors.BLUE_ACCENT;
        });
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g.fillRoundRect(2, 2, width - 4, height - 4, 12, 12);
  }

  /** The scroll bar thumb states with a registered painter. */
  public enum State {
    /** The resting thumb. */
    Enabled,
    /** The pointer is over the thumb. */
    MouseOver,
    /** The thumb is being dragged. A code comment notes this look never actually occurs. */
    Pressed
  }
}
