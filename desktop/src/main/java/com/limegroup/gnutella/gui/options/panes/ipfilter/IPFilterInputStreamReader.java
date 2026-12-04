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

package com.limegroup.gnutella.gui.options.panes.ipfilter;

/**
 * Streams the ranges of one block-list file, one entry at a time, while exposing enough progress
 * information to drive an import progress bar. Implementations are not thread-safe; the import
 * reads from a single background thread.
 */
public interface IPFilterInputStreamReader {
  /**
   * Returns the next range in the file, skipping lines the format does not recognise.
   *
   * @return the next range, or null at the end of the file
   */
  IPRange readLine();

  /**
   * Returns how many characters of the file have been consumed so far, which the import compares
   * with the file size to estimate progress. Implementations differ on whether they count the line
   * terminators, so it is only approximate.
   */
  int bytesRead();

  /**
   * Returns the number of bytes the underlying stream can still deliver without blocking, or -1 on
   * an I/O error. The import loops while this is greater than zero.
   */
  int available();

  /** Releases the underlying file. Failures are printed, not thrown. */
  void close();
}
