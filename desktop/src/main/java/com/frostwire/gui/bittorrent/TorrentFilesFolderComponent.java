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

package com.frostwire.gui.bittorrent;

import com.frostwire.gui.theme.ThemeMediator;
import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.gui.ButtonRow;
import com.limegroup.gnutella.gui.FileChooserHandler;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.ShellFolderWarmUp;
import com.limegroup.gnutella.settings.SharingSettings;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import javax.swing.*;
import org.limewire.util.CommonUtils;

/**
 * Panel for choosing the folder where the {@code .torrent} files are kept: a text field, a button
 * to restore the default and a browse button. Both are disabled in the portable edition. Meant for
 * the wizard and the settings, so it is used on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class TorrentFilesFolderComponent extends JPanel {
  private static String errorMessage;
  private final JTextField folderTextField;

  /**
   * Builds the panel, initialized with the current setting.
   *
   * @param border true to draw a titled border around the panel
   */
  public TorrentFilesFolderComponent(boolean border) {
    // Its Browse button opens a JFileChooser, which waits on the Windows shell on the EDT
    // (frostwire/frostwire#1411).
    ShellFolderWarmUp.warmUpForDirectoryChooser();
    folderTextField = new JTextField(SharingSettings.TORRENTS_DIR_SETTING.getValueAsString());
    setLayout(new GridBagLayout());
    if (border) {
      setBorder(ThemeMediator.createTitledBorder(I18n.tr("Torrent Files (.torrent) Folder")));
    }
    GridBagConstraints gbc = new GridBagConstraints();
    // "Save Folder" text field
    gbc.fill = GridBagConstraints.HORIZONTAL;
    gbc.weightx = 1.0;
    gbc.insets = new Insets(10, 10, 10, 10);
    gbc.gridwidth = GridBagConstraints.RELATIVE;
    gbc.anchor = GridBagConstraints.LINE_START;
    add(folderTextField, gbc);
    // "Save Folder" buttons "User Default", "Browse..."
    gbc = new GridBagConstraints();
    gbc.anchor = GridBagConstraints.LINE_END;
    gbc.gridwidth = GridBagConstraints.REMAINDER;
    ButtonRow buttonRow =
        new ButtonRow(
            new Action[] {new DefaultAction(), new BrowseAction()},
            ButtonRow.X_AXIS,
            ButtonRow.LEFT_GLUE);
    boolean isPortable = CommonUtils.isPortable();
    folderTextField.setEnabled(!isPortable);
    buttonRow.setButtonsEnabled(!isPortable);
    add(buttonRow, gbc);
  }

  /**
   * The torrent files path is only valid as long as it's a valid directory that can be written to.
   */
  private static boolean isTorrentFilesFolderPathValid(boolean checkExist, File folder) {
    if (checkExist) {
      // is folder useable
      if (!(folder.exists() && folder.isDirectory() && folder.canWrite())) {
        errorMessage = I18n.tr("Please enter a valid path for the Torrent Files Folder");
        return false;
      }
    }
    String lowerCaseFolderPath = folder.getAbsolutePath().toLowerCase();
    // avoid user stupidity, do not save files anywhere in program files.
    String programFiles = System.getenv("ProgramFiles");
    return !OSUtils.isWindows()
        || programFiles == null
        || !lowerCaseFolderPath.contains(programFiles.toLowerCase());
  }

  /**
   * Returns the message of the last failed validation of any such panel, or null when none failed
   * yet.
   */
  public static String getError() {
    return errorMessage;
  }

  /** Returns the text currently typed in the field, untrimmed. */
  public String getTorrentFilesFolderPath() {
    return folderTextField.getText();
  }

  /**
   * Validates the path in the field. It is invalid when empty, when it is not an existing writable
   * directory (only checked if {@code checkExist}) or, on Windows, when it is inside Program Files.
   * An empty path or a missing directory leaves its message in {@link #getError()}; the Program
   * Files rejection does not.
   *
   * @param checkExist true to also require an existing, writable directory
   * @return true when the path can be used
   */
  public boolean isTorrentFilesFolderPathValid(boolean checkExist) {
    // has to be non empty, writeable, must be a folder
    String path = getTorrentFilesFolderPath().trim();
    if (path.isEmpty()) {
      errorMessage = I18n.tr("You forgot to enter a path for the Torrent Files Folder.");
      return false;
    }
    File folder = new File(path);
    return isTorrentFilesFolderPathValid(checkExist, folder);
  }

  private class DefaultAction extends AbstractAction {

    DefaultAction() {
      putValue(Action.NAME, I18n.tr("Use Default"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Use the Default Folder"));
    }

    public void actionPerformed(ActionEvent e) {
      folderTextField.setText(SharingSettings.DEFAULT_TORRENTS_DIR.getAbsolutePath());
    }
  }

  private class BrowseAction extends AbstractAction {

    BrowseAction() {
      putValue(Action.NAME, I18n.tr("Browse..."));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Choose Another Folder"));
    }

    public void actionPerformed(ActionEvent e) {
      File saveDir = FileChooserHandler.getInputDirectory(TorrentFilesFolderComponent.this);
      if (saveDir == null || !saveDir.isDirectory()) return;
      folderTextField.setText(saveDir.getAbsolutePath());
    }
  }
}
