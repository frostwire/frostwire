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

import com.apple.laf.AquaPopupMenuSeparatorUI;
import com.frostwire.util.OSUtils;
import java.awt.Dimension;
import java.awt.Graphics;
import javax.swing.JComponent;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;

/**
 * Popup menu separator delegate ({@code PopupMenuSeparatorUI} key) that paints a centered, inset
 * one-pixel horizontal line in the popup border color. On macOS only {@link
 * SkinPopupMenu.Separator} instances use it, others keep the Aqua look.
 */
public final class SkinPopupMenuSeparatorUI extends BasicPopupMenuSeparatorUI {
  private static final int PREFERRED_HEIGHT = 9;
  private static final int HORIZONTAL_INSET = 8;

  /**
   * Creates the UI delegate for a popup menu separator. Not called directly: {@code UIManager}
   * (through {@code UIDefaults.getUI}) looks this method up reflectively when a component's {@code
   * updateUI()} runs, using the class name that {@link ThemeMediator} registers under the {@code
   * PopupMenuSeparatorUI} key. Fails with a UI-threading violation exception unless called on the
   * EDT, see {@code ThemeMediator.testComponentCreationThreadingViolation()}. On macOS it returns
   * the Aqua delegate ({@code AquaPopupMenuSeparatorUI}) for any component that is not a {@link
   * SkinPopupMenu.Separator}; otherwise a new instance of this class.
   *
   * @param comp the component the delegate is created for
   * @return a new delegate, one per component
   */
  public static ComponentUI createUI(JComponent comp) {
    ThemeMediator.testComponentCreationThreadingViolation();
    if (OSUtils.isMacOSX() && !(comp instanceof SkinPopupMenu.Separator)) {
      return AquaPopupMenuSeparatorUI.createUI(comp);
    } else {
      return new SkinPopupMenuSeparatorUI();
    }
  }

  @Override
  public Dimension getPreferredSize(JComponent c) {
    return new Dimension(0, PREFERRED_HEIGHT);
  }

  @Override
  public void paint(Graphics g, JComponent c) {
    int width = c.getWidth();
    int y = c.getHeight() / 2;
    int inset = width > HORIZONTAL_INSET * 2 ? HORIZONTAL_INSET : 0;
    g.setColor(SkinColors.POPUP_MENU_BORDER_COLOR);
    g.drawLine(inset, y, Math.max(inset, width - inset - 1), y);
  }
}
