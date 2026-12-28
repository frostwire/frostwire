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

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A test that performs a real search against a site fails whenever the site is slow, moves or
 * answers a CI runner differently, and then every push to master is red for a reason unrelated to
 * it (GitHub #1440 for YouTube, #1533 for ApiBay; the Internet Archive crawl failed master's
 * desktop tests on 2026-12-02; Telluride's download test got a 403, #1721). Such tests carry
 * {@code @Tag("live")} and run only with {@code ./gradlew test -Plive}.
 */
class LiveSiteTestsAreTaggedTest {
  private static final Pattern REAL_ADDRESS_REQUEST =
      Pattern.compile(
          "\\.(get|getBytes|post|head|save)\\(\\s*\"https?://(?!127\\.0\\.0\\.1|localhost|\\[::1])");

  @Test
  void everyTestThatReachesARealSiteIsTaggedLiveOrDisabled() throws IOException {
    List<String> untagged = new ArrayList<>();
    try (Stream<Path> files = Files.walk(Path.of("src/test/java/com/frostwire/tests"))) {
      for (Path file :
          (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        String src = Files.readString(file);
        boolean searchesARealSite =
            (src.contains("SearchPerformerFactory.createSearchPerformer(")
                    && src.contains(".perform()"))
                // Telluride fetches the page it is given: a live site (GitHub #1721, a 403).
                || src.contains("TellurideLauncher.launch(");
        boolean excluded = src.contains("@Tag(\"live\")") || src.contains("@Disabled");
        if (searchesARealSite && !excluded && !file.endsWith("LiveSiteTestsAreTaggedTest.java")) {
          untagged.add(file.getFileName().toString());
        }
      }
    }
    assertTrue(untagged.isEmpty(), untagged + " reach a real site: tag them @Tag(\"live\")");
  }

  /** A request sent with FrostWire's own HTTP client to an address written in the test. */
  @Test
  void everyTestThatRequestsARealAddressIsTaggedLiveOrDisabled() throws IOException {
    List<String> untagged = new ArrayList<>();
    for (String root : List.of("src/test/java", "../common/src/test/java")) {
      try (Stream<Path> files = Files.walk(Path.of(root))) {
        for (Path file :
            (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
          String src = Files.readString(file);
          boolean excluded = src.contains("@Tag(\"live\")") || src.contains("@Disabled");
          if (src.contains("HttpClientFactory")
              && REAL_ADDRESS_REQUEST.matcher(src).find()
              && !excluded) {
            untagged.add(file.getFileName().toString());
          }
        }
      }
    }
    assertTrue(untagged.isEmpty(), untagged + " request a real address: tag them @Tag(\"live\")");
  }
}
