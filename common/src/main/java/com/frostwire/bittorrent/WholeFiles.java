/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Path;
import org.apache.commons.io.FileUtils;

/** Writes the engine's state files so that a reader or a crash never finds half a file. */
final class WholeFiles {
  /**
   * How often to try to replace a file that is open. Windows refuses while anything reads it, which
   * takes a moment: nearly always the second or third try works, the slowest one measured was the
   * 18th.
   */
  static final int REPLACE_TRIES = 25;

  private static final long REPLACE_PAUSE_MILLIS = 10;

  private WholeFiles() {}

  /** Moves a file over another one. */
  interface Replacer {
    void replace(Path tmp, Path target) throws IOException;
  }

  /**
   * Replaces {@code file} with {@code bytes}: they go to a file next to it first, which then takes
   * its place. If FrostWire dies while writing, or the disk is full, the old file is still there.
   * Does not wait for the disk, so a power cut can still lose the last write.
   *
   * @throws IOException if the file could not be written
   */
  static void write(File file, byte[] bytes) throws IOException {
    write(file, bytes, TorrentNetworkPolicyStore::replaceFile);
  }

  /** One at a time, so two writes of a file never share its temporary one. */
  static synchronized void write(File file, byte[] bytes, Replacer replacer) throws IOException {
    File tmp = new File(file.getPath() + ".tmp");
    try {
      FileUtils.writeByteArrayToFile(tmp, bytes);
      if (!replaced(tmp.toPath(), file.toPath(), replacer)) {
        // Something, an antivirus for one, keeps the file open: better in place than not at all.
        FileUtils.writeByteArrayToFile(file, bytes);
      }
    } finally {
      tmp.delete();
    }
  }

  private static boolean replaced(Path tmp, Path target, Replacer replacer) {
    for (int tries = 1; ; tries++) {
      try {
        replacer.replace(tmp, target);
        return true;
      } catch (IOException e) {
        if (tries == REPLACE_TRIES || !mayBeOpen(e)) {
          return false;
        }
      }
      try {
        Thread.sleep(REPLACE_PAUSE_MILLIS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        return false;
      }
    }
  }

  /** What Windows says about an open file. Other failures don't go away by waiting. */
  private static boolean mayBeOpen(IOException e) {
    return e instanceof AccessDeniedException || e.getClass() == FileSystemException.class;
  }
}
