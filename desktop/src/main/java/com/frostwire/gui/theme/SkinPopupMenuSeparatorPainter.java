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
 * Paints a popup menu separator as a one-pixel horizontal line across the top of its region, in
 * {@code ThemeMediator.LIGHT_BORDER_COLOR}. Registered under {@code
 * PopupMenuSeparator[Enabled].backgroundPainter}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinPopupMenuSeparatorPainter extends AbstractSkinPainter {
  /**
   * Creates the painter.
   *
   * @param state ignored, there is a single look
   */
  public SkinPopupMenuSeparatorPainter(State state) {}

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    g.setPaint(ThemeMediator.LIGHT_BORDER_COLOR);
    g.drawLine(0, 0, width, 0);
  }

  /** The Nimbus states this painter is registered for. */
  public enum State {
    /** Nimbus state {@code [Enabled]}, the only one a separator has. */
    Enabled
  }
}
