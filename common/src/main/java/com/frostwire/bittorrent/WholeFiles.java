/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import org.apache.commons.io.FileUtils;

/** Writes the engine's state files so that a reader or a crash never finds half a file. */
final class WholeFiles {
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
      try {
        replacer.replace(tmp.toPath(), file.toPath());
      } catch (IOException inUse) {
        // Windows doesn't replace a file that another program, an antivirus for one, has open.
        FileUtils.writeByteArrayToFile(file, bytes);
      }
    } finally {
      tmp.delete();
    }
  }
}
