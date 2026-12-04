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
 * Movie fragment header ({@code mfhd}): carries the fragment's sequence number.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MovieFragmentHeaderBox extends FullBox {
  /**
   * Ordinal of the fragment, starting at 1 and increasing by one for each fragment in file order.
   */
  protected int sequence_number;

  MovieFragmentHeaderBox() {
    super(mfhd);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 4, buf);
    sequence_number = buf.getInt();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putInt(sequence_number);
    IO.write(ch, 4, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 4; // sequence_number
    length(s);
  }
}
