/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.platform.Platforms;
import com.frostwire.transfers.ReservedFile;
import com.frostwire.util.WholeFiles;
import java.io.File;
import java.io.IOException;
import java.util.function.BiPredicate;

/**
 * A torrent's {@code .torrent} file in the Torrents folder, with what it says. Two torrents can
 * have the same name, so a file belongs to a torrent only if it has its info hash. Everything here
 * reads or writes the disk: keep it off the UI thread.
 */
public record SavedTorrent(File file, TorrentInfo info) {
  // 255 UTF-8 bytes less " (2147483647).torrent" on byte-limited file systems.
  private static final int MAX_BASE_BYTES = 234;

  /**
   * Saves a torrent under the wanted name, or the next numbered one if another torrent, a folder or
   * a file that can't be read has it. A file that already holds this torrent gets the new content,
   * which can have other trackers. One save at a time, so the same torrent never gets two names.
   *
   * @param folder where to save it; made if it is missing
   * @param filename the wanted name, with its extension; what a file system refuses is replaced
   * @param bytes the whole bencoded torrent
   * @throws IOException if the file cannot be written
   */
  public static synchronized SavedTorrent save(File folder, String filename, byte[] bytes)
      throws IOException {
    TorrentInfo info = TorrentInfo.bdecode(bytes);
    String hash = BTEngine.hashOf(info);
    if (hash == null || folder == null) {
      throw new IOException("Cannot save torrent in " + folder);
    }
    String wanted = safeName(filename);
    int limit = baseLength(wanted);
    int number = 0;
    File file = ReservedFile.numbered(folder, wanted, limit, number);
    // the platform also sees the files of a memory card that Java can't
    while (Platforms.fileSystem().exists(file) && read(file, hash) == null) {
      file = ReservedFile.numbered(folder, wanted, limit, ++number);
    }
    write(file, bytes, Platforms.fileSystem()::write);
    return new SavedTorrent(file, info);
  }

  /**
   * Writes the file. If a new one can't be made, {@code platform} tries: on Android only it may be
   * allowed to write to a memory card. It would write over a file that exists, and lose it if the
   * disk is full.
   */
  static void write(File file, byte[] bytes, BiPredicate<File, byte[]> platform)
      throws IOException {
    boolean isNew = !file.exists();
    try {
      WholeFiles.write(file, bytes);
    } catch (IOException e) {
      if (!isNew) {
        throw e;
      }
      if (!platform.test(file, bytes)) {
        file.delete();
        throw e;
      }
    }
  }

  private static String safeName(String filename) {
    String name = filename.replaceAll("[\\\\/:*?\"<>|\\[\\]\\p{Cntrl}]+", "_");
    if (name.matches("(?i)(con|prn|aux|nul|com[1-9]|lpt[1-9])\\..*")) {
      return "_" + name;
    }
    return name;
  }

  // ReservedFile limits path characters. Also leave room for the suffix on byte-limited volumes.
  private static int baseLength(String name) {
    int bytes = 0;
    int i = 0;
    while (i < name.length()) {
      int cp = name.codePointAt(i);
      bytes += cp < 128 ? 1 : cp < 2048 ? 2 : cp < 65536 ? 3 : 4;
      if (bytes > MAX_BASE_BYTES) {
        break;
      }
      i += Character.charCount(cp);
    }
    return i;
  }

  /** Whether {@code file} is directly in {@code folder}; false if one of them is null. */
  static boolean inFolder(File folder, File file) {
    try {
      return folder != null
          && file != null
          && folder.getAbsoluteFile().equals(file.getAbsoluteFile().getParentFile())
          && folder.getCanonicalFile().equals(file.getCanonicalFile().getParentFile());
    } catch (IOException e) {
      return false;
    }
  }

  /** The torrent in {@code file}, or null if it is another one or can't be read. */
  static SavedTorrent read(File file, String hash) {
    if (!file.isFile()) {
      return null;
    }
    try {
      TorrentInfo info = new TorrentInfo(file);
      return hash.equals(BTEngine.hashOf(info)) ? new SavedTorrent(file, info) : null;
    } catch (RuntimeException unreadable) {
      return null;
    }
  }
}
