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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.i2p.data.Destination;
import net.i2p.router.RouterContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Starts the real router and SAM bridge in this JVM, then opens a zero-hop stream session. Runs
 * only with {@code FROSTWIRE_I2P_LIVE=1} because it starts a real I2P router.
 */
class EmbeddedI2pRunnerLiveTest {

  private static int freePort() throws Exception {
    try (ServerSocket s = new ServerSocket(0)) {
      return s.getLocalPort();
    }
  }

  @Test
  void theRealRouterCanCreateASamSessionWhenItReportsStarted(@TempDir File dir) throws Exception {
    assumeTrue("1".equals(System.getenv("FROSTWIRE_I2P_LIVE")), "set FROSTWIRE_I2P_LIVE=1");
    int sam = freePort();
    I2pRouterLifecycle l = new I2pRouterLifecycle(new EmbeddedI2pRunner(dir, sam, freePort()));

    var readyAtHandoff = new CompletableFuture<Boolean>();
    l.addListener(
        (state, error) -> {
          if (state == State.STARTED) {
            readyAtHandoff.complete(
                RouterContext.listContexts().stream()
                    .filter(context -> dir.equals(context.getRouterDir()))
                    .anyMatch(context -> context.clientManager().isAlive()));
          } else if (state == State.OFF && error != null) {
            readyAtHandoff.completeExceptionally(new IllegalStateException(error));
          }
        });

    assertTrue(l.start());
    try {
      assertTrue(
          readyAtHandoff.get(75, TimeUnit.SECONDS),
          "when STARTED hands SAM to libtorrent, its I2P client manager must accept sessions");
      try (Socket s = new Socket("127.0.0.1", sam)) {
        s.setSoTimeout(10_000);
        PrintWriter w = new PrintWriter(s.getOutputStream(), true);
        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
        w.println("HELLO VERSION MIN=3.0 MAX=3.3");
        assertTrue(r.readLine().startsWith("HELLO REPLY RESULT=OK"));
        w.println(
            "SESSION CREATE STYLE=STREAM ID=frostwire-startup DESTINATION=TRANSIENT"
                + " SIGNATURE_TYPE=7 inbound.length=0 outbound.length=0 inbound.quantity=1"
                + " outbound.quantity=1");
        String reply = r.readLine();
        assertTrue(
            reply != null && reply.startsWith("SESSION STATUS RESULT=OK"), () -> "SAM: " + reply);

        // libtorrent looks up peers on the session's own connection.
        w.println("NAMING LOOKUP NAME=ME");
        String me = r.readLine();
        String destination = me.substring(me.indexOf("VALUE=") + "VALUE=".length());
        w.println("NAMING LOOKUP NAME=" + new Destination(destination).toBase32());
        String found = r.readLine();
        assertTrue(
            found != null
                && found.startsWith("NAMING REPLY RESULT=OK")
                && found.endsWith("VALUE=" + destination),
            () -> "SAM: " + found);
      }
    } finally {
      l.stop();
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
      while (l.getState() != State.OFF && System.nanoTime() < end) {
        Thread.sleep(50);
      }
    }
    assertEquals(State.OFF, l.getState());
    assertNull(l.getLastError());
  }

  /**
   * Regression test: stopping the built-in router must release its SAM bridge and I2CP ports so
   * starting it again in the same JVM on the same fixed ports succeeds instead of falsely reporting
   * "already in use by another program".
   */
  @Test
  void theRealRouterCanRestartOnTheSamePortsAfterStopping(@TempDir File dir) throws Exception {
    assumeTrue("1".equals(System.getenv("FROSTWIRE_I2P_LIVE")), "set FROSTWIRE_I2P_LIVE=1");
    int sam = freePort();
    int i2cp = freePort();
    EmbeddedI2pRunner runner = new EmbeddedI2pRunner(dir, sam, i2cp);
    try {
      runner.start();
      // Keep the SAM connection open across runner.stop() so the server initiates active close,
      // exercising active handler teardown and server-side TIME_WAIT on the SAM port.
      try (Socket s = new Socket("127.0.0.1", sam)) {
        s.setSoTimeout(10_000);
        PrintWriter w = new PrintWriter(s.getOutputStream(), true);
        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
        w.println("HELLO VERSION MIN=3.0 MAX=3.3");
        String reply = r.readLine();
        assertTrue(
            reply != null && reply.startsWith("HELLO REPLY RESULT=OK"), () -> "SAM: " + reply);

        runner.stop();
      }
      // Port must be free immediately after stop() returns (even with TIME_WAIT on the SAM port).
      EmbeddedI2pRunner.requireFreePort(sam, "SAM bridge");

      // Second start in the same JVM on the exact same fixed ports must succeed.
      runner.start();
      try (Socket s = new Socket("127.0.0.1", sam)) {
        s.setSoTimeout(10_000);
        PrintWriter w = new PrintWriter(s.getOutputStream(), true);
        BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream()));
        w.println("HELLO VERSION MIN=3.0 MAX=3.3");
        String reply = r.readLine();
        assertTrue(
            reply != null && reply.startsWith("HELLO REPLY RESULT=OK"), () -> "SAM: " + reply);
      }
    } finally {
      runner.stop();
    }
  }
}
