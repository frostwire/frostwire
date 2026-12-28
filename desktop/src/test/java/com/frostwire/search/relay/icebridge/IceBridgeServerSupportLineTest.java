/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay.icebridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** The relay says how to support development in its help and next to its version. */
class IceBridgeServerSupportLineTest {
  private static final String LINE = "Support development: https://www.frostwire.com/give";

  @Test
  void theHelpEndsWithIt() {
    String help = printed(IceBridgeServer::printHelp);
    assertTrue(help.stripTrailing().endsWith(LINE), help);
  }

  @Test
  void theStartShowsItAfterTheVersionAndLaunchersStillFindThePort() {
    String start = printed(IceBridgeServer::printVersion);
    assertTrue(start.contains(IceBridgeConstants.SOFTWARE_VERSION), start);
    assertTrue(start.stripTrailing().endsWith(LINE), start);
    assertEquals(
        51234,
        IceBridgeControlPortAnnouncement.parse(
            start + IceBridgeControlPortAnnouncement.line(51234) + "\n"));
  }

  private static String printed(Consumer<PrintStream> printer) {
    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
    printer.accept(new PrintStream(bytes, true, StandardCharsets.UTF_8));
    return bytes.toString(StandardCharsets.UTF_8);
  }
}
