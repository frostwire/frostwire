/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.limegroup.gnutella.util.FrostWireUtils;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** What FrostWire prints first on a terminal. */
class GUILoaderVersionTest {

  @Test
  void theVersionIsFollowedByHowToSupportDevelopment() {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    GUILoader.printVersion(new PrintStream(bytes, true, StandardCharsets.UTF_8));
    assertEquals(
        "FrostWire version "
            + FrostWireUtils.getFrostWireVersion()
            + " build "
            + FrostWireUtils.getBuildNumber()
            + "\nSupport development: https://www.frostwire.com/give\n",
        bytes.toString(StandardCharsets.UTF_8));
  }
}
