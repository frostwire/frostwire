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
 * The {@code data} atom header shared by every iTunes metadata item: a 16-byte header (atom length,
 * the four characters {@code data}, a type indicator, country and language codes) followed by the
 * item's payload, which subclasses read and write. Unlike other boxes, this header sits inside the
 * item box, not in a box of its own.
 *
 * @author gubatron
 * @author aldenml
 */
public class AppleDataBox extends Box {
  /** Length in bytes of the nested data atom: the 16-byte header plus the payload. */
  protected int dataLength;

  /** The four-character code of the nested atom, always {@code data} for well-formed files. */
  protected int data4cc;

  /**
   * Type indicator of the payload: 1 for UTF-8 text, 13 for JPEG, 14 for PNG; {@link
   * AppleIntegerBox} uses 15 for integers.
   */
  protected int dataType;

  /** Country code of the payload; 0 means not localized. */
  protected short dataCountry;

  /** Language code of the payload; 0 means not localized. */
  protected short dataLanguage;

  AppleDataBox(int type) {
    super(type);
    data4cc = data;
  }

  /**
   * Returns the type indicator of the payload; see the {@code dataType} field for the values this
   * package uses.
   */
  public final int dataType() {
    return dataType;
  }

  /**
   * Sets the type indicator written in the data atom header.
   *
   * @param value the new indicator, e.g. 1 for UTF-8 text
   */
  public final void dataType(int value) {
    dataType = value;
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    IO.read(ch, 16, buf);
    dataLength = buf.getInt();
    data4cc = buf.getInt();
    dataType = buf.getInt();
    dataCountry = buf.getShort();
    dataLanguage = buf.getShort();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    buf.putInt(dataLength);
    buf.putInt(data4cc);
    buf.putInt(dataType);
    buf.putShort(dataCountry);
    buf.putShort(dataLanguage);
    IO.write(ch, 16, buf);
  }
}
