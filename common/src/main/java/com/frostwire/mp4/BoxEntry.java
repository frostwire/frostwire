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

package com.frostwire.mp4;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Base class for the fixed-size records (entries) of table boxes such as {@code stco} or {@code
 * stts}; subclasses read and write themselves from a byte buffer so {@link IsoMedia} can bulk-
 * transfer the table.
 *
 * @author gubatron
 * @author aldenml
 */
public class BoxEntry {
  void get(ByteBuffer buf) throws IOException {
    throw new UnsupportedOperationException();
  }

  void put(ByteBuffer buf) throws IOException {
    throw new UnsupportedOperationException();
  }
}
