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

package com.frostwire.android.gui.transfers;

import com.frostwire.frostclick.Slide;
import com.frostwire.search.AbstractFileSearchResult;

/**
 * Adapts a promotion {@code Slide} to the search result interface so it can be downloaded over HTTP
 * like a regular result. Only the display name, size and HTTP URL come from the slide; filename,
 * source, details URL and creation time are unimplemented and return null or 0.
 *
 * @author gubatron
 * @author aldenml
 */
public class HttpSlideSearchResult extends AbstractFileSearchResult {

  private final Slide slide;

  /**
   * Creates the adapter.
   *
   * @param slide the promotion slide to wrap; must not be null
   */
  public HttpSlideSearchResult(Slide slide) {
    this.slide = slide;
  }

  @Override
  public String getDisplayName() {
    return slide.title;
  }

  @Override
  public long getSize() {
    return slide.size;
  }

  /** Returns the slide's direct HTTP download URL. */
  public String getHttpUrl() {
    return slide.httpDownloadURL;
  }

  /**
   * Returns true if the downloaded file is an archive that should be uncompressed after the
   * download (the slide's {@code uncompress} flag).
   */
  public boolean isCompressed() {
    return slide.uncompress;
  }

  @Override
  public String getFilename() {
    // TODO Auto-generated method stub
    return null;
  }

  @Override
  public String getSource() {
    // TODO Auto-generated method stub
    return null;
  }

  @Override
  public String getDetailsUrl() {
    // TODO Auto-generated method stub
    return null;
  }

  /** Returns the wrapped promotion slide. */
  public Slide slide() {
    return slide;
  }

  @Override
  public long getCreationTime() {
    // TODO Auto-generated method stub
    return 0;
  }
}
