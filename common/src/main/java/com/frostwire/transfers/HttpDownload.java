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

package com.frostwire.transfers;

/**
 * A plain HTTP download of one file. After the data is received it moves the temporary file to the
 * data directory and completes.
 *
 * @author gubatron
 * @author aldenml
 */
public class HttpDownload extends BaseHttpDownload {
  /**
   * Creates the download; call {@link #start()} to begin.
   *
   * @param info what to download, see {@link BaseHttpDownload.Info}
   */
  public HttpDownload(Info info) {
    super(info);
  }

  /**
   * Starts the download asynchronously, from the beginning and with the request headers of the
   * {@code Info}; returns at once.
   */
  public void start() {
    super.start(info.url(), tempPath, false, info.httpHeaders());
  }

  @Override
  protected void onFinishing() {
    if (isComplete()) {
      return; // removed while a subclass was working on the file
    }
    moveAndComplete(tempPath, freeSavePath());
  }

  /** Returns the URL being downloaded. */
  public String getDownloadUrl() {
    return info.url();
  }
}
