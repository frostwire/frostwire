/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.util.Set;

/** Makes one folder the whole library until it is closed. */
public final class TestLibrary implements AutoCloseable {
  private final File dataDir = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
  private final File torrentsDir = SharingSettings.TORRENTS_DIR_SETTING.getValue();
  private final Set<File> included = LibrarySettings.DIRECTORIES_TO_INCLUDE.getValue();
  private final Set<File> removed = LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue();

  /**
   * Replaces the library folders.
   *
   * @param folder the only library folder, also the torrent data folder
   */
  public TestLibrary(File folder) {
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(folder);
    SharingSettings.TORRENTS_DIR_SETTING.setValue(folder);
    LibrarySettings.DIRECTORIES_TO_INCLUDE.setValue(Set.of());
    LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.setValue(Set.of());
  }

  /** Restores the folders. */
  @Override
  public void close() {
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(dataDir);
    SharingSettings.TORRENTS_DIR_SETTING.setValue(torrentsDir);
    LibrarySettings.DIRECTORIES_TO_INCLUDE.setValue(included);
    LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.setValue(removed);
  }
}
