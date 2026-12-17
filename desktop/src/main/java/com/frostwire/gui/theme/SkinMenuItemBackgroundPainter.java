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

package com.frostwire.gui.theme;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import javax.swing.JComponent;

/**
 * Paints the highlight of a hovered menu item: a rounded inset pill filled with the theme's hover
 * tint. Registered for hovered {@code MenuItem}, {@code CheckBoxMenuItem} and {@code
 * RadioButtonMenuItem} states and the selected {@code Menu} state in Nimbus, together with dark
 * text colors so the label stays readable on the light pill. Painting allocates nothing: it draws
 * on the graphics copy that {@code AbstractRegionPainter.paint} already made.
 */
public final class SkinMenuItemBackgroundPainter extends AbstractSkinPainter {
  private static final int HORIZONTAL_INSET = 4;
  private static final int VERTICAL_INSET = 1;
  private static final int CORNER_ARC = 6;

  /**
   * Creates the painter.
   *
   * @param state ignored, the highlight is the same for every state
   */
  public SkinMenuItemBackgroundPainter(State state) {}

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    paintBackground(g, width, height);
  }

  private void paintBackground(Graphics2D g, int width, int height) {
    int insetX = width > HORIZONTAL_INSET * 2 ? HORIZONTAL_INSET : 1;
    int insetY = height > VERTICAL_INSET * 2 ? VERTICAL_INSET : 0;
    int w = width - insetX * 2;
    int h = height - insetY * 2;
    if (testValid(insetX, insetY, w, h)) {
      // g is already a private copy made by AbstractRegionPainter.paint, nothing to restore.
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(SkinColors.MENU_ITEM_HOVER_BACKGROUND);
      g.fillRoundRect(insetX, insetY, w, h, CORNER_ARC, CORNER_ARC);
    }
  }

  /** The Nimbus states this painter is registered for. */
  public enum State {
    /** The pointer is over the item, Nimbus state {@code [MouseOver]}. */
    MouseOver
  }
}
