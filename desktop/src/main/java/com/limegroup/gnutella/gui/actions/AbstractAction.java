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

package com.limegroup.gnutella.gui.actions;

import com.limegroup.gnutella.gui.GUIUtils;
import javax.swing.*;

/**
 * Abstract class that allows the name of the action to have an ampersand to mark the mnemonic of
 * the action in its name.
 *
 * <p>A call to {@link #putValue(String, Object) putValue(Action.Name, "Hello &amp;World")} will set
 * the name of the action to "Hello World" and its menomonic to 'W'.
 */
public abstract class AbstractAction extends javax.swing.AbstractAction {
  /**
   * Creates an action with a name and an icon; an ampersand in the name marks the mnemonic like for
   * {@link #putValue(String, Object)}.
   *
   * @param name the name, possibly with an ampersand before the mnemonic letter
   * @param icon the icon, may be null
   */
  @SuppressWarnings("unused")
  public AbstractAction(String name, Icon icon) {
    super(name, icon);
  }

  /**
   * Creates an action with a name.
   *
   * @param name the name, possibly with an ampersand before the mnemonic letter
   */
  protected AbstractAction(String name) {
    super(name);
  }

  /** Creates an action with no name and no icon. */
  protected AbstractAction() {}

  @Override
  public void putValue(String key, Object newValue) {
    // parse out mnemonic key for action name
    if (key.equals(NAME)) {
      String name = (String) newValue;
      newValue = GUIUtils.stripAmpersand(name);
      int mnemonicKeyCode = GUIUtils.getMnemonicKeyCode(name);
      if (mnemonicKeyCode != -1) {
        super.putValue(MNEMONIC_KEY, mnemonicKeyCode);
      }
    }
    super.putValue(key, newValue);
  }
}
