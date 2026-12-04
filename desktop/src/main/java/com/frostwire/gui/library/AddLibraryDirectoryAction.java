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

package com.frostwire.gui.library;

import com.limegroup.gnutella.gui.FileChooserHandler;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.ShellFolderWarmUp;
import com.limegroup.gnutella.gui.actions.AbstractAction;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;

/**
 * This class shows the `JFileChooser` when the user presses the button to add a new directory to
 * the shared directories. It adds the directory only if does not already exist in the list.
 */
public class AddLibraryDirectoryAction extends AbstractAction {
  private final RecursiveLibraryDirectoryPanel recursiveSharingPanel;
  private final Component parent;

  /**
   * Creates the "Add..." action. Warms up the Windows shell on creation, since the chooser it opens
   * would otherwise block the EDT.
   *
   * @param recursiveSharingPanel the panel that receives the chosen folder as a new root
   * @param parent the owner of the chooser, which is centered on it
   * @param parent the owner of the dialog, the dialog is centered on it.
   */
  public AddLibraryDirectoryAction(
      RecursiveLibraryDirectoryPanel recursiveSharingPanel, Component parent) {
    super(I18n.tr("Add") + "...");
    this.recursiveSharingPanel = recursiveSharingPanel;
    this.parent = parent;
    // It opens a JFileChooser, which waits on the Windows shell on the EDT
    // (frostwire/frostwire#1411).
    ShellFolderWarmUp.warmUpForDirectoryChooser();
  }

  /**
   * Shows a folder chooser and, when the user picks one, adds it as a root of the panel.
   *
   * @param ae the event, not used
   */
  public void actionPerformed(ActionEvent ae) {
    File dir = FileChooserHandler.getInputDirectory(parent);
    if (dir != null) {
      recursiveSharingPanel.addRoot(dir);
    }
  }
}
