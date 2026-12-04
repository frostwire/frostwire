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
 * A box that starts with a 1-byte version and 24-bit flags before its own fields (ISO/IEC 14496-12
 * section 4.2).
 *
 * @author gubatron
 * @author aldenml
 */
public class FullBox extends Box {
  /**
   * Box version; selects between 32-bit and 64-bit field layouts in some boxes (0 or 1 for the
   * boxes here).
   */
  protected byte version;

  /** The 24-bit flags field, in the low 24 bits of the int. */
  protected int flags;

  FullBox(int type) {
    super(type);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    IO.read(ch, 4, buf);
    int n = buf.getInt();
    version = Bits.int3(n);
    flags = Bits.int32((byte) 0, Bits.int2(n), Bits.int1(n), Bits.int0(n));
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    int n = Bits.int32(version, Bits.int2(flags), Bits.int1(flags), Bits.int0(flags));
    buf.putInt(n);
    IO.write(ch, 4, buf);
  }
}
