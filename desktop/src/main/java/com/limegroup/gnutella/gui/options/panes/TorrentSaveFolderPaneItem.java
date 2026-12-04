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

package com.limegroup.gnutella.gui.options.panes;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.gui.bittorrent.TorrentSaveFolderComponent;
import com.limegroup.gnutella.gui.GUIMediator;
import com.limegroup.gnutella.gui.I18n;
import com.limegroup.gnutella.gui.options.OptionsConstructor;
import com.limegroup.gnutella.gui.options.OptionsMediator;
import com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService;
import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.util.function.Consumer;

/**
 * Options page for the default folder where downloads are saved ({@code
 * SharingSettings.TORRENT_DATA_DIR_SETTING}). Applying a changed folder also updates the library's
 * included folders.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TorrentSaveFolderPaneItem extends AbstractPaneItem {
  private static final String TITLE = I18n.tr("Default Save Folder");
  private final TorrentSaveFolderComponent COMPONENT;

  /** Builds the page with the folder chooser component. */
  public TorrentSaveFolderPaneItem() {
    super(TITLE, I18n.tr("Choose the folder where downloads will be saved to"));
    COMPONENT = new TorrentSaveFolderComponent(false);
    add(COMPONENT);
  }

  @Override
  public void initOptions() {
    // nothing the component does it.
  }

  @Override
  public boolean applyOptions() throws IOException {
    return applyIfChanged(
        SharingSettings.TORRENT_DATA_DIR_SETTING.getValueAsString(),
        COMPONENT,
        newSaveFolder -> {
          updateLibraryFolders(newSaveFolder);
          updateDefaultSaveFolders(newSaveFolder);
        });
  }

  /**
   * Applies the folder typed in {@code component} if it differs from {@code currentFolder}. Options
   * are applied on the EDT and every Apply reaches every pane, so the folder is only checked on
   * disk when the user actually changed it.
   *
   * @return whether the folder changed
   * @throws IOException if the changed folder is not usable; the error was shown
   */
  static boolean applyIfChanged(
      String currentFolder, TorrentSaveFolderComponent component, Consumer<File> applyFolder)
      throws IOException {
    if (currentFolder.equals(component.getTorrentSaveFolderPath())) {
      return false;
    }
    if (!component.isTorrentSaveFolderPathValid(true)) {
      GUIMediator.showError(TorrentSaveFolderComponent.getError());
      throw new IOException();
    }
    applyFolder.accept(new File(component.getTorrentSaveFolderPath()));
    return true;
  }

  /**
   * Adds this save folder to the Library so the user can find the files he's going to save in the
   * different sections of the Library. If the user wants the previous save folder out of the
   * library she'll have to remove it by hand.
   *
   * @param newSaveFolder
   */
  private void updateLibraryFolders(final File newSaveFolder) {
    LibrarySettings.DIRECTORIES_TO_INCLUDE.add(newSaveFolder);
    // if we don't re-init the Library Folders Pane, it will exclude this folder when options are
    // applied.
    // so we reload it with our new folder from here.
    OptionsMediator.instance().reinitPane(OptionsConstructor.LIBRARY_KEY);
  }

  private void updateDefaultSaveFolders(File newSaveFolder) {
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(newSaveFolder);
    moveTorrentStorage(
        SharingSettings.TORRENT_DATA_DIR_SETTING.getValue(),
        dir -> BTEngine.getInstance().moveStorage(dir));
  }

  /**
   * Moves the unfinished torrents to {@code dir} on the background queue. libtorrent is asked for
   * every torrent and then for each one's status, each call waiting on its network thread, so this
   * must not run on the EDT, which applies the options.
   */
  static void moveTorrentStorage(File dir, Consumer<File> moveStorage) {
    BackgroundQueuedExecutorService.schedule(() -> moveStorage.accept(dir));
  }

  @Override
  public boolean isDirty() {
    return !SharingSettings.TORRENT_DATA_DIR_SETTING
        .getValueAsString()
        .equals(COMPONENT.getTorrentSaveFolderPath());
  }
}
