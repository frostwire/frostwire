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

import java.util.List;

/**
 * Crawlable capability metadata composed into FileSearchResult. Represents the optional crawling
 * capability and crawled children.
 *
 * @author gubatron
 */
public class CrawlableCapability {
  /** The results found by crawling, or null until the crawl has finished. */
  public List<FileSearchResult> children;

  /** True once the crawl finished and {@link #children} has been set. */
  public boolean isComplete;

  /** Creates a capability for a result that has not been crawled: no children and not complete. */
  public CrawlableCapability() {
    this.children = null;
    this.isComplete = false;
  }

  /**
   * Creates a capability with an explicit crawl state.
   *
   * @param children the crawled results, may be null when not crawled yet
   * @param isComplete true if the crawl has finished
   */
  public CrawlableCapability(List<FileSearchResult> children, boolean isComplete) {
    this.children = children;
    this.isComplete = isComplete;
  }
}
