/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class I2pRouterProbeTest {
  /** A one-connection server that runs {@code handler} on the accepted socket. */
  private static ServerSocket serve(Consumer<Socket> handler) throws Exception {
    ServerSocket server = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress());
    Thread t =
        new Thread(
            () -> {
              try (Socket s = server.accept()) {
                handler.accept(s);
              } catch (Exception ignored) {
                // closed by the test
              }
            });
    t.setDaemon(true);
    t.start();
    return server;
  }

  private static int freePort() throws Exception {
    try (ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
      return s.getLocalPort();
    }
  }

  @Test
  void aSamBridgeThatAnswersHelloIsOkAndReportsItsVersion() throws Exception {
    final String[] heard = new String[1];
    try (ServerSocket server =
        serve(
            s -> {
              try {
                heard[0] =
                    new BufferedReader(
                            new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))
                        .readLine();
                s.getOutputStream().write("HELLO REPLY RESULT=OK VERSION=3.3\n".getBytes());
              } catch (Exception e) {
                throw new RuntimeException(e);
              }
            })) {
      I2pRouterProbe.Result r = I2pRouterProbe.probe("127.0.0.1", server.getLocalPort(), 2000);
      assertEquals(I2pRouterProbe.Outcome.SAM_OK, r.outcome());
      assertTrue(r.ok());
      assertEquals("3.3", r.samVersion());
      assertTrue(heard[0].startsWith("HELLO VERSION"), heard[0]);
    }
  }

  @Test
  void somethingThatDoesNotSpeakSamIsNotSam() throws Exception {
    try (ServerSocket server =
        serve(
            s -> {
              try {
                s.getOutputStream().write("HTTP/1.1 400 Bad Request\r\n".getBytes());
              } catch (Exception e) {
                throw new RuntimeException(e);
              }
            })) {
      I2pRouterProbe.Result r = I2pRouterProbe.probe("127.0.0.1", server.getLocalPort(), 2000);
      assertEquals(I2pRouterProbe.Outcome.NOT_SAM, r.outcome());
      assertFalse(r.ok());
    }
  }

  @Test
  void aSamBridgeThatRefusesHelloIsNotOk() throws Exception {
    try (ServerSocket server =
        serve(
            s -> {
              try {
                s.getOutputStream().write("HELLO REPLY RESULT=NOVERSION\n".getBytes());
              } catch (Exception e) {
                throw new RuntimeException(e);
              }
            })) {
      assertFalse(I2pRouterProbe.probe("127.0.0.1", server.getLocalPort(), 2000).ok());
    }
  }

  @Test
  void aServerThatNeverAnswersIsNotSamAndDoesNotHang() throws Exception {
    try (ServerSocket server =
        serve(
            s -> {
              try {
                Thread.sleep(3000);
              } catch (InterruptedException ignored) {
                // test over
              }
            })) {
      long start = System.nanoTime();
      I2pRouterProbe.Result r = I2pRouterProbe.probe("127.0.0.1", server.getLocalPort(), 300);
      assertEquals(I2pRouterProbe.Outcome.NOT_SAM, r.outcome());
      assertTrue((System.nanoTime() - start) / 1_000_000 < 2500, "gave up on its own");
    }
  }

  @Test
  void nothingListeningIsClosed() throws Exception {
    assertEquals(
        I2pRouterProbe.Outcome.CLOSED,
        I2pRouterProbe.probe("127.0.0.1", freePort(), freePort(), 1000).outcome());
  }

  @Test
  void aRunningConsoleWithSamSwitchedOffIsTold() throws Exception {
    // This is what a stock Java I2P router looks like: the console answers, SAM does not.
    try (ServerSocket console = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
      I2pRouterProbe.Result r =
          I2pRouterProbe.probe("127.0.0.1", freePort(), console.getLocalPort(), 1000);
      assertEquals(I2pRouterProbe.Outcome.SAM_OFF_CONSOLE_UP, r.outcome());
    }
  }

  @Test
  void everyOutcomeHasAMessageThatSaysWhatToDo() {
    for (I2pRouterProbe.Outcome o : I2pRouterProbe.Outcome.values()) {
      String text = I2pRouterProbe.describe(new I2pRouterProbe.Result(o, "3.3"), "h", 7656);
      assertFalse(text.isBlank(), o.name());
    }
    assertTrue(
        I2pRouterProbe.describe(
                new I2pRouterProbe.Result(I2pRouterProbe.Outcome.SAM_OFF_CONSOLE_UP, ""),
                "127.0.0.1",
                7656)
            .contains("SAM"));
  }
}
