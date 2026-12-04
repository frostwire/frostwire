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
 * Track header ({@code tkhd}): identity, timing, layering and display size of one track. Version 1
 * uses 64-bit times and duration, version 0 uses 32-bit ones. The low flag bits say whether the
 * track is enabled and used in the movie, preview and poster.
 *
 * @author gubatron
 * @author aldenml
 */
public final class TrackHeaderBox extends FullBox {
  /** Two reserved 32-bit words (zero). */
  protected final int[] reserved2;

  /** The 3x3 video transformation matrix as nine 32-bit values; the default is the identity. */
  protected final int[] matrix;

  /** Creation time in seconds since 1904-01-01 UTC. */
  protected long creation_time;

  /** Last modification time in seconds since 1904-01-01 UTC. */
  protected long modification_time;

  /** Reserved 32-bit field between the track id and the duration, zero. */
  protected int reserved1;

  /** Track duration in the movie timescale ({@code mvhd}) units. */
  protected long duration;

  /** Front-to-back ordering of video tracks; lower values are closer to the viewer. */
  protected short layer;

  /** Group of tracks that are alternatives of each other (such as languages); 0 means no group. */
  protected short alternate_group;

  /** Track volume as 8.8 fixed point: 0x0100 is full volume for audio, 0 for other tracks. */
  protected short volume;

  /** Reserved 16-bit field, zero. */
  protected short reserved3;

  /** Visual presentation width as 16.16 fixed point pixels; 0 for audio. */
  protected int width;

  /** Visual presentation height as 16.16 fixed point pixels; 0 for audio. */
  protected int height;

  private int track_ID;

  TrackHeaderBox() {
    super(tkhd);
    reserved2 = new int[2];
    matrix = new int[] {0x00010000, 0, 0, 0, 0x00010000, 0, 0, 0, 0x40000000};
  }

  /** Returns the track id, unique within the movie and never 0. */
  public int trackId() {
    return track_ID;
  }

  /**
   * Sets the track id.
   *
   * @param value the new id, unique within the movie
   */
  public void trackId(int value) {
    track_ID = value;
  }

  /** Tells whether the track is enabled (flag 0x1); disabled tracks are not played. */
  public boolean enabled() {
    return (flags & 0x1) == 0x1;
  }

  /**
   * Sets or clears the enabled flag (0x1).
   *
   * @param value true to enable the track
   */
  public void enabled(boolean value) {
    if (value) {
      flags = (flags | 0x1);
    } else {
      flags = (flags & ~0x1);
    }
  }

  /** Tells whether the track is used in the presentation (flag 0x2). */
  public boolean inMovie() {
    return (flags & 0x2) == 0x2;
  }

  /**
   * Sets or clears the in-movie flag (0x2).
   *
   * @param value true if the track is used when playing the movie
   */
  public void inMovie(boolean value) {
    if (value) {
      flags = (flags | 0x2);
    } else {
      flags = (flags & ~0x2);
    }
  }

  /** Tells whether the track is used when previewing the presentation (flag 0x4). */
  public boolean inPreview() {
    return (flags & 0x4) == 0x4;
  }

  /**
   * Sets or clears the in-preview flag (0x4).
   *
   * @param value true if the track is used in previews
   */
  public void inPreview(boolean value) {
    if (value) {
      flags = (flags | 0x4);
    } else {
      flags = (flags & ~0x4);
    }
  }

  /** Tells whether the track is used when showing the movie's poster (flag 0x8). */
  public boolean inPoster() {
    return (flags & 0x8) == 0x8;
  }

  /**
   * Sets or clears the in-poster flag (0x8).
   *
   * @param value true if the track is used for the poster
   */
  public void inPoster(boolean value) {
    if (value) {
      flags = (flags | 0x8);
    } else {
      flags = (flags & ~0x8);
    }
  }

  @Override
  void read(InputChannel ch, ByteBuffer buf) throws IOException {
    super.read(ch, buf);
    IO.read(ch, (version == 1 ? 32 : 20) + 60, buf);
    if (version == 1) {
      creation_time = buf.getLong();
      modification_time = buf.getLong();
      track_ID = buf.getInt();
      reserved1 = buf.getInt();
      duration = buf.getLong();
    } else { // version == 0
      creation_time = buf.getInt();
      modification_time = buf.getInt();
      track_ID = buf.getInt();
      reserved1 = buf.getInt();
      duration = buf.getInt();
    }
    IO.get(buf, reserved2);
    layer = buf.getShort();
    alternate_group = buf.getShort();
    volume = buf.getShort();
    reserved3 = buf.getShort();
    IO.get(buf, matrix);
    width = buf.getInt();
    height = buf.getInt();
  }

  @Override
  void write(OutputChannel ch, ByteBuffer buf) throws IOException {
    super.write(ch, buf);
    if (version == 1) {
      buf.putLong(creation_time);
      buf.putLong(modification_time);
      buf.putInt(track_ID);
      buf.putInt(reserved1);
      buf.putLong(duration);
    } else { // version == 0
      buf.putInt((int) creation_time);
      buf.putInt((int) modification_time);
      buf.putInt(track_ID);
      buf.putInt(reserved1);
      buf.putInt((int) duration);
    }
    IO.put(buf, reserved2);
    buf.putShort(layer);
    buf.putShort(alternate_group);
    buf.putShort(volume);
    buf.putShort(reserved3);
    IO.put(buf, matrix);
    buf.putInt(width);
    buf.putInt(height);
    IO.write(ch, (version == 1 ? 32 : 20) + 60, buf);
  }

  @Override
  void update() {
    long s = 0;
    s += 4; // full box
    s += 60;
    if (version == 1) {
      s += 32;
    } else { // version == 0
      s += 20;
    }
    length(s);
  }
}
