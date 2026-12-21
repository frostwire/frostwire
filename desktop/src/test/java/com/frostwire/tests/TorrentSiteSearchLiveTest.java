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

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchPattern;
import com.frostwire.search.SearchPerformerFactory;
import com.frostwire.search.SearchResult;
import com.frostwire.search.linuxtracker.LinuxTrackerSearchPattern;
import com.frostwire.search.therarbg.TheRarbgSearchPattern;
import com.frostwire.search.torrentdownload.TorrentDownloadSearchPattern;
import com.frostwire.search.yts.YtsSearchPattern;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Searches the live TheRARBG, TorrentDownload, YTS and LinuxTracker sites. Runs only with {@code
 * ./gradlew test -Plive}: a site that moves or is down must not fail every push to master (GitHub
 * #1440, #1533). Their parser tests, over recorded answers, run in CI.
 */
public final class TorrentSiteSearchLiveTest {

  /** Runs one search and returns its results, failing on an error. */
  private static List<CompositeFileSearchResult> search(SearchPattern pattern, String keywords) {
    List<CompositeFileSearchResult> found = new ArrayList<>();
    List<String> errors = new ArrayList<>();
    ISearchPerformer performer =
        SearchPerformerFactory.createSearchPerformer(1, keywords, pattern, null, 15000);
    performer.setListener(
        new SearchListener() {
          @Override
          public void onResults(long token, List<? extends SearchResult> results) {
            for (SearchResult r : results) {
              found.add((CompositeFileSearchResult) r);
            }
          }

          @Override
          public void onError(long token, SearchError error) {
            errors.add(error.message());
          }

          @Override
          public void onStopped(long token) {}
        });
    performer.perform();
    assertTrue(errors.isEmpty(), errors.toString());
    return found;
  }

  private static void assertTorrents(List<CompositeFileSearchResult> results, String source) {
    assertFalse(results.isEmpty(), source + " returned no results");
    for (CompositeFileSearchResult r : results) {
      assertTrue(r.isTorrent(), r.getDisplayName());
      assertTrue(r.getTorrentHash().isPresent(), r.getDisplayName());
      assertTrue(source.equals(r.getSource()), r.getSource());
      assertFalse(r.getDisplayName().isBlank());
    }
  }

  @Tag("live")
  @Test
  public void theRarbgFindsUbuntu() {
    assertTorrents(search(new TheRarbgSearchPattern(), "ubuntu"), TheRarbgSearchPattern.SOURCE);
  }

  @Tag("live")
  @Test
  public void torrentDownloadFindsUbuntu() {
    assertTorrents(
        search(new TorrentDownloadSearchPattern(), "ubuntu"), TorrentDownloadSearchPattern.SOURCE);
  }

  @Tag("live")
  @Test
  public void ytsFindsAPublicDomainMovie() {
    assertTorrents(
        search(new YtsSearchPattern(), "night of the living dead"), YtsSearchPattern.SOURCE);
  }

  @Tag("live")
  @Test
  public void linuxTrackerFindsUbuntu() {
    assertTorrents(
        search(new LinuxTrackerSearchPattern(), "ubuntu"), LinuxTrackerSearchPattern.SOURCE);
  }
}
