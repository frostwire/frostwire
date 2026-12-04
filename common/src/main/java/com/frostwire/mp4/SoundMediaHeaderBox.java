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
 * Sound media header ({@code smhd}): its presence in {@code minf} marks the track as audio.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SoundMediaHeaderBox extends FullBox {
  /** Stereo balance as 8.8 fixed point: 0 is centre, -1.0 full left, 1.0 full right. */
  protected short balance;

  /** Reserved 16-bit field, zero. */
  protected short reserved;

  SoundMediaHeaderBox() {
    super(smhd);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 4, buf);
    balance = buf.getShort();
    reserved = buf.getShort();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putShort(balance);
    buf.putShort(reserved);
    IO.write(ch, 4, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 2; // balance
    s += 2; // reserved
    length(s);
  }
}
