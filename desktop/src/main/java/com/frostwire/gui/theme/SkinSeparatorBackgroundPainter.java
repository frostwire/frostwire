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
 * Fills a whole separator region with one flat color. Used for the application header's vertical
 * separator, installed per component through the {@code Nimbus.Overrides} client property in {@code
 * ThemeMediator.createAppHeaderSeparator()}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinSeparatorBackgroundPainter extends AbstractSkinPainter {
  private final Color color;

  /**
   * Creates the painter.
   *
   * @param state ignored, there is a single look
   * @param color the fill color of the separator
   */
  public SkinSeparatorBackgroundPainter(State state, Color color) {
    this.color = color;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    paintBackground(g, width, height);
  }

  private void paintBackground(Graphics2D g, int width, int height) {
    if (testValid(0, 0, width, height)) {
      Shape s = shapeGenerator.createRectangle(0, 0, width, height);
      g.setPaint(color);
      fillShapeNoAA(g, s);
    }
  }

  /** The Nimbus states this painter is registered for. */
  public enum State {
    /** Nimbus state {@code [Enabled]}, the only one used. */
    Enabled
  }
}
