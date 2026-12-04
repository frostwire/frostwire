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
 * An iTunes metadata item whose payload is a big-endian signed integer of 1 to 4 bytes (track kind,
 * genre id and similar). Sets data type 15 on creation.
 *
 * @author gubatron
 * @author aldenml
 */
public class AppleIntegerBox extends AppleDataBox {
  private byte[] value;

  AppleIntegerBox(int type) {
    super(type);
    dataType = 15;
  }

  /**
   * Returns the integer, sign-extended from the stored width (the low-order 4 bytes if more are
   * stored), or 0 when no value was read or set.
   */
  public int value() {
    if (value != null) {
      // big-endian two's complement, sign-extended from the payload width
      int start = Math.max(0, value.length - 4); // keep the low-order 4 bytes
      int v = start < value.length && value[start] < 0 ? -1 : 0;
      for (int i = start; i < value.length; i++) {
        v = (v << 8) | (value[i] & 0xFF);
      }
      return v;
    } else {
      return 0;
    }
  }

  /**
   * Stores the integer using the smallest of 1, 2, 3 or 4 big-endian bytes that holds it, and
   * updates the data atom length.
   *
   * @param value the signed value to store
   */
  public void value(int value) {
    if (value <= 127 && value >= -128) {
      this.value = new byte[] {Bits.int0(value)};
    } else if (value <= 32767 && value >= -32768) {
      this.value = new byte[] {Bits.int1(value), Bits.int0(value)};
    } else if (value <= 8388607 && value >= -8388608) {
      this.value = new byte[] {Bits.int2(value), Bits.int1(value), Bits.int0(value)};
    } else {
      this.value =
          new byte[] {Bits.int3(value), Bits.int2(value), Bits.int1(value), Bits.int0(value)};
    }
    dataLength = this.value.length + 16;
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    int len = payloadLength(16);
    if (len != 0) {
      IO.read(ch, len, buf);
      value = new byte[len];
      buf.get(value);
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    if (value != null) {
      buf.put(value);
      IO.write(ch, value.length, buf);
    }
  }

  @Override
  void update() {
    long s = 0;
    s += 16; // apple data box
    if (value != null) {
      s += value.length;
    }
    length(s);
  }
}
