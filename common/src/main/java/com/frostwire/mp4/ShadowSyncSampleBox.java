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
 * Shadow sync sample table ({@code stsh}): alternative sync samples that can replace a given non-
 * sync sample when seeking.
 *
 * @author gubatron
 * @author aldenml
 */
public final class ShadowSyncSampleBox extends FullBox {
  /** Number of entries. */
  protected int entry_count;

  /** The entries, in increasing shadowed sample number. */
  protected Entry[] entries;

  ShadowSyncSampleBox() {
    super(stsh);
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

  /** One shadow sync association. */
  public static final class Entry extends BoxEntry {
    /** 1-based number of the sample that has a shadow. */
    public int shadowed_sample_number;

    /** 1-based number of the sync sample that can stand in for it. */
    public int sync_sample_number;

    @Override
    void get(ByteBuffer buf) {
      shadowed_sample_number = buf.getInt();
      sync_sample_number = buf.getInt();
    }

    @Override
    void put(ByteBuffer buf) {
      buf.putInt(shadowed_sample_number);
      buf.putInt(sync_sample_number);
    }
  }
}
