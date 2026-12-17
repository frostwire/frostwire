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
 * Paints the flat Nimbus scroll track.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinScrollBarTrackPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the track state to paint
   */
  public SkinScrollBarTrackPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    g.setColor(
        state == State.Disabled ? SkinColors.LIGHT_BACKGROUND_COLOR : SkinColors.SCROLL_TRACK);
    g.fillRect(0, 0, width, height);
  }

  /** The scroll bar track states with a registered painter. */
  public enum State {
    /** The scroll bar has nothing to scroll, Nimbus state {@code [Disabled]}. */
    Disabled,
    /** The scroll bar is active, Nimbus state {@code [Enabled]}. */
    Enabled
  }
}
