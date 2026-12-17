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
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicPanelUI;

/**
 * Panel delegate for the application header ({@code ApplicationHeaderUI} key, registered in {@code
 * ThemeMediator}'s static initializer and for Synth look and feels). The navigation buttons paint
 * their states over this shared surface.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinApplicationHeaderUI extends BasicPanelUI {
  /**
   * Creates the UI delegate for a application header panel. Not called directly: {@code UIManager}
   * (through {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * ApplicationHeaderUI} key. Fails with a UI-threading violation exception unless called on the
   * EDT, see {@code ThemeMediator.testComponentCreationThreadingViolation()}.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    return new SkinApplicationHeaderUI();
  }

  private static final Color BLUE = new Color(0x123C5C);
  private static final Color CHARCOAL = new Color(0x111F2D);

  @Override
  public void update(Graphics g, JComponent c) {
    g.setColor(ThemeMediator.isDarkLafThemeOn() ? CHARCOAL : BLUE);
    g.fillRect(0, 0, c.getWidth(), c.getHeight());
    super.paint(g, c);
  }
}
