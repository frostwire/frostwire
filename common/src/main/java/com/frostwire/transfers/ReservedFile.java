/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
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

  /** The longest name in UTF-8, which is what the file systems of Linux and Android count. */
  private static final int MAX_NAME_BYTES = 255;

  /** What a finished name leaves free for the names made from it, like {@code .incomplete}. */
  private static final int BYTES_FOR_MARKS = 13;

  /** The most characters of an extension with its dot; more is a title with a dot in it. */
  private static final int MAX_EXTENSION_LENGTH = 16;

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
   * It fits every system we run on, in characters and in bytes.
   *
   * @param folder the folder of the file
   * @param name the wanted file name
   * @param maxBaseLength the most characters to keep before the number and the extension
   * @param number 0 for the name itself, or the number to add to it
   */
  public static File numbered(File folder, String name, int maxBaseLength, int number) {
    int dot = extensionStart(name);
    return fitted(
        folder,
        name.substring(0, dot),
        mark(number) + name.substring(dot),
        maxBaseLength,
        MAX_NAME_BYTES - BYTES_FOR_MARKS);
  }

  /**
   * Returns the name of the unfinished file for a finished one: {@code song.incomplete.mp3}, or
   * {@code song.incomplete (1).mp3} for 1. The mark always stays. For 0, a name that {@link
   * #numbered} gave is only cut again if the path is too long, so that two finished names have two
   * unfinished files.
   *
   * @param folder the folder of the unfinished file
   * @param name the name of the finished file
   * @param mark what to put before the extension
   * @param number 0 for the name itself, or the number to add to it
   */
  public static File unfinished(File folder, String name, String mark, int number) {
    int dot = extensionStart(name);
    return fitted(
        folder,
        name.substring(0, dot),
        mark + mark(number) + name.substring(dot),
        Integer.MAX_VALUE,
        MAX_NAME_BYTES);
  }

  private static String mark(int number) {
    return number == 0 ? "" : " (" + number + ")";
  }

  private static int extensionStart(String name) {
    int dot = name.lastIndexOf('.');
    return dot < 0 || name.length() - dot > MAX_EXTENSION_LENGTH ? name.length() : dot;
  }

  /** Cuts {@code base} so that it fits in the folder together with {@code end}. */
  private static File fitted(File folder, String base, String end, int maxLength, int maxBytes) {
    int room = MAX_PATH_LENGTH - folder.getAbsolutePath().length() - 1 - end.length();
    int bytes = maxBytes - end.getBytes(StandardCharsets.UTF_8).length;
    return new File(folder, start(base, Math.min(maxLength, room), bytes) + end);
  }

  /** The longest start of {@code text} within both limits, with no half of a surrogate pair. */
  private static String start(String text, int maxLength, int maxBytes) {
    int length = 0;
    int bytes = 0;
    while (length < text.length()) {
      int point = text.codePointAt(length);
      bytes += point < 0x80 ? 1 : point < 0x800 ? 2 : point < 0x10000 ? 3 : 4;
      int next = length + Character.charCount(point);
      if (next > maxLength || bytes > maxBytes) {
        break;
      }
      length = next;
    }
    return text.substring(0, length);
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
