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
 * Paints the track a scroll bar thumb slides in: a vertical gradient outlined with the track border
 * color. Registered under {@code ScrollBar:ScrollBarTrack[...].backgroundPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinScrollBarTrackPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the track state to paint
   */
  public SkinScrollBarTrackPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    if (testValid(0, 0, width, height)) {
      Shape s = shapeGenerator.createRectangle(0, 0, width, height);
      g.setPaint(getScrollBarTrackPaint(s));
      fillShapeNoAA(g, s);
      g.setColor(SkinColors.SCROLL_TRACK_BORDER_COLOR);
      drawShapeNoAA(g, s);
    }
  }

  private Paint getScrollBarTrackPaint(Shape s) {
    switch (state) {
      case Disabled:
        return createVerticalGradient(s, SkinColors.SCROLL_TRACK_DISABLED_COLORS);
      case Enabled:
        return createVerticalGradient(s, SkinColors.SCROLL_TRACK_ENABLED_COLORS);
      default:
        throw new IllegalArgumentException("Not supported state");
    }
  }

  /** The scroll bar track states with a registered painter. */
  public enum State {
    /** The scroll bar has nothing to scroll, Nimbus state {@code [Disabled]}. */
    Disabled,
    /** The scroll bar is active, Nimbus state {@code [Enabled]}. */
    Enabled
  }
}
