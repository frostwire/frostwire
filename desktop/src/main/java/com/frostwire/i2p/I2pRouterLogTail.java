/*
 *     Created by Angel Leon (@gubatron)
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

package com.frostwire.i2p;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Follows the log file of the built-in I2P router (the router writes {@code log-router-N.txt} in
 * its folder) and hands over the lines added since the last poll, so the I2P console shows what the
 * router itself says, not only what FrostWire says about it. The first poll starts at the end of
 * the file: it reports what happens from now on, not the history of earlier runs.
 */
final class I2pRouterLogTail {
  /** Most bytes read in one poll; a flood is cut to its newest part. */
  static final int MAX_READ = 256 * 1024;

  private final File dir;
  private File current;
  private long offset = -1;

  I2pRouterLogTail(File dir) {
    this.dir = dir;
  }

  /** The lines the router logged since the previous call; empty when there is nothing new. */
  synchronized List<String> poll() {
    File newest = newestLog();
    if (newest == null) {
      return List.of();
    }
    long length = newest.length();
    if (!newest.equals(current)) {
      // A new file (the router rotated its log, or this is the first look): from its start if it
      // replaced one we followed, from its end the very first time.
      boolean first = current == null;
      current = newest;
      offset = first ? length : 0;
    }
    if (length < offset) {
      offset = 0; // truncated
    }
    if (length == offset) {
      return List.of();
    }
    long from = Math.max(offset, length - MAX_READ);
    byte[] bytes = new byte[(int) (length - from)];
    try (RandomAccessFile f = new RandomAccessFile(newest, "r")) {
      f.seek(from);
      f.readFully(bytes);
    } catch (IOException e) {
      return List.of();
    }
    String text = new String(bytes, StandardCharsets.UTF_8);
    int lastBreak = text.lastIndexOf('\n');
    if (lastBreak < 0) {
      return List.of(); // a line still being written: wait for its end
    }
    offset = from + text.substring(0, lastBreak + 1).getBytes(StandardCharsets.UTF_8).length;
    List<String> lines = new ArrayList<>();
    for (String line : text.substring(0, lastBreak).split("\r?\n")) {
      if (!line.isBlank()) {
        lines.add(line);
      }
    }
    return lines;
  }

  private File newestLog() {
    File[] logs =
        dir.listFiles((d, name) -> name.startsWith("log-router-") && name.endsWith(".txt"));
    if (logs == null || logs.length == 0) {
      return null;
    }
    return Arrays.stream(logs).max(Comparator.comparingLong(File::lastModified)).orElse(null);
  }

  /** The level of a router log line: the router writes ERROR, CRIT, WARN, INFO, DEBUG in it. */
  static I2pEventLog.Level levelOf(String line) {
    if (line.contains(" ERROR ") || line.contains(" CRIT ")) {
      return I2pEventLog.Level.ERROR;
    }
    if (line.contains(" WARN ")) {
      return I2pEventLog.Level.WARN;
    }
    return I2pEventLog.Level.INFO;
  }
}
