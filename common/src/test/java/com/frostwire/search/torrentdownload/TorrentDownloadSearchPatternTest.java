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

package com.frostwire.search.torrentdownload;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SizeParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Parser tests of the TorrentDownload search over its RSS feed, recorded from
 * https://www.torrentdownload.info/feed?q=ubuntu on 2026-12-21 (trimmed to three items). The live
 * search is in the desktop module's TorrentDownloadSearchPatternLiveTest, behind -Plive.
 */
class TorrentDownloadSearchPatternTest {

  private final TorrentDownloadSearchPattern pattern = new TorrentDownloadSearchPattern();

  private static String fixture(String name) throws IOException {
    try (InputStream in =
        TorrentDownloadSearchPatternTest.class.getResourceAsStream(
            "/com/frostwire/search/torrentdownload/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String item(String title, String link, String date, String description) {
    return "<item><title>"
        + title
        + "</title><link>"
        + link
        + "</link><pubDate>"
        + date
        + "</pubDate><description>"
        + description
        + "</description></item>";
  }

  @Test
  void searchUrlAsksForTheFeed() {
    assertEquals(
        "https://www.torrentdownload.info/feed?q=ubuntu+desktop",
        pattern.getSearchUrl("ubuntu+desktop"));
  }

  @Test
  void recordedFeedParses() throws IOException {
    List<FileSearchResult> results = pattern.parseResults(fixture("torrentdownload-ubuntu.xml"));

    assertEquals(3, results.size());
    CompositeFileSearchResult first = (CompositeFileSearchResult) results.get(0);
    assertEquals("Ubuntu 10 04 LTS x64", first.getDisplayName());
    assertEquals("Ubuntu 10 04 LTS x64.torrent", first.getFilename());
    assertEquals("TorrentDownload", first.getSource());
    assertEquals(SizeParser.convertToBytes(697.57, "MB"), first.getSize());
    assertEquals(1301597489000L, first.getCreationTime());
    assertEquals(
        "https://www.torrentdownload.info/Ubuntu-10-04-LTS-x64/A1425E0D6630336CDD9FB320F3FFF1030098975A",
        first.getDetailsUrl());
    assertEquals("a1425e0d6630336cdd9fb320f3fff1030098975a", first.getTorrentHash().get());
    assertEquals(0, first.getSeeds().get(), "the count of 2011 says nothing about today");
    assertTrue(
        first
            .getTorrentUrl()
            .get()
            .startsWith("magnet:?xt=urn:btih:a1425e0d6630336cdd9fb320f3fff1030098975a&dn="));
    assertEquals(
        SizeParser.convertToBytes(1.5, "GB"),
        ((CompositeFileSearchResult) results.get(1)).getSize());
  }

  @Test
  void aSearchWithoutMatchesHasNoResults() throws IOException {
    assertTrue(pattern.parseResults(fixture("torrentdownload-no-results.xml")).isEmpty());
  }

  @Test
  void entitiesInTitlesAreDecoded() {
    String body =
        item(
            "Tom &amp; Jerry",
            "https://www.torrentdownload.info/x/A1425E0D6630336CDD9FB320F3FFF1030098975A",
            "31 Mar 2011 20:51:29 +0200",
            "Size: 1 GB Seeds: 1 , Peers: 0 Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    assertEquals(
        "Tom & Jerry",
        ((CompositeFileSearchResult) pattern.parseResults(body).get(0)).getDisplayName());
  }

  @Test
  void itemsWithoutAHashOrATitleAreSkipped() {
    String noHash =
        item("a", "https://www.torrentdownload.info/a", "", "Size: 1 GB Seeds: 1 , Peers: 0");
    String shortHash =
        item("b", "https://www.torrentdownload.info/b", "", "Size: 1 GB Seeds: 1 Hash: A1425E0D");
    String noTitle =
        "<item><description>Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A</description></item>";
    String blankTitle = item("  ", "x", "", "Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    assertTrue(pattern.parseResults(noHash + shortHash + noTitle + blankTitle).isEmpty());
  }

  @Test
  void aLinkToAnotherSiteIsNotUsedAsTheDetailsPage() {
    String body =
        item(
            "x",
            "https://evil.example/phish",
            "nonsense",
            "Seeds: 99999999999 Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    CompositeFileSearchResult r = (CompositeFileSearchResult) pattern.parseResults(body).get(0);
    assertEquals("https://www.torrentdownload.info/", r.getDetailsUrl());
    assertEquals(-1, r.getSize());
    assertEquals(-1, r.getCreationTime());
    assertEquals(0, r.getSeeds().get());
  }

  @Test
  void onlyTheSeedsOfARecentTorrentAreShown() {
    String today =
        ZonedDateTime.now(ZoneOffset.UTC)
            .format(DateTimeFormatter.ofPattern("d MMM yyyy HH:mm:ss Z", Locale.ENGLISH));
    String body =
        item("x", "", today, "Seeds: 1,177 Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    CompositeFileSearchResult r = (CompositeFileSearchResult) pattern.parseResults(body).get(0);
    assertEquals(1177, r.getSeeds().get());

    long now = Duration.ofDays(20_000).toMillis();
    long limit = now - Duration.ofDays(90).toMillis();
    assertEquals(177, TorrentDownloadSearchPattern.seeds("Seeds: 177", limit, now));
    assertEquals(0, TorrentDownloadSearchPattern.seeds("Seeds: 1905", limit - 1, now));
    assertEquals(0, TorrentDownloadSearchPattern.seeds("Seeds: 1905", -1, now));
    assertEquals(0, TorrentDownloadSearchPattern.seeds("Size: 1 GB", now, now));
    assertEquals(
        Integer.MAX_VALUE, TorrentDownloadSearchPattern.seeds("Seeds: 99999999999", now, now));
  }

  @Test
  void datesMayStartWithTheDayOfTheWeek() {
    assertEquals(
        1301597489000L, TorrentDownloadSearchPattern.pubDate("Thu, 31 Mar 2011 20:51:29 +0200"));
    assertEquals(-1, TorrentDownloadSearchPattern.pubDate(null));
  }

  @Test
  void aDateTooFarAwayForMillisecondsDoesNotDropThePage() {
    String body =
        item(
            "far",
            "https://www.torrentdownload.info/far",
            "1 Jan +300000000 00:00:00 +0000",
            "Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    List<FileSearchResult> results = pattern.parseResults(body);
    assertEquals(1, results.size());
    assertEquals(-1, ((CompositeFileSearchResult) results.get(0)).getCreationTime());
  }

  @Test
  void aHugeTitleFullOfEntityStartsDoesNotTieUpTheSearch() {
    String title = "&".repeat(2_000_000) + ";";
    String body = item(title, "", "", "Hash: A1425E0D6630336CDD9FB320F3FFF1030098975A");
    List<FileSearchResult> results =
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> pattern.parseResults(body));
    assertEquals(1, results.size());
  }

  @Test
  void bodiesThatAreNotAFeedGiveNoResults() {
    assertTrue(pattern.parseResults(null).isEmpty());
    assertTrue(pattern.parseResults("").isEmpty());
    assertTrue(pattern.parseResults("<html>Just a moment...</html>").isEmpty());
    assertTrue(pattern.parseResults("<item><title>never closed").isEmpty());
  }
}
