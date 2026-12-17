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

package com.frostwire.gui.searchfield;

import com.frostwire.gui.AlphaIcon;
import com.frostwire.gui.searchfield.JXSearchField.LayoutStyle;
import com.limegroup.gnutella.gui.GUIMediator;
import javax.swing.*;
import javax.swing.plaf.IconUIResource;
import javax.swing.plaf.InsetsUIResource;

class JXSearchFieldAddon {
  public static final String SEARCH_FIELD_SOURCE = "searchField";
  private static final float SEARCH_ICON_REST_ALPHA = 0.78f;

  public JXSearchFieldAddon() {}

  public void addDefaults() {
    UIManager.put("SearchField.layoutStyle", LayoutStyle.MAC);
    IconUIResource searchIcon = getIcon("search.png");
    IconUIResource searchRestIcon =
        searchIcon != null
            ? new IconUIResource(new AlphaIcon(searchIcon, SEARCH_ICON_REST_ALPHA))
            : null;
    UIManager.put("SearchField.icon", searchRestIcon);
    UIManager.put("SearchField.rolloverIcon", searchIcon);
    UIManager.put("SearchField.pressedIcon", searchIcon);
    IconUIResource popupIcon = getIcon("search_popup.png");
    IconUIResource popupRestIcon =
        popupIcon != null
            ? new IconUIResource(new AlphaIcon(popupIcon, SEARCH_ICON_REST_ALPHA))
            : null;
    UIManager.put("SearchField.popupIcon", popupRestIcon);
    UIManager.put("SearchField.popupRolloverIcon", popupIcon);
    UIManager.put("SearchField.popupPressedIcon", popupIcon);
    UIManager.put("SearchField.clearIcon", getIcon("clear.png"));
    UIManager.put("SearchField.clearRolloverIcon", getIcon("clear_rollover.png"));
    UIManager.put("SearchField.clearPressedIcon", getIcon("clear_pressed.png"));
    // Default margin for the default theme - will be overridden by theme-specific values
    UIManager.put("SearchField.buttonMargin", new InsetsUIResource(0, 6, 0, 2));
    UIManager.put("SearchField.popupSource", SEARCH_FIELD_SOURCE);
  }

  private IconUIResource getIcon(String iconName) {
    ImageIcon icon = GUIMediator.getThemeImage("searchfield_" + iconName);
    return icon != null ? new IconUIResource(icon) : null;
  }
}
