/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LocalIndexQueryTest {
  @Test
  void distinctWordsInQueryOrder() {
    String[][] cases = {
      {"CAFÉ Música", "café música"},
      {"中文_歌曲", "中文 歌曲"},
      {"ubuntu-24.04/desktop.iso", "ubuntu 24 04 desktop iso"},
      {"OR AND NOT NEAR", "or and not near"},
      {"_One%two ONE_two_", "one two"},
      {"%_*", ""},
      {"", ""},
      {null, ""}
    };
    for (String[] row : cases) {
      assertEquals(row[1], String.join(" ", new LocalIndexQuery(row[0]).words()), row[0]);
    }
  }

  @Test
  void matchQuotesOperatorsOnce() {
    assertEquals("\"or\" \"and\"", new LocalIndexQuery("OR and OR").match());
    assertEquals("", new LocalIndexQuery("_").match());
  }
}
