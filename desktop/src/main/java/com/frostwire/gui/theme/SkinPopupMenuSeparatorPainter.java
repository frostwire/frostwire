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
 * Paints a popup menu separator as a vertically centered, inset one-pixel horizontal rule in {@code
 * SkinColors.POPUP_MENU_BORDER_COLOR}. Registered under {@code
 * PopupMenuSeparator[Enabled].backgroundPainter}.
 */
public final class SkinPopupMenuSeparatorPainter extends AbstractSkinPainter {
  private static final int HORIZONTAL_INSET = 8;

  /**
   * Creates the painter.
   *
   * @param state ignored, there is a single look
   */
  public SkinPopupMenuSeparatorPainter(State state) {}

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    int y = height / 2;
    int inset = width > HORIZONTAL_INSET * 2 ? HORIZONTAL_INSET : 0;
    g.setColor(SkinColors.POPUP_MENU_BORDER_COLOR);
    g.drawLine(inset, y, Math.max(inset, width - inset - 1), y);
  }

  /** The Nimbus states this painter is registered for. */
  public enum State {
    /** Nimbus state {@code [Enabled]}, the only one a separator has. */
    Enabled
  }
}
