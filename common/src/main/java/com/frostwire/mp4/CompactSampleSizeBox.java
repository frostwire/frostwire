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
 * Compact sample size table ({@code stz2}): per-sample sizes stored in 8 or 16 bits instead of the
 * 32 bits of {@code stsz}. 4-bit fields are valid in the format but rejected on read.
 *
 * @author gubatron
 * @author aldenml
 */
public final class CompactSampleSizeBox extends FullBox {
  /** Three reserved bytes (zero). */
  protected final byte[] reserved;

  /**
   * Bits used by each entry: 8 or 16 are supported (4 is valid in the format but unsupported here).
   */
  protected byte field_size;

  /** Number of samples, which is also the number of entries. */
  protected int sample_count;

  /** The size of each sample, in sample order. */
  protected Entry[] entries;

  CompactSampleSizeBox() {
    super(stz2);
    reserved = new byte[3];
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 8, buf);
    buf.get(reserved);
    field_size = buf.get();
    // 4-bit sizes are valid but not supported; anything else is a bad file.
    if (field_size != 8 && field_size != 16) {
      throw new IOException("Unsupported stz2 field size " + field_size);
    }
    sample_count = entryCount(ch, buf.getInt(), field_size / 8);
    entries = new Entry[sample_count];
    for (int i = 0; i < sample_count; i++) {
      Entry e = new Entry();
      switch (field_size) {
        case 4:
          throw new UnsupportedOperationException();
        case 8:
          IO.read(ch, 1, buf);
          e.entry_size = buf.get() & 0xFF;
          break;
        case 16:
          IO.read(ch, 2, buf);
          e.entry_size = buf.getShort() & 0xFFFF;
          break;
      }
      entries[i] = e;
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.put(reserved);
    buf.put(field_size);
    buf.putInt(sample_count);
    IO.write(ch, 8, buf);
    for (int i = 0; i < sample_count; i++) {
      Entry e = entries[i];
      switch (field_size) {
        case 4:
          throw new UnsupportedOperationException();
        case 8:
          buf.put((byte) e.entry_size);
          IO.write(ch, 1, buf);
          break;
        case 16:
          buf.putShort((short) e.entry_size);
          IO.write(ch, 2, buf);
          break;
      }
    }
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 8;
    s += ((long) sample_count * field_size + 7) / 8; // field_size is in bits
    length(s);
  }

  /** One sample size. */
  public static final class Entry {
    /** Sample size in bytes, unsigned 8 or 16 bits as declared by {@code field_size}. */
    public int entry_size; // unsigned 8 or 16 bits
  }
}
