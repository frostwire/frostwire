/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Starts the real router and SAM bridge in this JVM: HELLO over SAM, then stop. Needs no network,
 * but it starts a real I2P router, so it only runs with {@code FROSTWIRE_I2P_LIVE=1}.
 */
class EmbeddedI2pRunnerLiveTest {

  private static int freePort() throws Exception {
    try (ServerSocket s = new ServerSocket(0)) {
      return s.getLocalPort();
    }
  }

  @Test
  void theRealRouterStartsAnswersSamHelloAndStops(@TempDir File dir) throws Exception {
    assumeTrue("1".equals(System.getenv("FROSTWIRE_I2P_LIVE")), "set FROSTWIRE_I2P_LIVE=1");
    int sam = freePort();
    I2pRouterLifecycle l = new I2pRouterLifecycle(new EmbeddedI2pRunner(dir, sam, freePort()));

    assertTrue(l.start());
    long end = System.currentTimeMillis() + 60_000;
    while (l.getState() == State.STARTING && System.currentTimeMillis() < end) {
      Thread.sleep(50);
    }
    assertEquals(State.STARTED, l.getState(), l.getLastError());

    try (Socket s = new Socket("127.0.0.1", sam)) {
      s.setSoTimeout(10_000);
      PrintWriter w = new PrintWriter(s.getOutputStream(), true);
      BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
      w.println("HELLO VERSION MIN=3.0 MAX=3.3");
      assertTrue(r.readLine().startsWith("HELLO REPLY RESULT=OK"));
    }

    assertTrue(l.stop());
    end = System.currentTimeMillis() + 30_000;
    while (l.getState() != State.OFF && System.currentTimeMillis() < end) {
      Thread.sleep(50);
    }
    assertEquals(State.OFF, l.getState());
    assertNull(l.getLastError());
  }
}
