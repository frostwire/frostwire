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

package com.limegroup.gnutella.gui.tables;

import com.frostwire.gui.AlphaIcon;
import javax.swing.*;

/**
 * Use these Label buttons next time you need to add a button on a custom cell renderer. They will
 * show solid on mouse over and semi transparent on mouse out.
 *
 * <p>Note: when we invoke updateAction and we pass the 'enabled' state for the label we don't use
 * JLabel's "setEnabled" as it makes the label look too dark, so we update another internal variable
 * to represent the enablement state. Use isActionEnabled() on your mouse listener implementation to
 * know wether to act or not. (Do not use isEnabled())
 *
 * @author gubatron
 */
public class TableActionLabel extends JLabel {
  private static final float BUTTONS_TRANSPARENCY = 0.85f;
  private final ImageIcon enabledSolid;
  private final AlphaIcon enabledTransparent;
  private final ImageIcon disabledSolid;
  private final AlphaIcon disabledTransparent;
  private boolean actionEnabled;

  /**
   * Creates the label and prepares a solid and a semi-transparent (85% opaque) version of each
   * icon.
   *
   * @param enabledSolidIcon the icon shown while the action is enabled
   * @param disabledSolidIcon the icon shown while the action is disabled
   */
  public TableActionLabel(ImageIcon enabledSolidIcon, ImageIcon disabledSolidIcon) {
    enabledSolid = enabledSolidIcon;
    enabledTransparent = new AlphaIcon(enabledSolid, BUTTONS_TRANSPARENCY);
    disabledSolid = disabledSolidIcon;
    disabledTransparent = new AlphaIcon(disabledSolid, BUTTONS_TRANSPARENCY);
  }

  /**
   * Records the action's enabled state and shows the matching icon.
   *
   * @param enableAction whether the action can be performed
   * @param showSolid true for the solid icon (mouse over the row), false for the semi-transparent
   *     one
   */
  public void updateActionIcon(boolean enableAction, boolean showSolid) {
    actionEnabled = enableAction;
    Icon icon = null;
    if (enableAction) {
      if (showSolid) {
        icon = enabledSolid;
      } else {
        icon = enabledTransparent;
      }
    } else {
      if (showSolid) {
        icon = disabledSolid;
      } else {
        icon = disabledTransparent;
      }
    }
    setIcon(icon);
  }

  /**
   * Returns the enabled state last given to {@link #updateActionIcon(boolean, boolean)}. Mouse
   * listeners must use this, not {@code isEnabled()}, to decide whether to act.
   */
  public boolean isActionEnabled() {
    return actionEnabled;
  }
}
