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
 * Audio sample entry inside {@code stsd}: the 8 bytes of {@link SampleEntry} fields followed by 20
 * bytes of audio fields, then child boxes such as {@code esds}. Its type is the codec four-
 * character code (for example {@code mp4a}).
 *
 * @author gubatron
 * @author aldenml
 */
public final class AudioSampleEntry extends SampleEntry {
  /** Two reserved 32-bit words (zero). */
  protected final int[] reserved1;

  /** Number of audio channels (2 for stereo). */
  protected short channelcount;

  /** Bits per sample (16 normally). */
  protected short samplesize;

  /** Pre-defined field of the specification, zero. */
  protected short pre_defined;

  /** Reserved 16-bit field, zero. */
  protected short reserved2;

  /** Sample rate as 16.16 fixed point: the rate in Hz is in the upper 16 bits. */
  protected int samplerate;

  AudioSampleEntry(int codingname) {
    super(codingname);
    reserved1 = new int[2];
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, 20, buf);
    IO.get(buf, reserved1);
    channelcount = buf.getShort();
    samplesize = buf.getShort();
    pre_defined = buf.getShort();
    reserved2 = buf.getShort();
    samplerate = buf.getInt();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    IO.put(buf, reserved1);
    buf.putShort(channelcount);
    buf.putShort(samplesize);
    buf.putShort(pre_defined);
    buf.putShort(reserved2);
    buf.putInt(samplerate);
    IO.write(ch, 20, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 8; // sample entry
    s += 20;
    s += ContainerBox.length(boxes);
    length(s);
  }
}
