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
 * Paints the draggable thumb of a scroll bar: a border-colored rectangle with a vertical gradient
 * inset by one pixel. Registered under {@code ScrollBar:ScrollBarThumb[...].backgroundPainter}.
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
    if (testValid(0, 0, width - 2, height - 2)) {
      Shape s1 = shapeGenerator.createRectangle(0, 0, width, height);
      g.setColor(SkinColors.SCROLL_THUMB_BORDER_COLOR);
      fillShapeNoAA(g, s1);
      Shape s2 = shapeGenerator.createRectangle(1, 1, width - 2, height - 1);
      g.setPaint(getScrollBarThumbPaint(s2));
      fillShapeNoAA(g, s2);
    }
  }

  private Paint getScrollBarThumbPaint(Shape s) {
    switch (state) {
      case Enabled:
        return createVerticalGradient(s, SkinColors.SCROLL_THUMB_ENABLED_COLORS);
      case MouseOver:
        return createVerticalGradient(s, SkinColors.SCROLL_THUMB_MOUSEOVER_COLORS);
      case Pressed:
        // gubatron: this one never happens
        return createVerticalGradient(s, SkinColors.SCROLL_THUMB_PRESSED_COLORS);
      default:
        throw new IllegalArgumentException("Not supported state");
    }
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
