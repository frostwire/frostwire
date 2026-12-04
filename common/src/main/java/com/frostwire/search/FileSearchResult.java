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

package com.frostwire.search;

/**
 * A search result that stands for one file, with a file name and a size.
 *
 * @author gubatron
 * @author aldenml
 */
public interface FileSearchResult extends SearchResult {
  /** Value of {@link #getSize()} when the source did not report a size. */
  long UNKNOWN_SIZE = -1;

  /** Returns the name of the file, including its extension when known. */
  String getFilename();

  /** Returns the size of the file in bytes, or {@link #UNKNOWN_SIZE} when not known. */
  long getSize();
}
