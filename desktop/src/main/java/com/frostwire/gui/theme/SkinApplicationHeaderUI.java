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
import java.awt.geom.Point2D;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicPanelUI;

/**
 * Panel delegate for the application header ({@code ApplicationHeaderUI} key, registered in {@code
 * ThemeMediator}'s static initializer and for Synth look and feels). Its {@code update} fills the
 * component with a top-to-bottom linear gradient, the dark-mode colors when the dark theme is on,
 * with anti-aliasing off for speed.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinApplicationHeaderUI extends BasicPanelUI {
  /**
   * Creates the UI delegate for a application header panel. Not called directly: {@code UIManager}
   * (through {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * ApplicationHeaderUI} key. Fails with a UI-threading violation exception unless called on the
   * EDT, see {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinApplicationHeaderUI();
  }

  @Override
  public void update(Graphics g, JComponent c) {
    Point2D start = new Point2D.Float(0, 0);
    Point2D end = new Point2D.Float(0, c.getHeight());
    float[] dist = {0.0f, 1.0f};
    Color[] colors = SkinColors.APPLICATION_HEADER_GRADIENT_COLORS;

    if (ThemeMediator.isDarkLafThemeOn()) {
      // dark mode gradient
      colors =
          new Color[] {
            SkinColors.APPLICATION_HEADER_DARK_MODE_GRADIENT_COLOR_TOP,
            SkinColors.APPLICATION_HEADER_DARK_MODE_GRADIENT_COLOR_BOTTOM
          };
    }

    LinearGradientPaint paint = new LinearGradientPaint(start, end, dist, colors);
    Graphics2D graphics = (Graphics2D) g.create();
    // optimization - do not call fillRect on graphics
    // with anti-alias turned on
    graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
    graphics.setPaint(paint);
    graphics.fillRect(0, 0, c.getWidth(), c.getHeight());
    graphics.dispose();
    super.paint(g, c);
  }
}
