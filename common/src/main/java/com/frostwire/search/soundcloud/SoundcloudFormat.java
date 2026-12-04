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

/**
 * Delivery format of a SoundCloud transcoding, deserialized from the {@code format} object of the
 * API.
 */
public class SoundcloudFormat {
  /**
   * Delivery protocol; the code recognizes {@code progressive} (direct MP3) and {@code hls}
   * (segmented playlist).
   */
  public String protocol;

  /**
   * MIME type of the audio, possibly with parameters (for example {@code audio/mp4;
   * codecs="mp4a.40.2"}); only {@code audio/mp4} HLS transcodings are accepted.
   */
  public String mime_type;
}
