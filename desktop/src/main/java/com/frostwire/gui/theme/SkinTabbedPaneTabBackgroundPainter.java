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
 * Shows the current tab with a blue underline and gives keyboard focus its own outline.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinTabbedPaneTabBackgroundPainter extends AbstractSkinPainter {
  private final State state;

  /**
   * Creates the painter.
   *
   * @param state the tab state to paint
   */
  public SkinTabbedPaneTabBackgroundPainter(State state) {
    this.state = state;
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    boolean selected =
        switch (state) {
          case Enabled, EnabledMouseOver, EnabledPressed, Disabled -> false;
          default -> true;
        };
    Color background =
        switch (state) {
          case EnabledMouseOver, MouseOverSelected, FocusedMouseOverSelected ->
              SkinColors.TABLE_HEADER_HOVER;
          case EnabledPressed, PressedSelected, FocusedPressedSelected ->
              SkinColors.TABLE_HEADER_PRESSED;
          default ->
              selected ? SkinColors.TABLE_HEADER_BACKGROUND : SkinColors.LIGHT_BACKGROUND_COLOR;
        };
    g.setColor(background);
    g.fillRect(0, 0, width, height);
    if (selected) {
      g.setColor(
          state == State.DisabledSelected ? SkinColors.SCROLL_THUMB : SkinColors.BLUE_ACCENT);
      g.fillRect(0, height - 3, width, 3);
    }
    if (state == State.FocusedSelected
        || state == State.FocusedMouseOverSelected
        || state == State.FocusedPressedSelected) {
      g.drawRect(2, 2, width - 5, height - 7);
    }
  }

  /** The tab states with a registered painter. */
  public enum State {
    /** Nimbus state {@code [Disabled+Selected]}: the selected tab of a disabled tabbed pane. */
    DisabledSelected,
    /** Nimbus state {@code [Disabled]}: an unselected tab of a disabled tabbed pane. */
    Disabled,
    /** Nimbus state {@code [Enabled+MouseOver]}: an unselected tab under the pointer. */
    EnabledMouseOver,
    /** Nimbus state {@code [Enabled+Pressed]}: an unselected tab being pressed. */
    EnabledPressed,
    /** Nimbus state {@code [Enabled]}: a resting unselected tab. */
    Enabled,
    /**
     * Nimbus state {@code [Focused+MouseOver+Selected]}: the focused selected tab under the
     * pointer.
     */
    FocusedMouseOverSelected,
    /** Nimbus state {@code [Focused+Pressed+Selected]}: the focused selected tab being pressed. */
    FocusedPressedSelected,
    /**
     * Nimbus state {@code [Focused+Selected]}: the selected tab while the tabbed pane has focus.
     */
    FocusedSelected,
    /** Nimbus state {@code [MouseOver+Selected]}: the selected tab under the pointer. */
    MouseOverSelected,
    /** Nimbus state {@code [Pressed+Selected]}: the selected tab being pressed. */
    PressedSelected,
    /** Nimbus state {@code [Selected]}: the selected tab. */
    Selected
  }
}
