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

import com.limegroup.gnutella.gui.GUIMediator;
import java.awt.event.ActionEvent;

/** Opens the given url in a browser. */
public class OpenLinkAction extends AbstractAction {
  /** */
  private final String url;

  /**
   * Creates an action without a description.
   *
   * @param url the address to open in the browser
   * @param name the action name, possibly with an ampersand before the mnemonic letter
   */
  public OpenLinkAction(String url, String name) {
    this(url, name, null);
  }

  /**
   * Creates an action with a long description, shown for example as a status text for the menu
   * item.
   *
   * @param url the address to open in the browser
   * @param name the action name, possibly with an ampersand before the mnemonic letter
   * @param description the long description; may be null
   */
  public OpenLinkAction(String url, String name, String description) {
    super(name);
    this.url = url;
    putValue(LONG_DESCRIPTION, description);
  }

  /**
   * Opens the URL with {@code GUIMediator.openURL}.
   *
   * @param e the event, unused
   */
  public void actionPerformed(ActionEvent e) {
    GUIMediator.openURL(url);
  }
}
