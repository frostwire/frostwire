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
 * Decoding time to sample table ({@code stts}): run-length coded durations of the samples, which
 * give every sample its decoding timestamp.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TimeToSampleBox extends FullBox {
  /** Number of runs. */
  protected int entry_count;

  /** The runs, in sample order. */
  protected Entry[] entries;

  TimeToSampleBox() {
    super(stts);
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

  /** A run of consecutive samples with the same duration. */
  public static final class Entry extends BoxEntry {
    /** Number of consecutive samples in the run. */
    public int sample_count;

    /** Duration of each sample of the run in media timescale units ({@code mdhd}). */
    public int sample_delta;

    @Override
    void get(ByteBuffer buf) {
      sample_count = buf.getInt();
      sample_delta = buf.getInt();
    }

    @Override
    void put(ByteBuffer buf) {
      buf.putInt(sample_count);
      buf.putInt(sample_delta);
    }
  }
}
