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

package com.frostwire.search.therarbg;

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
 * Parser tests of the TheRARBG search over responses recorded from
 * https://therarbg.to/get-posts/order:-se:keywords:ubuntu:paginate_by:50:format:json/ on 2026-12-21
 * (trimmed to three results). The live search is in the desktop module's
 * TheRarbgSearchPatternLiveTest, behind -Plive.
 */
class TheRarbgSearchPatternTest {

  private final TheRarbgSearchPattern pattern = new TheRarbgSearchPattern();

  private static String fixture(String name) throws IOException {
    try (InputStream in =
        TheRarbgSearchPatternTest.class.getResourceAsStream(
            "/com/frostwire/search/therarbg/" + name)) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  private static String body(String row) {
    return "{\"count\":1,\"results\":[" + row + "]}";
  }

  @Test
  void searchUrlPutsTheQueryInThePathMostSeededFirst() {
    assertEquals(
        "https://therarbg.to/get-posts/order:-se:keywords:ubuntu%20desktop:paginate_by:50:format:json/",
        pattern.getSearchUrl("ubuntu+desktop"));
  }

  @Test
  void aSlashInTheQueryDoesNotEndThePathSegment() {
    assertTrue(pattern.getSearchUrl("a/b").contains("keywords:a%2Fb:"));
  }

  @Test
  void aColonInTheQueryIsSearchedAsASpaceNotAsAnOption() {
    // The site splits the path on ':' after decoding it: "star wars: andor" searched "star wars".
    String url = pattern.getSearchUrl("star%20wars%3A%20andor%3Aformat%3Ahtml");
    assertEquals(
        "https://therarbg.to/get-posts/order:-se:keywords:star%20wars%20%20andor%20format%20html"
            + ":paginate_by:50:format:json/",
        url);
  }

  @Test
  void recordedResponseParses() throws IOException {
    List<FileSearchResult> results = pattern.parseResults(fixture("therarbg-ubuntu.json"));

    assertEquals(3, results.size());
    CompositeFileSearchResult first = (CompositeFileSearchResult) results.get(0);
    assertEquals("ubuntu-24.04.1-desktop-amd64.iso", first.getDisplayName());
    assertEquals("ubuntu-24.04.1-desktop-amd64.iso.torrent", first.getFilename());
    assertEquals("TheRARBG", first.getSource());
    assertEquals(6203355136L, first.getSize());
    assertEquals(1776949010000L, first.getCreationTime());
    assertEquals(
        "https://therarbg.to/post-detail/8a6ee9/ubuntu-24.04.1-desktop-amd64.iso/",
        first.getDetailsUrl());
    assertTrue(first.isTorrent());
    assertEquals("4a3f5e08bcef825718eda30637230585e3330599", first.getTorrentHash().get());
    assertEquals(55, first.getSeeds().get());
    String magnet = first.getTorrentUrl().get();
    assertTrue(
        magnet.startsWith("magnet:?xt=urn:btih:4a3f5e08bcef825718eda30637230585e3330599&dn="));
    assertTrue(magnet.contains("&tr="), magnet);
  }

  @Test
  void aSearchWithoutMatchesHasNoResults() throws IOException {
    assertTrue(pattern.parseResults(fixture("therarbg-no-results.json")).isEmpty());
  }

  @Test
  void rowsWithoutANameOrAValidInfoHashAreSkipped() {
    String good =
        "{\"pk\":\"1\",\"n\":\"good\",\"h\":\"4A3F5E08BCEF825718EDA30637230585E3330599\"}";
    String noName = "{\"pk\":\"2\",\"h\":\"4A3F5E08BCEF825718EDA30637230585E3330599\"}";
    String shortHash = "{\"pk\":\"3\",\"n\":\"short\",\"h\":\"4A3F5E08\"}";
    String notHex =
        "{\"pk\":\"4\",\"n\":\"nothex\",\"h\":\"ZZ3F5E08BCEF825718EDA30637230585E3330599\"}";
    List<FileSearchResult> results =
        pattern.parseResults(
            "{\"results\":[" + good + "," + noName + "," + shortHash + "," + notHex + ",7,null]}");
    assertEquals(1, results.size());
    assertEquals("good", ((CompositeFileSearchResult) results.get(0)).getDisplayName());
  }

  @Test
  void missingOrOddNumbersBecomeUnknownInsteadOfFailing() {
    String row =
        "{\"n\":\"odd\",\"h\":\"4A3F5E08BCEF825718EDA30637230585E3330599\","
            + "\"s\":\"big\",\"se\":-5,\"a\":1.5}";
    CompositeFileSearchResult r =
        (CompositeFileSearchResult) pattern.parseResults(body(row)).get(0);
    assertEquals(0, r.getSize());
    assertEquals(0, r.getSeeds().get());
    assertEquals(-1, r.getCreationTime());
    assertEquals("https://therarbg.to/", r.getDetailsUrl());
  }

  @Test
  void bodiesThatAreNotTheDocumentedJsonGiveNoResults() {
    assertTrue(pattern.parseResults(null).isEmpty());
    assertTrue(pattern.parseResults("").isEmpty());
    assertTrue(pattern.parseResults("<html>Just a moment...</html>").isEmpty());
    assertTrue(pattern.parseResults("[]").isEmpty());
    assertTrue(pattern.parseResults("{\"results\":{}}").isEmpty());
  }
}
