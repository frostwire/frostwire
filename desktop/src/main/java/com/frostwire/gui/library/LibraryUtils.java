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

import com.frostwire.gui.bittorrent.TorrentUtil;
import com.frostwire.util.Logger;
import com.frostwire.util.PlaybackUtil;
import com.limegroup.gnutella.gui.util.WarmExecutors;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.io.File;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import org.limewire.util.FileUtils;

/**
 * Helpers of the Library: a worker for reading files and tags off the EDT, folder scans for audio
 * and the refresh keys.
 *
 * @author gubatron
 * @author aldenml
 */
public class LibraryUtils {
  @SuppressWarnings("unused")
  private static final Logger LOG = Logger.getLogger(LibraryUtils.class);

  /**
   * Runs the library's file and tag reads off the EDT. The EDT feeds it on selections (lyrics, a
   * transfer's media flags), so its worker never times out and feeding it never starts a thread.
   */
  private static final ExecutorService executor =
      WarmExecutors.serialQueue("LibraryUtils-Executor");

  /**
   * Returns the single-thread queue that runs the Library's file and tag reads in order, off the
   * EDT.
   */
  public static ExecutorService getExecutor() {
    return executor;
  }

  /**
   * Tells whether a folder holds a playable file, looking up to 4 levels deep and skipping files of
   * running torrents that are incomplete. It reads the disk and so returns false right away when
   * called on the EDT.
   *
   * @param directory the folder to search; null or a non-folder gives false
   */
  public static boolean directoryContainsPlayableExtensions(File directory) {
    if (EventQueue.isDispatchThread()) {
      return false;
    }
    return directoryContainsAudio(directory);
  }

  /**
   * Tells whether a folder holds a playable audio file, with the same search as {@link
   * #directoryContainsPlayableExtensions}. Returns false right away when called on the EDT.
   *
   * @param directory the folder to search; null or a non-folder gives false
   */
  public static boolean directoryContainsAudio(File directory) {
    if (EventQueue.isDispatchThread()) {
      return false;
    }
    Set<File> ignore = TorrentUtil.getIgnorableFiles();
    return directoryContainsExtension(directory, 4, ignore, PlaybackUtil.getPlayableExtensions());
  }

  private static boolean directoryContainsExtension(
      File directory, int depth, Set<File> ignore, String... extensionWithoutDot) {
    try {
      if (directory == null || !directory.isDirectory()) {
        return false;
      }
      File[] files = directory.listFiles();
      if (files == null || files.length == 0) {
        return false;
      }
      for (File childFile : files) {
        if (!childFile.isDirectory()) {
          if (FileUtils.hasExtension(childFile.getAbsolutePath(), extensionWithoutDot)
              && !ignore.contains(childFile)) {
            return true;
          }
        } else {
          if (depth > 0) {
            if (directoryContainsExtension(childFile, depth - 1, ignore, extensionWithoutDot)) {
              return true;
            }
          }
        }
      }
    } catch (NullPointerException e) {
      // NPE reported in bug manager, ignore until refactor
    }
    return false;
  }

  static boolean isRefreshKeyEvent(KeyEvent e) {
    int keyCode = e.getKeyCode();
    boolean ctrlCmdDown = e.isControlDown() || e.isAltGraphDown() || e.isMetaDown();
    return keyCode == KeyEvent.VK_F5 || (ctrlCmdDown && keyCode == KeyEvent.VK_R);
  }
}
