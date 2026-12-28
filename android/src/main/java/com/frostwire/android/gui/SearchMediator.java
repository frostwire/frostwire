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

package com.frostwire.android.gui;

import com.frostwire.android.gui.adapters.SearchResultListAdapter;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.search.CrawlCacheManager;
import com.frostwire.search.CrawledSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.PerformersHelper;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchManager;
import com.frostwire.search.SearchResult;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.search.relay.DistributedSearchPerformer;
import com.frostwire.search.torrent.TorrentSearchResult;
import com.frostwire.util.StringUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Android's single entry point for running a search. It owns the current search token, starts one
 * performer per enabled engine on the shared {@code SearchManager}, filters crawled results against
 * the query keywords before forwarding them to the UI's {@link SearchListener}, and remembers which
 * results the user already opened. Singleton, created by {@code MainApplication} on the
 * SEARCH_PERFORMER handler thread.
 *
 * @author gubatron
 * @author aldenml
 */
public final class SearchMediator {

  private final SearchManager manager;
  private SearchListener searchListener;

  private final HashSet<Integer> opened = new HashSet<>();

  /** Held to change {@link #currentSearchToken} and {@link #searchFinished} together. */
  private final Object searchStateLock = new Object();

  private volatile long currentSearchToken;
  private volatile List<String> currentSearchTokens;
  private volatile boolean searchFinished;
  private ISearchPerformer lastTellurideCourier;
  private volatile DistributedSearchPerformer distributedPerformer;

  private static final class InstanceHolder {
    private static final SearchMediator instance = new SearchMediator();
  }

  /** Returns the singleton, created on first access by class initialization. */
  public static SearchMediator instance() {
    return InstanceHolder.instance;
  }

  private SearchMediator() {
    this.manager = SearchManager.getInstance();
    this.manager.addListener(
        new SearchListener() {
          @Override
          public void onResults(long token, List<? extends SearchResult> results) {
            if (token == currentSearchToken) { // one more additional protection
              List<SearchResult> filtered = filter(results);

              if (!filtered.isEmpty()) {
                if (searchListener != null) {
                  searchListener.onResults(token, filtered);
                  filtered.clear();
                }
              }
            }
          }

          @Override
          public void onStopped(long token) {
            finishSearch(token);
          }

          @Override
          public void onError(long token, SearchError error) {}
        });
  }

  /**
   * Returns the listener that receives filtered results and the stop event, or null if none was
   * set.
   */
  public SearchListener getListener() {
    return searchListener;
  }

  /**
   * Sets the listener that receives results of the current search. Only one listener is kept.
   *
   * @param searchListener the UI listener, or null to stop forwarding
   */
  public void setSearchListener(SearchListener searchListener) {
    this.searchListener = searchListener;
  }

  /**
   * Makes a new search the current one, so results of the one before are dropped from now on. Call
   * it before clearing the list the results go to, then pass the token to {@link #performSearch} or
   * {@link #performTellurideSearch}, which can take seconds to stop the search before.
   *
   * @return the token of the new search
   */
  public long beginSearch() {
    long token = nextSearchToken();
    synchronized (searchStateLock) {
      currentSearchToken = token;
      searchFinished = false;
    }
    return token;
  }

  /**
   * Starts a keyword search: stops any running search, makes sure the distributed search stack is
   * ready (waits up to 15 s) and starts one performer for every enabled engine, in random order. If
   * no engine produces a performer, the listener gets {@code onStopped} immediately. Must be called
   * from a background thread (it crashes on the main thread); a blank query is ignored, and so is a
   * search that was cancelled or replaced by another one meanwhile.
   *
   * @param query the user's keywords
   * @param token the search, from {@link #beginSearch()}
   */
  public void performSearch(String query, long token) {
    SystemUtils.ensureBackgroundThreadOrCrash(
        "LocalSearchEngine::performSearch(query=" + query + ")");
    if (StringUtils.isNullOrEmpty(query, true)) {
      return;
    }
    if (token != currentSearchToken) {
      return; // what replaced it stops the engines
    }
    manager.stop(); // before the wait: nobody wants the results of the search before
    // Core feature: never skip distributed search because IceBridge died
    // overnight. Restart the stack before starting engines.
    Engine.instance().ensureDistributedSearchReady(15_000);
    if (token != currentSearchToken) {
      return;
    }
    currentSearchTokens = PerformersHelper.tokenizeSearchKeywords(query);
    distributedPerformer = null;
    ArrayList<SearchEngine> shuffledEngines =
        new ArrayList<>(AndroidSearchEngines.registry().enabled());
    Collections.shuffle(shuffledEngines);
    int started = 0;
    for (SearchEngine se : shuffledEngines) {
      ISearchPerformer p = se.getPerformer(token, query);
      if (p == null) {
        continue;
      }
      if (p instanceof DistributedSearchPerformer) {
        distributedPerformer = (DistributedSearchPerformer) p;
      }
      manager.perform(p);
      started++;
    }
    if (started == 0) {
      // No engines ran — finish immediately so UI can leave the spinner.
      finishSearch(token);
    }
  }

  /** Marks a search finished and tells the listener, unless it is no longer the current one. */
  private void finishSearch(long token) {
    synchronized (searchStateLock) {
      if (token != currentSearchToken) {
        return;
      }
      searchFinished = true;
    }
    if (searchListener != null) {
      searchListener.onStopped(token);
    }
  }

  /**
   * Starts a search for downloadable media on a page URL: stops any running search and runs the
   * Telluride courier performer plus the FrostClick performer for that URL. Must be called from a
   * background thread (it crashes on the main thread); a blank URL is ignored, and so is a search
   * that was cancelled or replaced by another one meanwhile.
   *
   * @param pageUrl the web page link the user pasted
   * @param token the search, from {@link #beginSearch()}
   */
  public void performTellurideSearch(String pageUrl, long token) {
    SystemUtils.ensureBackgroundThreadOrCrash(
        "LocalSearchEngine::performTellurideSearch(pageUrl=" + pageUrl + ")");
    if (StringUtils.isNullOrEmpty(pageUrl, true) || token != currentSearchToken) {
      return;
    }
    manager.stop();
    currentSearchTokens = Collections.singletonList(pageUrl);
    lastTellurideCourier =
        AndroidSearchEngines.registry().telluride().getPerformer(token, pageUrl, false);
    manager.perform(lastTellurideCourier);
    manager.perform(
        AndroidSearchEngines.byId(SearchEngineID.FROSTCLICK_ID).getPerformer(1, pageUrl));
  }

  /** Cancels the current search: {@link #discardSearch()}, then {@link #stopEngines()}. */
  public void cancelSearch() {
    discardSearch();
    stopEngines();
  }

  /**
   * Leaves no current search, so results are dropped from now on: resets the token to 0 and marks
   * the search finished. The engines go on until {@link #stopEngines()}.
   */
  public void discardSearch() {
    synchronized (searchStateLock) {
      currentSearchToken = 0;
      searchFinished = true;
    }
  }

  /** Stops the running engines, without touching the current search, which may not run yet. */
  public void stopEngines() {
    distributedPerformer = null;
    manager.stop();
    if (lastTellurideCourier != null) {
      lastTellurideCourier.stop();
    }
  }

  /**
   * Returns true when there is no active search token, that is before the first search or after
   * {@link #cancelSearch()}.
   */
  public boolean isSearchStopped() {
    return currentSearchToken == 0;
  }

  /**
   * Returns true once every performer has stopped, or the search was cancelled or never had an
   * engine to run.
   */
  public boolean isSearchFinished() {
    return searchFinished;
  }

  /**
   * Returns how many peers the current search's distributed performer has contacted so far, or 0
   * when no distributed search is running.
   */
  public int distributedPeersContacted() {
    DistributedSearchPerformer performer = distributedPerformer;
    return performer == null ? 0 : performer.getPeersContacted();
  }

  /** Active search token, or 0 when cancelled / never started. */
  public long getCurrentSearchToken() {
    return currentSearchToken;
  }

  /**
   * Positive token for SearchManager (rejects token &lt; 0). Avoids {@code
   * Math.abs(Long.MIN_VALUE)} which stays negative.
   */
  private static long nextSearchToken() {
    long t = System.nanoTime();
    if (t == Long.MIN_VALUE) {
      t = 1L;
    }
    long abs = t >= 0 ? t : -t;
    return abs == 0 ? 1L : abs;
  }

  /** Clears the crawl cache that stores torrent-crawl results. */
  public void clearCache() {
    CrawlCacheManager.clearCache();
  }

  /** Returns the number of entries in the crawl cache (not a size in bytes, despite the name). */
  public long getCacheSize() {
    return CrawlCacheManager.getCacheNumEntries();
  }

  /**
   * Remembers that the user opened a result so it can be drawn as visited.
   *
   * @param sr the opened result
   * @param adapter list adapter to refresh, or null to skip the refresh
   */
  public void markOpened(SearchResult sr, SearchResultListAdapter adapter) {
    opened.add(getSearchResultUID(sr));
    if (adapter != null) {
      adapter.safeNotifyDataSetChanged();
    }
  }

  /**
   * Returns true if {@link #markOpened} was called for an equivalent result, identified by a hash
   * of its display name, details URL, source and, for torrents, info-hash. Null returns false.
   */
  public boolean hasBeenOpened(SearchResult sr) {
    return sr != null && opened.contains(getSearchResultUID(sr));
  }

  private List<SearchResult> filter(List<? extends SearchResult> results) {
    List<SearchResult> list;

    final List<String> keywords = currentSearchTokens;
    if (keywords == null || keywords.isEmpty()) {
      return Collections.emptyList();
    }

    try {
      list =
          results.stream()
              .parallel()
              .filter(
                  sr -> {
                    if (sr instanceof CrawledSearchResult
                        && PerformersHelper.oneKeywordMatchedOrFuzzyMatchedFilter(
                            new LinkedList<>(keywords), sr)) {
                      return true;
                    }
                    return !(sr instanceof CrawledSearchResult);
                  })
              .collect(Collectors.toList());

    } catch (Throwable t) {
      list = new LinkedList<>();
    }

    return list;
  }

  private int getSearchResultUID(SearchResult sr) {
    StringBuilder seed = new StringBuilder();
    if (sr.getDisplayName() != null) {
      seed.append(sr.getDisplayName());
    }
    if (sr.getDetailsUrl() != null) {
      seed.append(sr.getDetailsUrl());
    }
    if (sr.getSource() != null) {
      seed.append(sr.getSource());
    }
    if (sr instanceof TorrentSearchResult && ((TorrentSearchResult) sr).getHash() != null) {
      seed.append(((TorrentSearchResult) sr).getHash());
    }
    return StringUtils.quickHash(seed.toString());
  }
}
