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

package com.limegroup.gnutella.gui.options.panes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.frostwire.bittorrent.BTEngine;
import com.frostwire.mcp.desktop.EngineContext;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The engine side of the settings that an AI agent changes, with a real engine not yet started. */
class LiveSettingsTest {
  @TempDir Path home;

  /** The DHT of a session that just started says it is not running, and starts later. */
  @Test
  void turningTheDhtOffAlwaysReachesLibtorrent() {
    List<Boolean> sent = new ArrayList<>();
    List<String> calls = new ArrayList<>();
    for (boolean enabled : new boolean[] {false, true}) {
      EngineSettings.applyDht(
          enabled,
          pack -> sent.add(pack.isEnableDht()),
          () -> calls.add("start"),
          () -> calls.add("stop"));
    }
    assertEquals(List.of(false, true), sent);
    assertEquals(List.of("stop", "start"), calls);
  }

  @Test
  void anEngineThatHasNotStartedIsNotNotedAsPaused() {
    EngineContext context = EngineContext.install(home.toFile());
    try {
      BTEngine engine = BTEngine.getInstance();
      EngineSettings.applyVpnDropProtection(engine, true);
      assertFalse(engine.isPausedCached());
    } finally {
      context.close();
    }
  }
}
