/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.engines.SearchEngine;
import com.frostwire.search.engines.SearchEngineID;
import com.frostwire.search.engines.SearchEngines;
import com.frostwire.search.telluride.TellurideSearchPerformer;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;

class SearchMediatorTest {
  @Test
  void pastedLinkStartsOnlyTellurideWhenFrostClickIsOff() {
    SearchEngines engines = new SearchEngines(new DesktopSearchEngineAdapter());
    SearchEngine frostClick = engines.byId(SearchEngineID.FROSTCLICK_ID);
    boolean enabled = frostClick.isEnabled();
    List<ISearchPerformer> started = new ArrayList<>();
    try {
      frostClick.setEnabled(false);
      SearchMediator.startPerformers(1, "https://video.invalid/watch", engines, started::add);
      started.removeIf(Objects::isNull); // SearchManager ignores null performers.
      assertEquals(1, started.size());
      assertInstanceOf(TellurideSearchPerformer.class, started.get(0));
    } finally {
      frostClick.setEnabled(enabled);
    }
  }
}
