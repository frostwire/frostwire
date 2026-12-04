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
 * Paints the slider thumb in the default theme by drawing a pre-rendered skin PNG ({@code
 * slider_active}, {@code slider_inactive}, {@code slider_pressed}) at the thumb's origin. One
 * instance per Nimbus state is registered under the {@code
 * Slider:SliderThumb[...].backgroundPainter} keys.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinSliderThumbPainter extends AbstractSkinPainter {
  private final Image image;

  /**
   * Creates the painter for one component state, loading its skin PNG right away (resource {@code
   * org/limewire/gui/images/skin_<name>.png} through the system class loader).
   *
   * @param state the state to paint, which selects the image
   * @throws RuntimeException if the image cannot be loaded
   */
  public SkinSliderThumbPainter(State state) {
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
      case Disabled:
        imageName = "slider_inactive";
        break;
      case Focused:
      case Enabled:
        imageName = "slider_active";
        break;
      case FocusedMouseOver:
      case MouseOver:
      case FocusedPressed:
      case Pressed:
        imageName = "slider_pressed";
        break;
      default:
        throw new RuntimeException("Not supported state");
    }
    return imageName;
  }

  /**
   * The Nimbus component states a slider thumb can be painted in; each value is one bracketed state
   * combination of the key {@code Slider:SliderThumb[...].backgroundPainter}, registered in {@code
   * ThemeMediator}.
   */
  public enum State {
    /** Nimbus state {@code [Disabled]}: paints the {@code slider_inactive} image. */
    Disabled,
    /** Nimbus state {@code [Enabled]}: paints the {@code slider_active} image. */
    Enabled,
    /** Nimbus state {@code [Focused+MouseOver]}: paints the {@code slider_pressed} image. */
    FocusedMouseOver,
    /** Nimbus state {@code [Focused+Pressed]}: paints the {@code slider_pressed} image. */
    FocusedPressed,
    /** Nimbus state {@code [Focused]}: paints the {@code slider_active} image. */
    Focused,
    /** Nimbus state {@code [MouseOver]}: paints the {@code slider_pressed} image. */
    MouseOver,
    /** Nimbus state {@code [Pressed]}: paints the {@code slider_pressed} image. */
    Pressed
  }
}
