/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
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

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The EDT must not make itself load and initialize the BTEngine class before startup has (Icebase
 * #3d9940e604e8): the code paths that run on the EDT ask for the engine through {@link
 * EngineReadiness}.
 */
class EngineReadinessTest {
  private static final Path SOURCES = Path.of("src/main/java/com/limegroup/gnutella/gui");

  @Test
  void notReadyAnswersNullWithoutAnEngine() {
    assertFalse(EngineReadiness.isReady());
    assertNull(EngineReadiness.engineIfReady());
  }

  @Test
  void edtCodeAsksForTheEngineThroughEngineReadiness() throws Exception {
    // StatusLine builds the connection tooltip on the EDT, VPNs.isVPNActive and
    // VPNDropGuard.applyVPNDropProtection are called from torrent actions on the EDT
    for (String file : List.of("StatusLine.java", "VPNs.java", "VPNDropGuard.java")) {
      String source = Files.readString(SOURCES.resolve(file)).replaceAll("\\s+", "");
      String engineAccess = "BTEngine.getInstanceIfReady()";
      int allowedBackgroundUses =
          "StatusLine.java".equals(file) ? 1 : "VPNDropGuard.java".equals(file) ? 1 : 0;
      int uses = source.split(java.util.regex.Pattern.quote(engineAccess), -1).length - 1;
      assertTrue(
          uses <= allowedBackgroundUses,
          file + " reads the engine on the EDT with " + engineAccess + " " + uses + " times");
      assertTrue(source.contains("EngineReadiness.engineIfReady()"), file);
    }
  }

  @Test
  void startupMarksTheEngineReadyRightAfterSettingItsContext() throws Exception {
    String source = Files.readString(SOURCES.resolve("Initializer.java")).replaceAll("\\s+", "");
    assertTrue(
        source.contains(
            "BTEngine.ctx=ctx;BTEngine.onCtxSetupComplete();EngineReadiness.markReady();"));
  }
}
