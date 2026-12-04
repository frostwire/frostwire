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

package com.frostwire.search.internetarchive;

/**
 * One entry of the {@code files} map in an Archive.org item's JSON details page, deserialized by
 * Gson. All values are kept as the strings the service sends; unknown fields are ignored.
 *
 * @author gubatron
 * @author aldenml
 */
public class InternetArchiveFile {
  /**
   * Path of the file inside the item. It is not part of the JSON value: the crawler fills it from
   * the key of the {@code files} map after removing the leading slash.
   */
  public String filename;

  /**
   * Archive.org's {@code source} field: whether the file is the {@code original} upload or was
   * {@code derivative}ly generated from another file.
   */
  public String source;

  /**
   * File length in bytes as a decimal string, as sent by Archive.org; may be null or empty and is
   * parsed with {@code Long.parseLong} by the crawler.
   */
  public String size;

  /**
   * Archive.org's format label for the file (for example "VBR MP3" or "Metadata"). Files whose
   * format is "metadata" (any case) are skipped by the crawler.
   */
  public String format;

  /**
   * MD5 checksum of the file as a hexadecimal string, as reported by Archive.org; not used by
   * FrostWire.
   */
  public String md5;

  /**
   * Archive.org's file modification time, a Unix timestamp in seconds sent as a string; not used by
   * FrostWire.
   */
  public String mtime;

  /**
   * CRC-32 checksum of the file as a hexadecimal string, as reported by Archive.org; not used by
   * FrostWire.
   */
  public String crc32;

  /**
   * SHA-1 checksum of the file as a hexadecimal string, as reported by Archive.org; not used by
   * FrostWire.
   */
  public String sha1;

  /**
   * Archive.org's {@code length} field, which for audio and video files is the playing time
   * (seconds or a clock string, as the service sends it); not used by FrostWire.
   */
  public String length;
}
