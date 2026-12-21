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

package com.frostwire.search.linuxtracker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.FileSearchResult;
import com.frostwire.search.SizeParser;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Parser tests of the LinuxTracker search over pages recorded from
 * https://linuxtracker.org/torrents/?q=ubuntu on 2026-12-21 (trimmed to the result table's first
 * three rows; the site says "Torrent data is unavailable" when nothing matches). The live search is
 * in the desktop module's LinuxTrackerSearchPatternLiveTest, behind -Plive.
 */
class LinuxTrackerSearchPatternTest {

  private static final String HASH = "dafc8c076ca2f3ed376eeae7c76a0d6be2415c45";
  private final LinuxTrackerSearchPattern pattern = new LinuxTrackerSearchPattern();

  private static String fixture(String name) throws IOException {
    try (InputStream in =
        LinuxTrackerSearchPatternTest.class.getResourceAsStream(
            "/com/frostwire/search/linuxtracker/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String row(String nameCell, String date, String size, String seeds) {
    return "<tbody><tr><td class=\"torrent-name-cell\">"
        + nameCell
        + "</td><td class=\"muted-cell\">"
        + date
        + "</td><td class=\"numeric muted-cell\">"
        + size
        + "</td><td class=\"numeric seeds stat-stack\"><strong>"
        + seeds
        + "</strong></td></tr></tbody>";
  }

  @Test
  void searchUrlQueriesTheTorrentList() {
    assertEquals(
        "https://linuxtracker.org/torrents/?q=ubuntu+server",
        pattern.getSearchUrl("ubuntu+server"));
  }

  @Test
  void recordedPageParses() throws IOException {
    List<FileSearchResult> results = pattern.parseResults(fixture("linuxtracker-ubuntu.html"));

    assertEquals(3, results.size());
    CompositeFileSearchResult second = (CompositeFileSearchResult) results.get(1);
    assertEquals("ubuntu-26.04-desktop-amd64.iso", second.getDisplayName());
    assertEquals("ubuntu-26.04-desktop-amd64.iso.torrent", second.getFilename());
    assertEquals("LinuxTracker", second.getSource());
    assertEquals(SizeParser.convertToBytes(6.1, "GB"), second.getSize());
    assertEquals(1792886400000L, second.getCreationTime()); // 2026-10-25 UTC
    assertEquals("https://linuxtracker.org/torrents/" + HASH + "/", second.getDetailsUrl());
    assertEquals(HASH, second.getTorrentHash().get());
    assertEquals(11, second.getSeeds().get());
    assertEquals(
        "https://linuxtracker.org/torrents/" + HASH + "/download/", second.getTorrentUrl().get());
  }

  @Test
  void theNothingMatchesPageHasNoResults() throws IOException {
    assertTrue(pattern.parseResults(fixture("linuxtracker-no-results.html")).isEmpty());
  }

  @Test
  void entitiesAreDecodedAndOddCellsBecomeUnknown() {
    String body =
        row(
            "<a class=\"torrent-name\" href=\"/torrents/"
                + HASH.toUpperCase()
                + "/\">Tom &amp; Jerry OS</a>",
            "Smarch 99, 2026",
            "lots",
            "99999999999");
    CompositeFileSearchResult r = (CompositeFileSearchResult) pattern.parseResults(body).get(0);
    assertEquals("Tom & Jerry OS", r.getDisplayName());
    assertEquals(HASH, r.getTorrentHash().get());
    assertEquals(-1, r.getSize());
    assertEquals(-1, r.getCreationTime());
    assertEquals(Integer.MAX_VALUE, r.getSeeds().get());
  }

  @Test
  void rowsWithoutATorrentLinkAreSkipped() {
    String header = "<tbody><tr><th>Torrent</th></tr>";
    String other = row("<a href=\"/torrents/top/\">Top</a>", "", "", "1");
    String shortHash = row("<a href=\"/torrents/dafc8c07/\">x</a>", "", "", "1");
    assertTrue(pattern.parseResults(header + other + shortHash).isEmpty());
  }

  @Test
  void pagesThatAreNotTheResultListGiveNoResults() {
    assertTrue(pattern.parseResults(null).isEmpty());
    assertTrue(pattern.parseResults("").isEmpty());
    assertTrue(pattern.parseResults("<html>Just a moment...</html>").isEmpty());
    assertTrue(pattern.parseResults("<tbody><tr><td>never closed").isEmpty());
  }
}
