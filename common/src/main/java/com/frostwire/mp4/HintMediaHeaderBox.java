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
 * Hint media header ({@code hmhd}) of a hint track: protocol data unit sizes and bit rates for
 * streaming (RTP) hints.
 *
 * @author gubatron
 * @author aldenml
 */
public final class HintMediaHeaderBox extends FullBox {
  /** Size in bytes of the largest protocol data unit. */
  protected short maxPDUsize;

  /** Average size in bytes of the protocol data units over the track. */
  protected short avgPDUsize;

  /** Maximum rate in bits per second over any one-second window. */
  protected int maxbitrate;

  /** Average rate in bits per second over the whole track. */
  protected int avgbitrate;

  /** Reserved field, zero. */
  protected int reserved;

  HintMediaHeaderBox() {
    super(hmhd);
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 16, buf);
    maxPDUsize = buf.getShort();
    avgPDUsize = buf.getShort();
    maxbitrate = buf.getInt();
    avgbitrate = buf.getInt();
    reserved = buf.getInt();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    buf.putShort(maxPDUsize);
    buf.putShort(avgPDUsize);
    buf.putInt(maxbitrate);
    buf.putInt(avgbitrate);
    buf.putInt(reserved);
    IO.write(ch, 16, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 16;
    length(s);
  }
}
