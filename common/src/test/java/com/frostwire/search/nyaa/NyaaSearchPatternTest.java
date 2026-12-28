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

package com.frostwire.search.nyaa;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.CompositeFileSearchResult;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Parses result rows shaped like the ones nyaa.si serves. */
class NyaaSearchPatternTest {
  private static final String HASH_A = "45008e48c8800b7d7643337b2e70a634e4c69f6a";
  private static final String HASH_B = "00112233445566778899aabbccddeeff00112233";
  private static final String COMMENTS =
      "<a href=\"/view/%d#comments\" class=\"comments\" title=\"3 comments\">\n"
          + "<i class=\"fa fa-comments-o\"></i>3</a>\n";

  @Test
  void rowWithoutCommentsGivesTheSameResultAsOneWithComments() {
    for (boolean comments : new boolean[] {false, true}) {
      List<CompositeFileSearchResult> results = parse(row("default", 7, HASH_A, comments));

      assertEquals(1, results.size(), "comments: " + comments);
      CompositeFileSearchResult result = results.get(0);
      assertEquals("Live CD & tools 7", result.getDisplayName());
      assertEquals("https://nyaa.si/view/7", result.getDetailsUrl());
      assertEquals(HASH_A, result.getTorrentHash().orElseThrow());
      assertEquals("https://nyaa.si/download/7.torrent", result.getReferrerUrl().orElseThrow());
      assertEquals(12, result.getSeeds().orElseThrow());
      assertEquals(624L * 1024 * 1024, result.getSize());
      assertEquals(1257231780000L, result.getCreationTime());
    }
  }

  @Test
  void magnetLinkIsUsableAsItIs() {
    String magnet = parse(row("default", 7, HASH_A, true)).get(0).getTorrentUrl().orElseThrow();

    assertFalse(magnet.contains("amp;"), magnet);
    assertTrue(magnet.startsWith("magnet:?xt=urn:btih:" + HASH_A + "&dn=Live&tr="), magnet);
    assertEquals(2, magnet.split("&tr=", -1).length - 1);
  }

  @Test
  void everyRowKeepsItsOwnData() {
    List<CompositeFileSearchResult> results =
        parse(
            row("default", 1, HASH_A, false)
                + row("default", 2, HASH_B, true)
                + row("default", 3, HASH_A, false));

    assertEquals(3, results.size());
    assertEquals("Live CD & tools 1", results.get(0).getDisplayName());
    assertEquals(HASH_B, results.get(1).getTorrentHash().orElseThrow());
    assertEquals("https://nyaa.si/view/3", results.get(2).getDetailsUrl());
  }

  @Test
  void trustedAndRemakeRowsAreResultsToo() {
    assertEquals(
        2, parse(row("success", 1, HASH_A, false) + row("danger", 2, HASH_B, false)).size());
  }

  @Test
  void brokenRowIsSkippedWithoutTakingDataFromTheNext() {
    String noMagnet = row("default", 1, HASH_A, false).replaceAll("<a href=\"magnet.*?</a>", "");
    List<CompositeFileSearchResult> results =
        parse(noMagnet + row("default", 2, "abc", false) + row("default", 3, HASH_B, false));

    assertEquals(1, results.size());
    assertEquals("Live CD & tools 3", results.get(0).getDisplayName());
  }

  @Test
  void rowThatIsNeverClosedKeepsToItself() {
    String unclosed = row("default", 1, HASH_A, false).replace("</tr>", "");
    String next = row("default", 2, HASH_B, false);

    assertEquals(2, parse(unclosed + next).size());
    List<CompositeFileSearchResult> results =
        parse(unclosed.replaceAll("<a href=\"magnet.*?</a>", "") + next);
    assertEquals(1, results.size());
    assertEquals("Live CD & tools 2", results.get(0).getDisplayName());
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private static List<CompositeFileSearchResult> parse(String rows) {
    return (List)
        new NyaaSearchPattern()
            .parseResults(
                "<table><thead><tr><th>Name</th></tr></thead><tbody>" + rows + "</tbody></table>");
  }

  private static String row(String type, int id, String hash, boolean comments) {
    return ("<tr class=\"" + type + "\">\n<td><a href=\"/?c=6_1\" title=\"Applications\">\n")
        + "<img src=\"/static/6_1.png\" alt=\"Applications\" class=\"category-icon\"></a></td>\n"
        + "<td colspan=\"2\">\n"
        + (comments ? COMMENTS.formatted(id) : "")
        + ("<a href=\"/view/"
            + id
            + "\" title=\"Live CD &amp; tools "
            + id
            + "\">Live CD</a></td>\n")
        + ("<td class=\"text-center\">\n<a href=\"/download/" + id + ".torrent\">")
        + "<i class=\"fa fa-fw fa-download\"></i></a>\n"
        + ("<a href=\"magnet:?xt=urn:btih:" + hash + "&amp;dn=Live&amp;tr=http%3A%2F%2Fa")
        + "&amp;tr=udp%3A%2F%2Fb\"><i class=\"fa fa-fw fa-magnet\"></i></a></td>\n"
        + "<td class=\"text-center\">624.0 MiB</td>\n"
        + "<td class=\"text-center\" data-timestamp=\"1257231780\">2009-11-03 07:03</td>\n"
        + "<td class=\"text-center\">12</td>\n<td class=\"text-center\">2</td>\n"
        + "<td class=\"text-center\">0</td>\n</tr>\n";
  }
}
