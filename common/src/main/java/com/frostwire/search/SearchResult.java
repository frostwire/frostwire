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

package com.frostwire.search;

import com.frostwire.licenses.License;

/**
 * One row of a search: what to show (name, source, thumbnail, license, date) and where to read
 * more. Subtypes add what is needed to download or play it, see {@link FileSearchResult}, {@link
 * HttpSearchResult} and {@link StreamableSearchResult}.
 *
 * @author gubatron
 * @author aldenml
 */
public interface SearchResult {
  /** Returns the title shown to the user in the results table. */
  String getDisplayName();

  /** Returns the URL of the page that describes this result on its source site. */
  String getDetailsUrl();

  /**
   * Returns when the content was published, in milliseconds since the epoch, or {@code -1} when the
   * source does not say.
   */
  long getCreationTime();

  /**
   * Returns the name of the engine or site that produced this result, such as {@code "TPB"} or
   * {@code "Archive.org"}.
   */
  String getSource();

  /** Returns the content license reported by the source; {@code Licenses.UNKNOWN} when none. */
  License getLicense();

  /** Returns the URL of a preview image, or null when the source has none. */
  String getThumbnailUrl();

  /**
   * Indicates if this is a preliminary/partial search result that requires a secondary search or
   * additional step before the actual download can begin.
   *
   * <p>Examples: YouTube videos (need format selection), torrents (need file selection), crawlable
   * results (need to fetch content list).
   *
   * <p>When true, the UI should show a "+" icon instead of a download icon, and clicking it should
   * trigger a secondary search rather than starting a direct download.
   *
   * @return true if this is a preliminary result requiring additional interaction, false for direct
   *     downloads
   */
  default boolean isPreliminary() {
    return false;
  }
}
