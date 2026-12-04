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
 * Handler reference ({@code hdlr}): declares the kind of media a track carries (its {@code
 * handler_type}, e.g. {@code soun} for audio or {@code vide} for video) and a human-readable name.
 *
 * @author gubatron
 * @author aldenml
 */
public final class HandlerBox extends FullBox {
  /** Three reserved 32-bit words (zero). */
  protected final int[] reserved;

  /** Pre-defined field of the specification, zero. */
  protected int pre_defined;

  /** Four-character code of the media handler, e.g. {@code soun}, {@code vide} or {@code hint}. */
  protected int handler_type;

  /** The handler name in UTF-8, without the terminating NUL; empty when absent. */
  protected byte[] name;

  HandlerBox() {
    super(hdlr);
    reserved = new int[3];
    name = new byte[0];
  }

  /** Returns the handler name as text; empty when there is none. */
  public String name() {
    return Utf8.convert(name);
  }

  /**
   * Sets the handler name written as a NUL-terminated UTF-8 string.
   *
   * @param value the name; null stores an empty name
   */
  public void name(String value) {
    name = value != null ? Utf8.convert(value) : new byte[0];
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    int len = payloadLength(4);
    IO.read(ch, len, buf);
    pre_defined = buf.getInt();
    handler_type = buf.getInt();
    IO.get(buf, reserved);
    if (buf.remaining() > 0) {
      name = IO.str(buf);
    }
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putInt(pre_defined);
    buf.putInt(handler_type);
    IO.put(buf, reserved);
    buf.put(name);
    buf.put((byte) 0);
    IO.write(ch, buf.position(), buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 20;
    s += name.length + 1;
    length(s);
  }
}
