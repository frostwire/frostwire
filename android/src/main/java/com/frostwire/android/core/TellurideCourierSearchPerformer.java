/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import com.frostwire.search.AbstractSearchPerformer;
import com.frostwire.search.CrawlableSearchResult;
import com.frostwire.search.SearchListener;
import com.frostwire.search.telluride.TellurideSearchResult;
import java.util.List;

/**
 * Asks Telluride for the media behind a page URL and reports what it finds to its search listener
 * like any search engine (frostwire/frostwire#1002). {@code SearchManager} runs {@link #perform} on
 * its own background thread, and the search screen's listener moves the results to the UI thread,
 * so nothing here threads or posts. Android's {@code TellurideSearchFactory} makes these; desktop's
 * runs the Telluride launcher instead.
 */
public final class TellurideCourierSearchPerformer extends AbstractSearchPerformer {
  private final String pageUrl;
  private final boolean playlistMode;

  public TellurideCourierSearchPerformer(long token, String pageUrl, boolean playlistMode) {
    super(token);
    this.pageUrl = pageUrl;
    this.playlistMode = playlistMode;
  }

  @Override
  public void perform() {
    List<TellurideSearchResult> results =
        playlistMode ? Telluride.playlist(pageUrl) : Telluride.video(pageUrl);
    if (stopped) {
      return; // stop() already told the listener
    }
    if (!results.isEmpty()) {
      onResults(results);
    }
    SearchListener listener = getListener();
    if (listener != null) {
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
