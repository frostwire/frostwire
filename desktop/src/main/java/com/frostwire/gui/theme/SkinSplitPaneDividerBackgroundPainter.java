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
 * Painter registered for the split pane divider ({@code
 * SplitPane:SplitPaneDivider[Enabled].backgroundPainter}). It deliberately paints nothing, which
 * removes Nimbus's default divider decoration.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinSplitPaneDividerBackgroundPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the divider state, kept but not used for painting
   */
  public SkinSplitPaneDividerBackgroundPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    switch (state) {
      case Enabled:
      case Focused:
        // nothing for now
        break;
    }
  }

  /** The divider states this painter can be created for. */
  public enum State {
    /** Nimbus state {@code [Enabled]}, the one registered in {@code ThemeMediator}. */
    Enabled,
    /** Nimbus state {@code [Focused]}; not registered, and would paint nothing anyway. */
    Focused
  }
}
