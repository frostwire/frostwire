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

package com.frostwire.search.yts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Parser tests of the YTS search over answers recorded from
 * https://movies-api.accel.li/api/v2/list_movies.json on 2026-12-21. The live search is in the
 * desktop module's YtsSearchPatternLiveTest, behind -Plive.
 */
class YtsSearchPatternTest {

  private static final String HASH = "AB3CCE9B17EC1ADB747994725FC31B06AFED25A6";
  private final YtsSearchPattern pattern = new YtsSearchPattern();

  private static String fixture(String name) throws IOException {
    try (InputStream in =
        YtsSearchPatternTest.class.getResourceAsStream("/com/frostwire/search/yts/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String movies(String movie) {
    return "{\"status\":\"ok\",\"data\":{\"movie_count\":1,\"movies\":[" + movie + "]}}";
  }

  @Test
  void searchUrlQueriesTheApi() {
    assertEquals(
        "https://movies-api.accel.li/api/v2/list_movies.json?limit=50&query_term=night+of",
        pattern.getSearchUrl("night+of"));
  }

  @Test
  void everyTorrentOfEveryMovieIsAResult() throws IOException {
    List<FileSearchResult> results =
        pattern.parseResults(fixture("yts-night-of-the-living-dead.json"));

    assertEquals(4, results.size());
    CompositeFileSearchResult first = (CompositeFileSearchResult) results.get(0);
    assertEquals("Bocas vs Night of the Living Dead (2025) 720p web x264", first.getDisplayName());
    assertEquals(
        "Bocas vs Night of the Living Dead (2025) 720p web x264.torrent", first.getFilename());
    assertEquals("YTS", first.getSource());
    assertEquals(1116691497L, first.getSize());
    assertEquals(1796776344000L, first.getCreationTime());
    assertEquals(
        "https://yts.pw/movies/bocas-vs-night-of-the-living-dead-2025", first.getDetailsUrl());
    assertEquals(
        "https://yts.pw/assets/images/movies/bocas_vs_night_of_the_living_dead_2025/medium-cover.jpg",
        first.getThumbnailUrl());
    assertEquals(HASH.toLowerCase(), first.getTorrentHash().get());
    assertEquals(7, first.getSeeds().get());
    assertTrue(first.getTorrentUrl().get().startsWith("magnet:?xt=urn:btih:" + HASH.toLowerCase()));
    assertEquals(
        "Night of the Living Dead (2026) 1080p bluray x264",
        ((CompositeFileSearchResult) results.get(3)).getDisplayName());
  }

  @Test
  void aSearchWithoutMatchesHasNoResults() throws IOException {
    assertTrue(pattern.parseResults(fixture("yts-no-results.json")).isEmpty());
  }

  @Test
  void torrentsWithoutAValidHashAndMoviesWithoutATitleAreSkipped() {
    String bad =
        "{\"title_long\":\"A"
            + " (2000)\",\"torrents\":[{\"hash\":\"short\"},{\"quality\":\"720p\"},7]}";
    String untitled = "{\"torrents\":[{\"hash\":\"" + HASH + "\"}]}";
    assertTrue(pattern.parseResults(movies(bad + "," + untitled)).isEmpty());
  }

  @Test
  void addressesThatAreNotHttpsAreNotUsed() {
    String movie =
        "{\"title_long\":\"A (2000)\",\"url\":\"javascript:alert(1)\",\"medium_cover_image\":"
            + "\"http://x/y.jpg\",\"torrents\":[{\"hash\":\""
            + HASH
            + "\",\"seeds\":\"many\",\"size_bytes\":-3,\"date_uploaded_unix\":1e300}]}";
    CompositeFileSearchResult r =
        (CompositeFileSearchResult) pattern.parseResults(movies(movie)).get(0);
    assertEquals("A (2000)", r.getDisplayName());
    assertEquals("https://movies-api.accel.li/", r.getDetailsUrl());
    assertEquals(null, r.getThumbnailUrl());
    assertEquals(0, r.getSeeds().get());
    assertEquals(0, r.getSize());
    assertEquals(-1, r.getCreationTime());
  }

  @Test
  void bodiesThatAreNotTheDocumentedJsonGiveNoResults() {
    assertTrue(pattern.parseResults(null).isEmpty());
    assertTrue(pattern.parseResults(" ").isEmpty());
    assertTrue(pattern.parseResults("<html>Just a moment...</html>").isEmpty());
    assertTrue(pattern.parseResults("[1,2]").isEmpty());
    assertTrue(pattern.parseResults("{\"data\":{\"movies\":{}}}").isEmpty());
  }
}
