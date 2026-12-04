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
import javax.swing.border.Border;

/**
 * A rounded-rectangle border, 16-pixel corner arcs, drawn in a given color with a faint translucent
 * white line along the bottom edge that gives an etched look. Its insets are 4 pixels on every side
 * and it reports itself opaque. Used inside {@link SkinTitledBorder}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinEtchedBorder implements Border {
  private final Color color;
  private final Color bottomShadeColor;

  /**
   * Creates the border.
   *
   * @param color the outline color
   */
  public SkinEtchedBorder(Color color) {
    this.color = color;
    this.bottomShadeColor = new Color(255, 255, 255, 150);
  }

  /**
   * Paints the anti-aliased rounded outline and the bottom highlight line on a copy of the graphics
   * context, which is disposed afterwards.
   *
   * @param c the bordered component
   * @param g the graphics to paint on
   * @param x left of the border area
   * @param y top of the border area
   * @param width width of the border area
   * @param height height of the border area
   */
  public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
    Graphics2D g2d = (Graphics2D) g.create();
    // float strokeWidth =
    // SubstanceSizeUtils.getBorderStrokeWidth(SubstanceSizeUtils.getComponentFontSize(c));
    // g2d.setStroke(new BasicStroke(strokeWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
    g2d.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
    g2d.setColor(color);
    // g2d.drawRect(x, y, w - 1, h - 1);
    g2d.drawRoundRect(x, y, width - 1, height - 2, 16, 16);
    g2d.setColor(bottomShadeColor);
    g2d.drawLine(x + 7, height - 1, width - 7, height - 1);
    /*
    g2d.translate(x, y);

    //g2d.setColor(getShadowColor(c));

    // this is to prevent clipping of thick outer borders.
    int delta = (int) Math.floor(strokeWidth / 2.0);

    //g2d.draw(new Rectangle2D.Float(delta, delta, w - delta - 2 * strokeWidth, h - delta - 2 * strokeWidth));
    // g2d.drawRect(0, 0, w - 2, h - 2);

    g2d.setColor(color);
    g2d.draw(new Line2D.Float(strokeWidth, h - 3 * strokeWidth, strokeWidth, strokeWidth));
    // g2d.drawLine(1, h - 3, 1, 1);
    g2d.draw(new Line2D.Float(delta + strokeWidth, delta + strokeWidth, w - delta - 3 * strokeWidth, delta + strokeWidth));
    // g2d.drawLine(1, 1, w - 3, 1);

    g2d.draw(new Line2D.Float(delta, h - delta - strokeWidth, w - delta - strokeWidth, h - delta - strokeWidth));
    // g2d.drawLine(0, h - 1, w - 1, h - 1);
    g2d.draw(new Line2D.Float(w - delta - strokeWidth, h - delta - strokeWidth, w - delta - strokeWidth, delta));
    // g2d.drawLine(w - 1, h - 1, w - 1, 0);
    */
    g2d.dispose();
    // this is a fix for defect 248 - in order to paint the TitledBorder
    // text respecting the AA settings of the display, we have to
    // set rendering hints on the passed Graphics object.
    /// RenderingUtils.installDesktopHints((Graphics2D) g, c);
  }

  @Override
  public Insets getBorderInsets(Component c) {
    float borderStrokeWidth =
        2; // SubstanceSizeUtils.getBorderStrokeWidth(SubstanceSizeUtils.getComponentFontSize(c));
    int prefSize = (int) (Math.ceil(2.0 * borderStrokeWidth));
    return new Insets(prefSize, prefSize, prefSize, prefSize);
  }

  @Override
  public boolean isBorderOpaque() {
    return true;
  }
}
