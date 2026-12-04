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

package com.limegroup.gnutella.settings;

import com.limegroup.gnutella.util.FrostWireUtils;
import java.io.File;
import org.limewire.setting.FileSetSetting;
import org.limewire.setting.FileSetting;
import org.limewire.setting.IntSetting;
import org.limewire.util.CommonUtils;

/**
 * Settings of the library: which folders are scanned for files, the user's music and video folders,
 * and the last library folder selected in the UI. Persisted in {@code frostwire.props}.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibrarySettings extends LimeProps {
  /** File of the library database, {@code library_db} inside the user settings directory. */
  public static final File LIBRARY_DATABASE =
      new File(CommonUtils.getUserSettingsDir(), "library_db");

  /** The include directories. */
  public static final FileSetSetting DIRECTORIES_TO_INCLUDE =
      FACTORY.createFileSetSetting("DIRECTORIES_TO_INCLUDE_FOR_FILES", new File[0]);

  /**
   * Folders the user removed from the library; they are skipped when scanning the included folders.
   */
  public static final FileSetSetting DIRECTORIES_NOT_TO_INCLUDE =
      FACTORY.createFileSetSetting("DIRECTORIES_NOT_TO_INCLUDE", new File[0]);

  /** Included folders that were taken from an old FrostWire 4 installation's save directories. */
  public static final FileSetSetting DIRECTORIES_TO_INCLUDE_FROM_FROSTWIRE4 =
      FACTORY.createFileSetSetting("DIRECTORIES_TO_INCLUDE_FROM_FROSTWIRE4", new File[0]);

  /**
   * The user's operating system music folder, included in the library when it exists (not in
   * portable mode).
   */
  public static final FileSetting USER_MUSIC_FOLDER =
      FACTORY.createFileSetting("USER_MUSIC_FOLDER", FrostWireUtils.getUserMusicFolder());

  private static final FileSetting USER_VIDEO_FOLDER =
      FACTORY.createFileSetting("USER_VIDEO_FOLDER", FrostWireUtils.getUserVideoFolder());

  /**
   * Row index of the library explorer entry last selected; -1 when none was ever selected, in which
   * case the default save folder is selected the first time the library is shown.
   */
  public static final IntSetting LAST_SELECTED_LIBRARY_DIRECTORY_HOLDER_OFFSET =
      FACTORY.createIntSetting("LAST_SELECTED_LIBRARY_DIRECTORY_HOLDER_OFFSET", -1);

  private static final File PORTABLE_ROOT_FOLDER = CommonUtils.getPortableRootFolder();

  private LibrarySettings() {}

  /**
   * Adds the initial folders to {@link #DIRECTORIES_TO_INCLUDE}: the torrent data directory, the
   * FrostWire 4 save directories and, unless running portable, the user's music and video folders
   * if they exist.
   */
  public static void setupInitialLibraryFolders() {
    SharingSettings.initTorrentDataDirSetting();
    LibrarySettings.DIRECTORIES_TO_INCLUDE.add(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue());
    for (File f : FrostWireUtils.getFrostWire4SaveDirectories()) {
      LibrarySettings.DIRECTORIES_TO_INCLUDE.add(f);
      LibrarySettings.DIRECTORIES_TO_INCLUDE_FROM_FROSTWIRE4.add(f);
    }
    if (PORTABLE_ROOT_FOLDER == null) {
      if (LibrarySettings.USER_MUSIC_FOLDER.getValue().exists()) {
        LibrarySettings.DIRECTORIES_TO_INCLUDE.add(LibrarySettings.USER_MUSIC_FOLDER.getValue());
      }
      if (LibrarySettings.USER_VIDEO_FOLDER.getValue().exists()) {
        LibrarySettings.DIRECTORIES_TO_INCLUDE.add(LibrarySettings.USER_VIDEO_FOLDER.getValue());
      }
    }
  }

  /**
   * When running portable, clears {@link #DIRECTORIES_TO_INCLUDE} and sets the initial folders up
   * again, so they follow the portable root. Does nothing otherwise, which is always the case while
   * {@code CommonUtils.isPortable()} is hard-wired to false.
   */
  public static void resetLibraryFoldersIfPortable() {
    if (CommonUtils.isPortable()) {
      LibrarySettings.DIRECTORIES_TO_INCLUDE.removeAll();
      setupInitialLibraryFolders();
    }
  }
}
