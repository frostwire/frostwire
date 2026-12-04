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

import javax.swing.*;

/**
 * A menu item that FrostWire's menu delegates recognize: {@link SkinMenuItemUI} uses the themed
 * look for it on macOS, where other menu items stay native.
 *
 * @author gubatron
 * @author aldenml
 */
public class SkinMenuItem extends JMenuItem {
  /** Creates an item with no text, icon or action. */
  public SkinMenuItem() {
    super();
  }

  /**
   * Creates a text-only item.
   *
   * @param text the label
   */
  public SkinMenuItem(String text) {
    super(text);
  }

  /**
   * Creates an item configured from an action (text, icon, enabled state, listener).
   *
   * @param a the action the item mirrors
   */
  public SkinMenuItem(Action a) {
    super(a);
  }
}
