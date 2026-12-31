/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.bugs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Icebase #ba0b05933289: the fatal error dialog failed too, and FrostWire ran without a window. */
class FatalBugManagerTest {

  @Test
  void frostWireExitsWhenTheFatalErrorDialogCannotBeShown() {
    Error noFont = new Error("fixture: no physical fonts");
    List<Throwable> exits = new ArrayList<>();
    FatalBugManager.showOrExit(
        () -> {
          throw noFont;
        },
        exits::add);
    assertEquals(List.of(noFont), exits);
  }

  @Test
  void aDialogThatIsShownDecidesWhenToExit() {
    List<String> steps = new ArrayList<>();
    FatalBugManager.showOrExit(() -> steps.add("dialog"), error -> steps.add("exit"));
    assertEquals(List.of("dialog"), steps);
  }
}
