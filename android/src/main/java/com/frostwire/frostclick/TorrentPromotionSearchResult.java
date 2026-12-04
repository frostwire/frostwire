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

package com.frostwire.frostclick;

import com.frostwire.licenses.License;
import com.frostwire.licenses.Licenses;
import com.frostwire.search.torrent.TorrentSearchResult;
import org.apache.commons.io.FilenameUtils;

/**
 * Presents a torrent {@link Slide} as a search result, so a promoted torrent can appear among the
 * search results with vendor name FrostClick. It has no hash, thumbnail, license or seed count.
 *
 * @author gubatron
 * @author aldenml
 */
public class TorrentPromotionSearchResult implements TorrentSearchResult {

  private static final String FROSTCLICK_VENDOR = "FrostClick";
  private int uid = -1;
  private final Slide slide;
  private final long creationTime;

  /**
   * Wraps a promotion; the creation time is taken now.
   *
   * @param slide the torrent promotion, must not be null
   */
  public TorrentPromotionSearchResult(Slide slide) {
    this.slide = slide;
    this.creationTime = System.currentTimeMillis();
  }

  /**
   * Returns the slide title as the name shown in the results.
   *
   * @return the slide's title
   */
  public String getDisplayName() {
    return slide.title;
  }

  @Override
  public long getSize() {
    return slide.size;
  }

  @Override
  public String getFilename() {
    return FilenameUtils.getName(slide.torrent);
  }

  @Override
  public long getCreationTime() {
    return creationTime;
  }

  @Override
  public String getHash() {
    return null;
  }

  @Override
  public String getDetailsUrl() {
    return slide.clickURL;
  }

  @Override
  public String getTorrentUrl() {
    return slide.torrent;
  }

  @Override
  public String getReferrerUrl() {
    return slide.clickURL;
  }

  @Override
  public String getSource() {
    return FROSTCLICK_VENDOR;
  }

  @Override
  public int getSeeds() {
    return -1;
  }

  @Override
  public License getLicense() {
    return Licenses.UNKNOWN;
  }

  @Override
  public String getThumbnailUrl() {
    return null;
  }
}
