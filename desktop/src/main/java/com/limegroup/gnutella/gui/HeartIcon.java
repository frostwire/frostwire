/*
 *     Created by Angel Leon (@gubatron)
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

package com.limegroup.gnutella.gui;

import com.frostwire.gui.theme.ThemeMediator;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import javax.swing.AbstractButton;
import javax.swing.Icon;

/**
 * FrostWire's donation heart, the same 24-unit outline as Android's ic_donate_heart, drawn as a
 * shape so it stays sharp at any scale.
 *
 * @author gubatron
 */
public final class HeartIcon implements Icon {
  /** Pink-red of the heart on light themes. */
  static final Color LIGHT_THEME_COLOR = new Color(0xEF1651);

  /** Lighter pink of the heart on dark themes, and of the filled heart on colored bars. */
  static final Color DARK_THEME_COLOR = new Color(0xFF749B);

  private final int size;
  private final boolean filled;
  private final Path2D heart = new Path2D.Double();

  private HeartIcon(int size, boolean filled) {
    this.size = size;
    this.filled = filled;
    heart.moveTo(12, 21);
    heart.curveTo(10.5, 20, 2, 14.25, 2, 8.5);
    heart.curveTo(2, 3.2, 8.5, 1.4, 12, 6);
    heart.curveTo(15.5, 1.4, 22, 3.2, 22, 8.5);
    heart.curveTo(22, 14.25, 13.5, 20, 12, 21);
    heart.closePath();
  }

  /**
   * An outlined heart in the theme's color that fills while its button is hovered, pressed or
   * focused, as on the status bar.
   *
   * @param size the width and height in pixels
   * @return the icon
   */
  public static HeartIcon outline(int size) {
    return new HeartIcon(size, false);
  }

  /**
   * A filled pink heart with a white edge, readable on a saturated background such as the welcome
   * screen's link bar.
   *
   * @param size the width and height in pixels
   * @return the icon
   */
  public static HeartIcon filled(int size) {
    return new HeartIcon(size, true);
  }

  @Override
  public int getIconWidth() {
    return size;
  }

  @Override
  public int getIconHeight() {
    return size;
  }

  @Override
  public void paintIcon(Component c, Graphics g, int x, int y) {
    Graphics2D graphics = (Graphics2D) g.create();
    try {
      graphics.translate(x, y);
      graphics.scale(size / 24.0, size / 24.0);
      graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      graphics.setStroke(new BasicStroke(1.9f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      if (filled) {
        graphics.setColor(DARK_THEME_COLOR);
        graphics.fill(heart);
        graphics.setColor(Color.WHITE);
        graphics.draw(heart);
        return;
      }
      graphics.setColor(ThemeMediator.isDarkLafThemeOn() ? DARK_THEME_COLOR : LIGHT_THEME_COLOR);
      if (c instanceof AbstractButton button
          && (button.getModel().isRollover()
              || button.getModel().isPressed()
              || button.hasFocus())) {
        graphics.fill(heart);
      }
      graphics.draw(heart);
    } finally {
      graphics.dispose();
    }
  }
}
