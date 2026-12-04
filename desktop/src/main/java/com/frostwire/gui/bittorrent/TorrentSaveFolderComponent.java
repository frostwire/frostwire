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
 * Panel for choosing the folder where the data of torrents is saved: a text field, a button to
 * restore the default and a browse button. Both are disabled in the portable edition. Meant for the
 * wizard and the settings, so it is used on the EDT.
 *
 * @author gubatron
 * @author aldenml
 */
public class TorrentSaveFolderComponent extends JPanel {
  private static String errorMessage;
  private final JTextField folderTextField;

  /**
   * Builds the panel, initialized with the current setting.
   *
   * @param border true to draw a titled border around the panel
   */
  public TorrentSaveFolderComponent(boolean border) {
    folderTextField = new JTextField(SharingSettings.TORRENT_DATA_DIR_SETTING.getValueAsString());
    setLayout(new GridBagLayout());
    if (border) {
      setBorder(ThemeMediator.createTitledBorder(I18n.tr("Torrent Data Save Folder")));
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
    // Browse opens a JFileChooser, which waits on the Windows shell on the EDT; warm it up now
    // (frostwire/frostwire#1411).
    ShellFolderWarmUp.warmUpForDirectoryChooser();
  }

  /**
   * The torrent save path is only valid as long as it's not inside (anywhere) the Gnutella Save
   * Folder.
   *
   * <p>This folder cannot also be a parent of the Gnutella Save folder.
   */
  private static boolean isTorrentSaveFolderPathValid(boolean checkExist, File folder) {
    if (checkExist) {
      // is folder useable
      if (!(folder.exists() && folder.isDirectory() && folder.canWrite())) {
        errorMessage = I18n.tr("Please enter a valid path for the Torrent Data Folder");
        return false;
      }
    }
    // avoid user stupidity, do not save files anywhere in program files.
    if (OSUtils.isWindows()
        && isInsideProgramFiles(folder.getAbsolutePath(), System.getenv("ProgramFiles"))) {
      errorMessage = I18n.tr("Please enter a valid path for the Torrent Data Folder");
      return false;
    }
    return true;
  }

  /**
   * Whether {@code path} is inside {@code programFiles}, the ProgramFiles environment variable,
   * which may be missing.
   */
  static boolean isInsideProgramFiles(String path, String programFiles) {
    if (programFiles == null || programFiles.isBlank()) {
      return false;
    }
    return path.toLowerCase().contains(programFiles.toLowerCase());
  }

  /**
   * Returns the message of the last failed validation of any such panel, or null when none failed
   * yet.
   */
  public static String getError() {
    return errorMessage;
  }

  /** Returns the text currently typed in the field, untrimmed. */
  public String getTorrentSaveFolderPath() {
    return folderTextField.getText();
  }

  /**
   * Validates the path in the field. It is invalid when empty, when it is not an existing writable
   * directory (only checked if {@code checkExist}) or, on Windows, when it is inside Program Files.
   * A failure leaves its message in {@link #getError()}.
   *
   * @param checkExist true to also require an existing, writable directory
   * @return true when the path can be used
   */
  public boolean isTorrentSaveFolderPathValid(boolean checkExist) {
    // has to be non empty, writeable, must be a folder, and must not be Saved, Shared, or inside
    // any of them.
    if (folderTextField.getText().trim().length() == 0) {
      errorMessage = I18n.tr("You forgot to enter a path for the Torrent Data Folder.");
      return false;
    }
    String path = folderTextField.getText().trim();
    File folder = new File(path);
    return isTorrentSaveFolderPathValid(checkExist, folder);
  }

  private class DefaultAction extends AbstractAction {

    DefaultAction() {
      putValue(Action.NAME, I18n.tr("Use Default"));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Use the Default Folder"));
    }

    public void actionPerformed(ActionEvent e) {
      folderTextField.setText(SharingSettings.DEFAULT_TORRENT_DATA_DIR.getAbsolutePath());
    }
  }

  private class BrowseAction extends AbstractAction {

    BrowseAction() {
      putValue(Action.NAME, I18n.tr("Browse..."));
      putValue(Action.SHORT_DESCRIPTION, I18n.tr("Choose Another Folder"));
    }

    public void actionPerformed(ActionEvent e) {
      File saveDir = FileChooserHandler.getInputDirectory(TorrentSaveFolderComponent.this);
      if (saveDir == null || !saveDir.isDirectory()) return;
      folderTextField.setText(saveDir.getAbsolutePath());
    }
  }
}
