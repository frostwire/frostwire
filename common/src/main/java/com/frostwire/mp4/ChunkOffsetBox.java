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
 * Chunk offset table ({@code stco}): the absolute file offset of each chunk of a track's samples,
 * as 32-bit values. The sample-to-chunk table ({@code stsc}) says which samples live in which
 * chunk.
 *
 * @author gubatron
 * @author aldenml
 */
public final class ChunkOffsetBox extends FullBox {
  /** Number of chunk offsets in the table. */
  protected int entry_count;

  /**
   * The chunk offsets, in chunk order (the first chunk is index 0 here, chunk 1 in the
   * specification).
   */
  protected Entry[] entries;

  ChunkOffsetBox() {
    super(stco);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 4, buf);
    entry_count = entryCount(ch, buf.getInt(), 4);
    entries = new Entry[entry_count];
    for (int i = 0; i < entry_count; i++) {
      Entry e = new Entry();
      IO.read(ch, 4, buf);
      e.get(buf);
      entries[i] = e;
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putInt(entry_count);
    IO.write(ch, 4, buf);
    IsoMedia.write(ch, entry_count, 4, entries, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 4; // entry_count
    s += entry_count * 4;
    length(s);
  }

  /** One chunk offset. */
  public static final class Entry extends BoxEntry {
    /**
     * Absolute offset in bytes, from the start of the file, of the chunk's first byte; treated as
     * signed, so offsets above 2 GiB read as negative.
     */
    public int chunk_offset;

    @Override
    void get(ByteBuffer buf) {
      chunk_offset = buf.getInt();
    }

    @Override
    void put(ByteBuffer buf) {
      buf.putInt(chunk_offset);
    }
  }
}
