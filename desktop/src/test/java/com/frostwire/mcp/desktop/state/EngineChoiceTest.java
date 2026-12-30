/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.state;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.frostwire.mcp.desktop.state.EngineChoice.NotSearched;
import com.frostwire.mcp.desktop.state.EngineChoice.Reason;
import com.frostwire.search.ISearchPerformer;
import com.frostwire.search.engines.SearchEngine;
import com.limegroup.gnutella.gui.search.DesktopSearchEngineAdapter;
import com.limegroup.gnutella.gui.search.DesktopSearchEngines;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Which engines an AI agent's search runs on; nothing here goes to the network. */
class EngineChoiceTest {

  private static final ISearchPerformer PERFORMER =
      (ISearchPerformer)
          Proxy.newProxyInstance(
              EngineChoiceTest.class.getClassLoader(),
              new Class<?>[] {ISearchPerformer.class},
              (proxy, method, args) -> null);

  private final SearchEngine on = DesktopSearchEngines.all().get(0);
  private final SearchEngine off = DesktopSearchEngines.all().get(1);
  private final List<SearchEngine> both = List.of(on, off);
  private boolean onBefore;
  private boolean offBefore;

  @BeforeEach
  void setUp() {
    onBefore = switchTo(on, true);
    offBefore = switchTo(off, false);
  }

  @AfterEach
  void restore() {
    switchTo(on, onBefore);
    switchTo(off, offBefore);
  }

  private static boolean switchTo(SearchEngine engine, boolean value) {
    var setting = DesktopSearchEngineAdapter.settingFor(engine.getId());
    boolean before = setting.getValue();
    setting.setValue(value);
    return before;
  }

  private static String id(SearchEngine engine) {
    return engine.getId().name();
  }

  @Test
  void withoutNamesTheEnginesThatAreOnAreSearchedAndTheOthersNotMentioned() {
    EngineChoice choice = EngineChoice.choose(both, null, engine -> PERFORMER);

    assertEquals(List.of(id(on)), choice.engines());
    assertEquals(List.of(PERFORMER), choice.performers());
    assertEquals(List.of(), choice.notSearched());
    assertNull(choice.error());
    assertEquals(choice, EngineChoice.choose(both, List.of(), engine -> PERFORMER));
  }

  @Test
  void anEngineThatIsNotReadyIsListedAlsoWithoutNames() {
    EngineChoice choice = EngineChoice.choose(both, null, engine -> null);

    assertEquals(List.of(new NotSearched(id(on), Reason.NOT_READY)), choice.notSearched());
    assertEquals("No search engine ran: " + id(on) + " (not_ready)", choice.error());
  }

  @Test
  void oneEngineThatRunsIsEnoughForNoError() {
    EngineChoice choice =
        EngineChoice.choose(both, List.of(id(off), id(on), id(on)), engine -> PERFORMER);

    assertEquals(List.of(id(on)), choice.engines(), "named twice, searched once");
    assertEquals(List.of(new NotSearched(id(off), Reason.OFF)), choice.notSearched());
    assertNull(choice.error());
  }

  @Test
  void anEngineThatFailsToStartDoesNotStopTheOthers() {
    switchTo(off, true);
    EngineChoice choice =
        EngineChoice.choose(
            both,
            null,
            engine -> {
              if (engine == on) {
                throw new IllegalArgumentException("its relay has just stopped");
              }
              return PERFORMER;
            });

    assertEquals(List.of(id(off)), choice.engines());
    assertEquals(List.of(new NotSearched(id(on), Reason.NOT_READY)), choice.notSearched());
  }

  @Test
  void withEveryEngineOffTheErrorSaysSo() {
    switchTo(on, false);
    EngineChoice choice = EngineChoice.choose(both, null, engine -> PERFORMER);

    assertEquals("No search engine is switched on", choice.error());
  }
}
