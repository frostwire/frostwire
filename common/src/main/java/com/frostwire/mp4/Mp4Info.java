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

/**
 * Brand and descriptive metadata that {@link Mp4Demuxer} writes into the MP4 it produces; create it
 * with {@link #audio} or {@link #avc}.
 *
 * @author gubatron
 * @author aldenml
 */
public final class Mp4Info {
  /**
   * Major brand written to {@code ftyp}, a four-character code from the constants of {@link Box}.
   */
  public int majorBrand;

  /** Compatible brands written to {@code ftyp}, four-character codes from {@link Box}. */
  public int[] compatibleBrands;

  /** Track title for the {@code ©nam} item; null to omit. */
  public String title;

  /** Artist for the {@code ©ART} and {@code aART} items; null to omit. */
  public String author;

  /** Album for the {@code ©alb} item; null to omit. */
  public String album;

  /** Cover art as encoded JPEG bytes for the {@code covr} item; null to omit. */
  public byte[] jpg;

  Mp4Info() {}

  /**
   * Creates the description for an audio-only file: brand {@code M4A } with compatible brands
   * {@code M4A }, {@code mp42}, {@code isom} and a zero brand.
   *
   * @param title song title, or null
   * @param author artist, or null
   * @param album album name, or null
   * @param jpg cover image as JPEG bytes, or null
   * @return the new description
   */
  public static Mp4Info audio(String title, String author, String album, byte[] jpg) {
    Mp4Info inf = new Mp4Info();
    inf.majorBrand = Box.M4A_;
    inf.compatibleBrands = new int[] {Box.M4A_, Box.mp42, Box.isom, Box.zero};
    inf.fill(title, author, album, jpg);
    return inf;
  }

  /**
   * Creates the description for an H.264 video file: brand {@code MP4 } with compatible brands
   * {@code iso6}, {@code avc1}, {@code mp41} and a zero brand.
   *
   * @param title title, or null
   * @param author artist or channel, or null
   * @param album album name, or null
   * @param jpg cover image as JPEG bytes, or null
   * @return the new description
   */
  public static Mp4Info avc(String title, String author, String album, byte[] jpg) {
    Mp4Info inf = new Mp4Info();
    inf.majorBrand = Box.MP4_;
    inf.compatibleBrands = new int[] {Box.iso6, Box.avc1, Box.mp41, Box.zero};
    inf.fill(title, author, album, jpg);
    return inf;
  }

  private void fill(String title, String author, String album, byte[] jpg) {
    this.title = title;
    this.author = author;
    this.album = album;
    this.jpg = jpg;
  }
}
