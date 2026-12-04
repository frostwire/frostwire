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

package com.limegroup.gnutella.gui.tables;

import com.limegroup.gnutella.gui.GUIUtils;

/**
 * Wrapper class that holds on to the size of a file, in bytes, so that we don't have to read it
 * from disk every time while sorting.
 */
public final class SizeHolder implements Comparable<SizeHolder> {
  /** Variable for the string representation of the file size. */
  private final String _string;

  /** Variable for the size of the file in bytes, or -1 when unknown. */
  private final double _size;

  /**
   * The constructor sets the size and string variables, creating a human-readable string with
   * {@code GUIUtils.getBytesInHuman}, followed by {@code moreInfo}.
   *
   * @param size the size in bytes; a negative value means unknown and displays as "--"
   * @param moreInfo text appended to the formatted size, such as a note that the size is partial
   */
  public SizeHolder(double size, String moreInfo) {
    if (size >= 0) {
      _string = GUIUtils.getBytesInHuman(size) + moreInfo;
      _size = size;
    } else {
      _string = "--";
      _size = -1;
    }
  }

  /**
   * Creates a holder for a size with no extra text.
   *
   * @param size the size in bytes, or a negative value for unknown, which displays as "--"
   */
  public SizeHolder(double size) {
    this(size, "");
  }

  /** Orders holders by numeric size, so an unknown (negative) size sorts before any known size. */
  public int compareTo(SizeHolder o) {
    double otherSize = o.getSize();
    if (_size > otherSize) return 1;
    else if (_size < otherSize) return -1;
    else return 0;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (!(o instanceof SizeHolder)) {
      return false;
    }
    SizeHolder other = (SizeHolder) o;
    return Double.compare(_size, other._size) == 0 && _string.equals(other._string);
  }

  @Override
  public int hashCode() {
    int result = Double.hashCode(_size);
    result = 31 * result + _string.hashCode();
    return result;
  }

  /**
   * Returns the size in human-readable units (KB, MB, GB, TB) followed by the extra text given at
   * construction, or "--" when unknown.
   *
   * @return the formatted string representing the size
   */
  public String toString() {
    return _string;
  }

  /**
   * Returns the size of the file in bytes.
   *
   * @return the size in bytes, or -1 when unknown
   */
  public double getSize() {
    return _size;
  }
}
