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

package com.frostwire.search.soundcloud;

/** One encoding of a SoundCloud track's audio as listed in {@code media.transcodings}. */
public class SoundcloudTranscodings {
  /**
   * Resolver URL; requesting it (with client id and authorization) returns JSON with the real media
   * URL.
   */
  public String url;

  /** SoundCloud's name of the encoding preset (for example the codec and bitrate label). */
  public String preset;

  /** Duration of this encoding in milliseconds. */
  public int duration;

  /** Protocol and MIME type of this encoding. */
  public SoundcloudFormat format;

  /** SoundCloud's quality label of the encoding (for example {@code sq}). */
  public String quality;

  /**
   * True when this encoding is only a short preview of the track; snipped transcodings are not
   * used.
   */
  public boolean snipped;
}
