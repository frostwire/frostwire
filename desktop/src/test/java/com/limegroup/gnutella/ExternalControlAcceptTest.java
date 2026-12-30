/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2026, FrostWire(R). All rights reserved.
 *     Licensed under the GNU General Public License v3; see the LICENSE file.
 */

package com.limegroup.gnutella;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * FrostWire goes on receiving links after a connection failed. It used to stop until it was
 * restarted, and opening a magnet started a second FrostWire.
 */
@Timeout(20)
class ExternalControlAcceptTest {
  private final AtomicInteger failures = new AtomicInteger();
  private final List<Throwable> reported = new CopyOnWriteArrayList<>();
  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final ExternalControl control = new ExternalControl(callback());
  private ServerSocket server;
  private Thread acceptThread;

  /** Fails as many times as asked before it accepts. */
  private final class FlakyServer extends ServerSocket {
    FlakyServer() throws IOException {
      super(0, 5, InetAddress.getByName("127.0.0.1"));
    }

    @Override
    public Socket accept() throws IOException {
      if (failures.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
        throw new SocketException("Software caused connection abort");
      }
      return super.accept();
    }
  }

  @BeforeEach
  void openServer() throws IOException {
    server = new FlakyServer();
    control.retryPauseMs = 1;
  }

  @AfterEach
  void closeServer() throws Exception {
    server.close();
    acceptThread.join();
  }

  private void start(Executor threads) {
    acceptThread = new Thread(() -> control.acceptAll(server, threads));
    acceptThread.setUncaughtExceptionHandler(
        (thread, e) -> {
          reported.add(e);
          throw new IllegalStateException("a report that fails");
        });
    acceptThread.start();
  }

  private String show() throws IOException {
    try (Socket socket = new Socket(server.getInetAddress(), server.getLocalPort())) {
      socket.setSoTimeout(5_000);
      socket.getOutputStream().write("GET /show HTTP/1.1\r\n\r\n".getBytes(StandardCharsets.UTF_8));
      return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @Test
  void linksStillArriveAfterFailedConnections() throws IOException {
    failures.set(3);
    start(connection -> new Thread(connection).start());

    assertTrue(show().startsWith("HTTP/1.1 200"));
    assertEquals(List.of("restoreApplication", "showDownloads"), calls);
    assertEquals(List.of(), reported);
  }

  @Test
  void linksStillArriveAfterAMomentWithoutMemory() throws IOException {
    OutOfMemoryError noMemory = new OutOfMemoryError("unable to create native thread");
    AtomicInteger started = new AtomicInteger();
    failures.set(1); // of another kind, right before
    start(
        connection -> {
          if (started.incrementAndGet() == 1) {
            throw noMemory;
          }
          new Thread(connection).start();
        });

    String dropped;
    try {
      dropped = show();
    } catch (SocketException reset) {
      dropped = "";
    }
    assertEquals("", dropped, "the connection is closed, not left waiting");
    assertTrue(show().startsWith("HTTP/1.1 200"));
    assertEquals(List.of(noMemory), reported, "the error is reported as before");
  }

  @Test
  void closingTheServerEndsTheThread() throws Exception {
    start(Runnable::run);
    assertTrue(show().startsWith("HTTP/1.1 200"));
    server.close();
    acceptThread.join(5_000);
    assertFalse(acceptThread.isAlive());
    assertEquals(List.of(), reported);
  }

  private ActivityCallback callback() {
    return (ActivityCallback)
        Proxy.newProxyInstance(
            ActivityCallback.class.getClassLoader(),
            new Class<?>[] {ActivityCallback.class},
            (proxy, method, args) -> {
              calls.add(method.getName());
              return null;
            });
  }
}
