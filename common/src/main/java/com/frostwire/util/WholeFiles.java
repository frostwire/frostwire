/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Set;

/** Writes small files, such as settings, so that a reader or a crash never finds half a file. */
public final class WholeFiles {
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
   * Does not wait for the disk, so a power cut can still lose the file.
   *
   * <p>The new file has the permission bits of the old one, but the group and access list of a new
   * file. A link goes on pointing to the file that is replaced, and a missing folder is made. The
   * file is written in place, without that safety, if FrostWire can't write to its folder or
   * another program keeps it open. Waiting for that program takes up to a quarter of a second on
   * Windows, so don't call this on the UI thread.
   *
   * @param file the file to replace or create
   * @param bytes its new content
   * @throws IOException if the file could not be written
   */
  public static void write(File file, byte[] bytes) throws IOException {
    write(file, bytes, false, WholeFiles::replace);
  }

  /**
   * Like {@link #write(File, byte[])}, but waits until the new file is on the disk before it takes
   * the place of the old one, so a power cut leaves one of them whole. For files that are saved
   * rarely and can't be made again.
   *
   * @param file the file to replace or create
   * @param bytes its new content
   * @throws IOException if the file could not be written
   */
  public static void writeAndSync(File file, byte[] bytes) throws IOException {
    write(file, bytes, true, WholeFiles::replace);
  }

  /** One at a time, so two writes of a file never share its temporary one. */
  static synchronized void write(File file, byte[] bytes, boolean sync, Replacer replacer)
      throws IOException {
    Path target = file.getAbsoluteFile().toPath();
    if (Files.isSymbolicLink(target) && Files.exists(target)) {
      target = target.toRealPath();
    }
    Path folder = target.getParent();
    if (folder != null && !Files.isDirectory(folder)) {
      Files.createDirectories(folder);
    }
    // A link to a file that is missing makes that file. In a folder where no file can be made, this
    // one may still be writable.
    if (Files.isSymbolicLink(target)
        || (Files.exists(target) && folder != null && !Files.isWritable(folder))) {
      writeInPlace(target.toFile(), bytes, sync);
      return;
    }
    File tmp = new File(target + ".tmp");
    try {
      createLike(target, tmp.toPath());
      writeInPlace(tmp, bytes, sync);
      if (!replaced(tmp.toPath(), target, replacer)) {
        // Something, an antivirus for one, keeps the file open: better in place than not at all.
        writeInPlace(target.toFile(), bytes, sync);
      }
    } finally {
      tmp.delete();
    }
  }

  /**
   * Moves {@code tmp} over {@code target} without a moment in which neither exists: atomic where
   * the file system can, else a replacing move. Deleting the target first loses it if the machine
   * stops in between.
   *
   * @param tmp the complete new file, in the same folder as {@code target}
   * @param target the file to replace, or to create
   * @throws IOException if {@code target} could not be replaced; on Windows also while it is open
   */
  public static void replace(Path tmp, Path target) throws IOException {
    try {
      Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    } catch (AtomicMoveNotSupportedException notAtomic) {
      Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
    }
  }

  /**
   * Makes the empty {@code tmp} with the permissions of {@code target}, before anything is in it:
   * the settings and the identity hold secrets that a private file must not show for a moment.
   */
  private static void createLike(Path target, Path tmp) throws IOException {
    PosixFileAttributeView view =
        Files.exists(target)
            ? Files.getFileAttributeView(target, PosixFileAttributeView.class)
            : null;
    if (view == null) {
      return; // a new file, or Windows, where the folder's permissions apply
    }
    Set<PosixFilePermission> permissions = EnumSet.noneOf(PosixFilePermission.class);
    permissions.addAll(view.readAttributes().permissions());
    // FrostWire has to write it now and read it later.
    permissions.add(PosixFilePermission.OWNER_READ);
    permissions.add(PosixFilePermission.OWNER_WRITE);
    Files.deleteIfExists(tmp);
    Files.createFile(tmp, PosixFilePermissions.asFileAttribute(permissions));
    if (!Files.getPosixFilePermissions(tmp).equals(permissions)) {
      try {
        Files.setPosixFilePermissions(tmp, permissions);
      } catch (IOException ignored) {
        // Memory cards have fixed permissions. The file is never more open than asked for.
      }
    }
  }

  /** Not through a channel: those refuse to write on an interrupted thread. */
  private static void writeInPlace(File file, byte[] bytes, boolean sync) throws IOException {
    try (FileOutputStream out = new FileOutputStream(file)) {
      out.write(bytes);
      if (sync) {
        out.getFD().sync();
      }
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
