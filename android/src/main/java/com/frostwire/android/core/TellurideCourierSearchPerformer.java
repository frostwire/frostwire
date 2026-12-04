/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import com.frostwire.search.AbstractSearchPerformer;
import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;

/**
 * Asks Telluride for the media behind a page URL and reports what it finds to its search listener
 * like any search engine (frostwire/frostwire#1002). {@code SearchManager} runs {@link #perform} on
 * its own background thread, and the search screen's listener moves the results to the UI thread,
 * so nothing here threads or posts. Android's {@code TellurideSearchFactory} makes these; desktop's
 * runs the Telluride launcher instead.
 */
public final class TellurideCourierSearchPerformer extends AbstractSearchPerformer {
  /** {@link SearchError#code()} of a Telluride error whose message is meant for the user. */
  public static final int ERROR_CODE = 7001;

  private final String pageUrl;
  private final boolean playlistMode;

  /**
   * Creates a performer for one page lookup.
   *
   * @param token search token that identifies this search in listener callbacks
   * @param pageUrl URL of the video or playlist page to ask Telluride about
   * @param playlistMode true to list the entries of a playlist or channel page, false for the media
   *     of a single video page
   */
  public TellurideCourierSearchPerformer(long token, String pageUrl, boolean playlistMode) {
    super(token);
    this.pageUrl = pageUrl;
    this.playlistMode = playlistMode;
  }

  @Override
  public void perform() {
    Telluride.Outcome outcome = Telluride.lookup(pageUrl, playlistMode);
    if (stopped) {
      return; // stop() already told the listener
    }
    if (!outcome.results.isEmpty()) {
      onResults(outcome.results);
    }
    SearchListener listener = getListener();
    if (listener != null) {
      if (outcome.results.isEmpty() && outcome.error != null) {
        // why there is nothing, e.g. a site that only a browser can open
        listener.onError(getToken(), new SearchError(ERROR_CODE, outcome.error));
      }
      listener.onStopped(getToken());
    }
  }

  @Override
  public void crawl(CrawlableSearchResult sr) {
    // nothing to crawl
  }

  @Override
  public boolean isCrawler() {
    return false;
  }
}
