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

import com.apple.laf.AquaPopupMenuSeparatorUI;
import com.frostwire.util.OSUtils;
import java.awt.*;
import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.plaf.basic.BasicPopupMenuSeparatorUI;

/**
 * Popup menu separator delegate ({@code PopupMenuSeparatorUI} key) that paints a one-pixel
 * horizontal line in the general border color across the top of the separator. On macOS only {@link
 * SkinPopupMenu.Separator} instances use it, others keep the Aqua look.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SkinPopupMenuSeparatorUI extends BasicPopupMenuSeparatorUI {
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
  public void paint(Graphics g, JComponent c) {
    // super.paint(g, c);
    ((Graphics2D) g).setPaint(SkinColors.GENERAL_BORDER_COLOR);
    g.drawLine(0, 0, c.getWidth(), 0);
  }
}
