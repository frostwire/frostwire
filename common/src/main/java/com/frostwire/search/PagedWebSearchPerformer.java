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

import com.frostwire.util.Logger;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import javax.net.ssl.SSLPeerUnverifiedException;

/**
 * A {@link WebSearchPerformer} that requests result pages one after another, from page 1 up to a
 * fixed number of pages, and reports the results of each page to the listener as soon as it is
 * parsed.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class PagedWebSearchPerformer extends WebSearchPerformer {
  private static final Logger LOG = Logger.getLogger(PagedWebSearchPerformer.class);
  private final int pages;

  /**
   * Creates the performer.
   *
   * @param domainName domain of the site searched, must not be null
   * @param token identifier of the search
   * @param keywords the user's search keywords
   * @param timeout HTTP timeout in milliseconds
   * @param pages number of pages to request; page numbers passed to {@link #getSearchUrl(int,
   *     String)} are 1-based
   */
  public PagedWebSearchPerformer(
      String domainName, long token, String keywords, int timeout, int pages) {
    super(domainName, token, keywords, timeout);
    this.pages = pages;
  }

  @Override
  public void perform() {
    for (int i = 1; !isStopped() && i <= pages; i++) {
      List<? extends SearchResult> searchResults = searchPage(i);
      if (searchResults != null && !searchResults.isEmpty()) {
        onResults(searchResults);
      }
    }
  }

  /**
   * Fetches and parses one page of results. Any failure is logged and yields an empty list, so a
   * bad page does not stop the following ones.
   *
   * @param page the 1-based page number
   * @return the results of that page, never null
   */
  protected List<? extends SearchResult> searchPage(int page) {
    List<? extends SearchResult> result = Collections.emptyList();
    String url = null;
    try {
      url = getSearchUrl(page, getEncodedKeywords());
      String text = fetchSearchPage(url);
      if (text != null) {
        result = searchPage(text);
      }
    } catch (Throwable e) {
      if (url == null) {
        url = "n.a";
      }
      if (e instanceof SSLPeerUnverifiedException) {
        LOG.error(
            "The certificate of "
                + getDomainName()
                + " is not valid for it, see Ssl.fwHostnameVerifier");
      }
      LOG.error("Error searching page [" + url + "]: " + e.getMessage(), e);
    }
    return result;
  }

  /**
   * Downloads the HTML of a search page. Subclasses override it to add cookies or headers.
   *
   * @param url the page URL built by {@link #getSearchUrl(int, String)}
   * @return the page body
   * @throws IOException if the request fails
   */
  protected String fetchSearchPage(String url) throws IOException {
    return fetch(url);
  }

  /** The Search URL */
  protected abstract String getSearchUrl(int page, String encodedKeywords);

  /**
   * Parses the body of a result page into results.
   *
   * @param page the page body as returned by {@link #fetchSearchPage(String)}
   * @return the results found, may be empty
   */
  protected abstract List<? extends SearchResult> searchPage(String page);
}
