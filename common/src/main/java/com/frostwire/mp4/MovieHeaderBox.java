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
 * Movie header ({@code mvhd}): presentation-wide timing, playback rate and volume, a transformation
 * matrix and the next free track id. Version 1 uses 64-bit times and duration, version 0 uses
 * 32-bit ones.
 *
 * @author gubatron
 * @author aldenml
 */
public final class MovieHeaderBox extends FullBox {
  /** Two reserved 32-bit words (zero). */
  protected final int[] reserved2;

  /**
   * The 3x3 transformation matrix for the video as nine 32-bit values; the default is the identity
   * (0x00010000 on the diagonal in 16.16 fixed point and 0x40000000 in the last cell in 2.30 fixed
   * point).
   */
  protected final int[] matrix;

  /** Six pre-defined words of the specification, zero. */
  protected final int[] pre_defined;

  /** Creation time in seconds since 1904-01-01 UTC. */
  protected long creation_time;

  /** Last modification time in seconds since 1904-01-01 UTC. */
  protected long modification_time;

  /**
   * Time units per second for the whole movie; {@code duration} and edit list durations use these
   * units.
   */
  protected int timescale;

  /** Length of the longest track in {@code timescale} units. */
  protected long duration;

  /** Preferred playback rate as 16.16 fixed point; 0x00010000 is normal speed (the default). */
  protected int rate;

  /** Preferred playback volume as 8.8 fixed point; 0x0100 is full volume (the default). */
  protected short volume;

  /** Reserved 16-bit field, zero. */
  protected short reserved1;

  /** A track id greater than any in use, to be given to the next track added. */
  protected int next_track_ID;

  MovieHeaderBox() {
    super(mvhd);
    rate = 0x00010000;
    volume = 0x0100;
    reserved2 = new int[2];
    matrix = new int[] {0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000};
    pre_defined = new int[6];
  }

  /** Returns the movie timescale in units per second. */
  public int timescale() {
    return timescale;
  }

  /**
   * Sets the movie timescale.
   *
   * @param value time units per second
   */
  public void timescale(int value) {
    timescale = value;
  }

  /** Returns the movie duration in {@code timescale} units. */
  public long duration() {
    return duration;
  }

  /**
   * Sets the movie duration.
   *
   * @param value duration in {@code timescale} units
   */
  public void duration(long value) {
    duration = value;
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, (version == 1 ? 28 : 16) + 80, buf);
    if (version == 1) {
      creation_time = buf.getLong();
      modification_time = buf.getLong();
      timescale = buf.getInt();
      duration = buf.getLong();
    } else { // version == 0
      creation_time = buf.getInt();
      modification_time = buf.getInt();
      timescale = buf.getInt();
      duration = buf.getInt();
    }
    rate = buf.getInt();
    volume = buf.getShort();
    reserved1 = buf.getShort();
    IO.get(buf, reserved2);
    IO.get(buf, matrix);
    IO.get(buf, pre_defined);
    next_track_ID = buf.getInt();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    if (version == 1) {
      buf.putLong(creation_time);
      buf.putLong(modification_time);
      buf.putInt(timescale);
      buf.putLong(duration);
    } else { // version == 0
      buf.putInt((int) creation_time);
      buf.putInt((int) modification_time);
      buf.putInt(timescale);
      buf.putInt((int) duration);
    }
    buf.putInt(rate);
    buf.putShort(volume);
    buf.putShort(reserved1);
    IO.put(buf, reserved2);
    IO.put(buf, matrix);
    IO.put(buf, pre_defined);
    buf.putInt(next_track_ID);
    IO.write(ch, (version == 1 ? 28 : 16) + 80, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 80;
    if (version == 1) {
      s += 28;
    } else { // version == 0
      s += 16;
    }
    length(s);
  }
}
