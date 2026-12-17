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
 * Paints the Nimbus scroll arrows on the same surface as the track.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinScrollBarButtonPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the button state to paint
   */
  public SkinScrollBarButtonPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    g.setColor(
        switch (state) {
          case Disabled -> SkinColors.LIGHT_BACKGROUND_COLOR;
          case Enabled -> SkinColors.SCROLL_TRACK;
          case MouseOver -> SkinColors.TABLE_HEADER_HOVER;
          case Pressed -> SkinColors.TABLE_HEADER_PRESSED;
        });
    g.fillRect(0, 0, width, height);
    g.setColor(
        state == State.Disabled
            ? SkinColors.SCROLL_BUTTON_ARROW_DISABLED_COLOR
            : SkinColors.SCROLL_BUTTON_ARROW_ENABLED_COLOR);
    fillShapeNoAA(g, shapeGenerator.createArrowLeft((width - 6) / 2.0, (height - 8) / 2.0, 6, 8));
  }

  /** The scroll bar button states with a registered painter. */
  public enum State {
    /** The scroll bar cannot scroll any more in this direction, Nimbus state {@code [Disabled]}. */
    Disabled,
    /** The resting button, Nimbus state {@code [Enabled]}. */
    Enabled,
    /** The pointer is over the button, Nimbus state {@code [MouseOver]}. */
    MouseOver,
    /** The button is held down, Nimbus state {@code [Pressed]}. */
    Pressed
  }
}
