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

package com.frostwire.search.torrent;

import com.frostwire.search.SearchResult;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;

/**
 * A performer for torrent sites whose search endpoint answers JSON. Each page is parsed into items,
 * sorted by seeds in descending order and converted into search results; the torrent files are then
 * crawled for their content.
 *
 * @param <T> the JSON item type, ranked by seeds
 * @param <R> the search result type produced from an item
 * @author gubatron
 * @author aldenml
 */
public abstract class SimpleTorrentJsonSearchPerformer<
        T extends ComparableTorrentJsonItem, R extends TorrentSearchResult>
    extends SimpleTorrentSearchPerformer {
  private static final int DEFAULT_NUM_CRAWLS = 10;
  private final Comparator<T> itemComparator;

  private SimpleTorrentJsonSearchPerformer(
      String domainName, long token, String keywords, int timeout, int pages, int numCrawls) {
    super(domainName, token, keywords, timeout, pages, numCrawls);
    this.itemComparator = (a, b) -> b.getSeeds() - a.getSeeds();
  }

  /**
   * Creates a performer that may crawl up to 10 torrents.
   *
   * @param domainName host of the site
   * @param token search token identifying the search this performer belongs to
   * @param keywords the keywords to search
   * @param timeout network timeout in milliseconds
   * @param pages number of result pages to request
   */
  public SimpleTorrentJsonSearchPerformer(
      String domainName, long token, String keywords, int timeout, int pages) {
    this(domainName, token, keywords, timeout, pages, DEFAULT_NUM_CRAWLS);
  }

  @Override
  protected final List<? extends SearchResult> searchPage(String page) {
    List<SearchResult> result = new LinkedList<>();
    List<T> items = parseJson(page);
    if (items != null) {
      items.sort(itemComparator);
      for (T item : items) {
        if (!isStopped()) {
          SearchResult sr = fromItem(item);
          result.add(sr);
        }
      }
    }
    return result;
  }

  /**
   * Parses the JSON body of one result page.
   *
   * @param json the response body
   * @return the items of the page, in a mutable list (the caller sorts it), or null when nothing
   *     could be parsed
   */
  protected abstract List<T> parseJson(String json);

  abstract R fromItem(T item);
}
