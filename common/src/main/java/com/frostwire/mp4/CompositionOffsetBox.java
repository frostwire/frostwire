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
 * Composition time offset table ({@code ctts}): run-length encoded differences between a sample's
 * composition (display) time and its decoding time, needed for video with reordered frames.
 *
 * @author gubatron
 * @author aldenml
 */
public final class CompositionOffsetBox extends FullBox {
  /** Number of runs in the table. */
  protected int entry_count;

  /** The runs, in sample order. */
  protected Entry[] entries;

  CompositionOffsetBox() {
    super(ctts);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 4, buf);
    entry_count = entryCount(ch, buf.getInt(), 8);
    entries = new Entry[entry_count];
    for (int i = 0; i < entry_count; i++) {
      Entry e = new Entry();
      IO.read(ch, 8, buf);
      e.get(buf);
      entries[i] = e;
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putInt(entry_count);
    IO.write(ch, 4, buf);
    IsoMedia.write(ch, entry_count, 8, entries, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 4; // entry_count
    s += entry_count * 8;
    length(s);
  }

  /** A run of consecutive samples sharing one composition offset. */
  public static final class Entry extends BoxEntry {
    /** Number of consecutive samples in the run. */
    public int sample_count;

    /**
     * Offset, in media timescale units, added to the decoding time to get the composition time of
     * each sample of the run.
     */
    public int sample_offset;

    @Override
    void get(ByteBuffer buf) {
      sample_count = buf.getInt();
      sample_offset = buf.getInt();
    }

    @Override
    void put(ByteBuffer buf) {
      buf.putInt(sample_count);
      buf.putInt(sample_offset);
    }
  }
}
