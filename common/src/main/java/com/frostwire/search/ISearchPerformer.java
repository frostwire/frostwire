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

/**
 * NOTE: Doesn't have Keywords because some search performers depend on solely URIs. See
 * WebSearchPerformer.
 *
 * @author gubatron
 * @author aldenml
 */
public interface ISearchPerformer {
  /**
   * Returns the identifier of the search this performer works for; it is passed to the listener
   * with every callback.
   */
  long getToken();

  /**
   * Runs the search request and reports results to the listener. It blocks until done, so {@link
   * SearchManager} calls it from its executor threads.
   */
  void perform();

  /**
   * Crawls into one incomplete result to get its details and reports what it finds to the listener.
   * Only meaningful when {@link #isCrawler()} is true.
   *
   * @param sr the result to crawl
   */
  void crawl(CrawlableSearchResult sr);

  /**
   * Stops the search: no more results are delivered. Implementations notify the listener through
   * {@link SearchListener#onStopped(long)}.
   */
  void stop();

  /** Returns true after {@link #stop()} was called. */
  boolean isStopped();

  /** Returns the listener that receives results and errors, or null if none was set yet. */
  SearchListener getListener();

  /**
   * Sets the listener that receives results, errors and the stop notification.
   *
   * @param listener the new listener
   */
  void setListener(SearchListener listener);

  /**
   * Returns true if the site this performer queries is currently answering with a DDoS protection
   * page instead of results.
   */
  boolean isDDOSProtectionActive();

  /**
   * Returns true if this performer crawls results, which makes {@link SearchManager} run its tasks
   * on the crawling executor instead of the single-page one.
   */
  boolean isCrawler();
}
