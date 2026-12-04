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
 * Segment index ({@code sidx}) of a fragmented or DASH MP4: the table of byte ranges and durations
 * of its segments, kept here as uninterpreted bytes.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SegmentIndexBox extends FullBox {
  /** The raw bytes that follow the version and flags. */
  protected byte[] data;

  SegmentIndexBox() {
    super(sidx);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    int len = payloadLength(4);
    IO.read(ch, len, buf);
    data = new byte[len];
    buf.get(data);
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.put(data);
    IO.write(ch, data.length, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += data.length;
    length(s);
  }
}
