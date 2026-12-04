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
 * Paints the radio button icon in the default theme by drawing a pre-rendered skin PNG ({@code
 * radio_btn_checked_*}, {@code radio_btn_unchecked_*}) at the icon's origin. One instance per
 * Nimbus state is registered under the {@code RadioButton[...].iconPainter} keys.
 * Pressed-but-unselected states reuse the checked image.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinRadioButtonIconPainter extends AbstractSkinPainter {
  private final Image image;

  /**
   * Creates the painter for one component state, loading its skin PNG right away (resource {@code
   * org/limewire/gui/images/skin_<name>.png} through the system class loader).
   *
   * @param state the state to paint, which selects the image
   * @throws RuntimeException if the image cannot be loaded
   */
  public SkinRadioButtonIconPainter(State state) {
    this.image = getImage(getImageName(state));
  }

  @Override
  protected void doPaint(
      Graphics2D g, JComponent c, int width, int height, Object[] extendedCacheKeys) {
    g.drawImage(image, 0, 0, null);
  }

  private String getImageName(State state) {
    String imageName = null;
    switch (state) {
      case DisabledSelected:
        imageName = "radio_btn_checked_disabled";
        break;
      case Disabled:
        imageName = "radio_btn_unchecked_disabled";
        break;
      case Enabled:
      case FocusedMouseOver:
      case Focused:
      case MouseOver:
        imageName = "radio_btn_unchecked_active";
        break;
      case FocusedMouseOverSelected:
      case FocusedPressedSelected:
      case FocusedPressed:
      case FocusedSelected:
      case MouseOverSelected:
      case PressedSelected:
      case Pressed:
      case Selected:
        imageName = "radio_btn_checked_active";
        break;
      default:
        throw new RuntimeException("Not supported state");
    }
    return imageName;
  }

  /**
   * The Nimbus component states a radio button can be painted in; each value is one bracketed state
   * combination of the key {@code RadioButton[...].iconPainter}, registered in {@code
   * ThemeMediator}.
   */
  public enum State {
    /**
     * Nimbus state {@code [Disabled+Selected]}: paints the {@code radio_btn_checked_disabled}
     * image.
     */
    DisabledSelected,
    /** Nimbus state {@code [Disabled]}: paints the {@code radio_btn_unchecked_disabled} image. */
    Disabled,
    /** Nimbus state {@code [Enabled]}: paints the {@code radio_btn_unchecked_active} image. */
    Enabled,
    /**
     * Nimbus state {@code [Focused+MouseOver+Selected]}: paints the {@code
     * radio_btn_checked_active} image.
     */
    FocusedMouseOverSelected,
    /**
     * Nimbus state {@code [Focused+MouseOver]}: paints the {@code radio_btn_unchecked_active}
     * image.
     */
    FocusedMouseOver,
    /**
     * Nimbus state {@code [Focused+Pressed+Selected]}: paints the {@code radio_btn_checked_active}
     * image.
     */
    FocusedPressedSelected,
    /**
     * Nimbus state {@code [Focused+Pressed]}: paints the {@code radio_btn_checked_active} image.
     */
    FocusedPressed,
    /**
     * Nimbus state {@code [Focused+Selected]}: paints the {@code radio_btn_checked_active} image.
     */
    FocusedSelected,
    /** Nimbus state {@code [Focused]}: paints the {@code radio_btn_unchecked_active} image. */
    Focused,
    /**
     * Nimbus state {@code [MouseOver+Selected]}: paints the {@code radio_btn_checked_active} image.
     */
    MouseOverSelected,
    /** Nimbus state {@code [MouseOver]}: paints the {@code radio_btn_unchecked_active} image. */
    MouseOver,
    /**
     * Nimbus state {@code [Pressed+Selected]}: paints the {@code radio_btn_checked_active} image.
     */
    PressedSelected,
    /** Nimbus state {@code [Pressed]}: paints the {@code radio_btn_checked_active} image. */
    Pressed,
    /** Nimbus state {@code [Selected]}: paints the {@code radio_btn_checked_active} image. */
    Selected
  }
}
