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

package com.frostwire.util;

import java.io.File;

/** Simple wrapper for files or URLs to be played/opened */
public class MediaSource {
  private final File file;
  private final String url;

  /**
   * Creates a source for a local file.
   *
   * @param file the file to play or open
   */
  public MediaSource(File file) {
    this.file = file;
    this.url = null;
  }

  /**
   * Creates a source for a remote or other URL.
   *
   * @param url the address to play or open
   */
  public MediaSource(String url) {
    this.file = null;
    this.url = url;
  }

  /** Returns the local file, or null when this source is a URL. */
  public File getFile() {
    return file;
  }

  /** Returns the URL, or null when this source is a local file. */
  public String getURL() {
    return url;
  }
}
