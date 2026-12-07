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

import com.apple.laf.AquaMenuItemUI;
import com.frostwire.util.OSUtils;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.SystemColor;
import javax.swing.*;
import javax.swing.border.AbstractBorder;
import javax.swing.plaf.BorderUIResource;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.synth.SynthMenuItemUI;

/**
 * Menu item delegate ({@code MenuItemUI} key). It adds no painting: the hover highlight comes from
 * {@link SkinMenuItemBackgroundPainter}. On macOS only {@link SkinMenuItem} instances use it, other
 * menu items keep the Aqua look.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinMenuItemUI extends SynthMenuItemUI {
  /**
   * Supplies the defaults that Aqua's menu-item delegate normally gets from its own look and feel.
   */
  static void installAquaDefaults(UIDefaults defaults) {
    // AquaMenuItemUI literally paints green (or black when armed) if this is false.
    defaults.put("MenuItem.borderPainted", Boolean.TRUE);
    defaults.put("MenuItem.background", SkinColors.LIGHT_BACKGROUND_COLOR);
    defaults.put("PopupMenu.background", SkinColors.LIGHT_BACKGROUND_COLOR);
    defaults.put("PopupMenu.border", new BorderUIResource.EmptyBorderUIResource(4, 0, 4, 0));
    defaults.put(
        "MenuItem.selectionForeground", new ColorUIResource(SystemColor.textHighlightText));
    defaults.put("MenuItem.disabledForeground", new ColorUIResource(SystemColor.textInactiveText));
    defaults.put(
        "MenuItem.selectedBackgroundPainter",
        new AbstractBorder() {
          @Override
          public void paintBorder(Component c, Graphics g, int x, int y, int width, int height) {
            g.setColor(SystemColor.textHighlight);
            g.fillRoundRect(x + 4, y + 1, width - 8, height - 2, 6, 6);
          }
        });
  }

  /**
   * Creates the UI delegate for a menu item. Not called directly: {@code UIManager} (through {@code
   * UIDefaults.getUI}) looks this method up reflectively when a component's {@code updateUI()}
   * runs, using the class name that {@link ThemeMediator} registers under the {@code MenuItemUI}
   * key. Fails with a UI-threading violation exception unless called on the EDT, see {@code
   * ThemeMediator.testComponentCreationThreadingViolation()}. On macOS it returns the Aqua delegate
   * ({@code AquaMenuItemUI}) for any component that is not a {@link SkinMenuItem}; otherwise a new
   * instance of this class.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    if (OSUtils.isMacOSX() && !(comp instanceof SkinMenuItem)) {
      return AquaMenuItemUI.createUI(comp);
    } else {
      return new SkinMenuItemUI();
    }
  }
}
