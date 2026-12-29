/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * A file name that one download holds before it has written the file, so that no other download
 * picks it. Checking only the disk gave two unfinished downloads of the same name the same files:
 * they wrote over each other, and canceling one deleted what the other had finished.
 *
 * <p>The name is held until {@link #release()}, or until this object is garbage collected, so a
 * transfer that is dropped without ending can't hold its name forever. Names are compared ignoring
 * case, as the file systems of Windows, macOS and Android do. All methods are thread-safe, and only
 * {@link #reserve} can wait for the disk.
 */
public final class ReservedFile {
  /** The longest path that is safe on every system we run on. */
  private static final int MAX_PATH_LENGTH = 255;

  private static final Map<String, WeakReference<ReservedFile>> HELD = new HashMap<>();

  private final File file;
  private final String key;
  private volatile boolean held = true;

  private ReservedFile(File file, String key) {
    this.file = file;
    this.key = key;
  }

  /**
   * Holds the first name that no other download holds and that isn't taken. Checks the disk, so
   * call it off the UI thread.
   *
   * @param names the names to try, by number from 0 up; each number must give a different name, see
   *     {@link #numbered}
   * @param taken whether something else has the name already, for example a file on the disk
   */
  public static ReservedFile reserve(IntFunction<File> names, Predicate<File> taken) {
    synchronized (HELD) {
      HELD.values().removeIf(last -> last.get() == null);
      for (int number = 0; ; number++) {
        File file = names.apply(number);
        String key = file.getAbsolutePath().toLowerCase(Locale.ROOT);
        ReservedFile last = lastHolder(key);
        if ((last == null || !last.held) && !taken.test(file)) {
          ReservedFile reserved = new ReservedFile(file, key);
          HELD.put(key, new WeakReference<>(reserved));
          return reserved;
        }
      }
    }
  }

  /**
   * Returns the name for a number: {@code song.mp3} for 0, {@code song (1).mp3} for 1. A name that
   * is too long is shortened before the number, so different numbers always give different names.
   *
   * @param folder the folder of the file
   * @param name the wanted file name
   * @param maxBaseLength the most characters to keep before the number and the extension
   * @param number 0 for the name itself, or the number to add to it
   */
  public static File numbered(File folder, String name, int maxBaseLength, int number) {
    int dot = name.lastIndexOf('.');
    String base = dot < 0 ? name : name.substring(0, dot);
    String end = (number == 0 ? "" : " (" + number + ")") + (dot < 0 ? "" : name.substring(dot));
    int room = MAX_PATH_LENGTH - new File(folder, end).getAbsolutePath().length();
    int length = Math.min(base.length(), Math.max(0, Math.min(maxBaseLength, room)));
    return new File(folder, base.substring(0, length) + end);
  }

  /** The file whose name is held. */
  public File file() {
    return file;
  }

  /** Whether the name is still held, that is, whether {@link #release()} was not called yet. */
  public boolean isHeld() {
    return held;
  }

  /**
   * Whether no other download got the name after this one released it. If one did, a file with the
   * name belongs to that one.
   */
  public boolean isLastHolder() {
    synchronized (HELD) {
      return lastHolder(key) == this;
    }
  }

  /** Lets other downloads use the name. Does nothing the second time. */
  public void release() {
    held = false;
  }

  private static ReservedFile lastHolder(String key) {
    WeakReference<ReservedFile> last = HELD.get(key);
    return last == null ? null : last.get();
  }
}
