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
import javax.swing.JComponent;

/**
 * Paints a popup menu's background: a crisp light surface outlined by the theme's slate border
 * color. Registered under {@code PopupMenu[Enabled].backgroundPainter} and {@code
 * PopupMenu[Disabled].backgroundPainter}.
 */
public final class SkinPopupMenuBackgroundPainter extends AbstractSkinPainter {
  /**
   * Creates the painter.
   *
   * @param state ignored, enabled and disabled popups look the same
   */
  public SkinPopupMenuBackgroundPainter(State state) {}

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    paintBackground(g, width, height);
  }

  private void paintBackground(Graphics2D g, int width, int height) {
    int w = width - 1;
    int h = height - 1;
    if (testValid(0, 0, w, h)) {
      g.setColor(SkinColors.POPUP_MENU_BACKGROUND);
      g.fillRect(0, 0, width, height);
      g.setColor(SkinColors.POPUP_MENU_BORDER_COLOR);
      g.drawRect(0, 0, w, h);
    }
  }

  /** The Nimbus states this painter is registered for. */
  public enum State {
    /** Nimbus state {@code [Disabled]}. */
    Disabled,
    /** Nimbus state {@code [Enabled]}. */
    Enabled
  }
}
