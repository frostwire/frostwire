/*
 *     Created by Angel Leon (@gubatron)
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

import java.io.IOException;
import java.util.List;

/**
 * Reads the page of one search result, for engines whose results need a second request each. {@link
 * SearchPerformer} calls it for one result after another, so that a stopped search reads no more
 * pages and what each page gives is shown at once.
 *
 * @author gubatron
 */
public interface CrawlingStrategy {
  /**
   * Reads the page of a result. Blocks while the page downloads.
   *
   * @param result a result of the search page
   * @return the complete results that the page gives, without nulls; empty if there are none
   * @throws IOException if the page can't be downloaded
   */
  List<FileSearchResult> crawl(FileSearchResult result) throws IOException;
}
