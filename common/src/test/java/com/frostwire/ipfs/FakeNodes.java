/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.ipfs;

import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Servers on 127.0.0.1 that stand in for a node, good and bad ones. */
public final class FakeNodes {
  private FakeNodes() {}

  /** An HTTP server with one handler for every path, which records what it was asked. */
  public static final class Http implements AutoCloseable {
    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();

    /** {@code METHOD /path?query} of each request. */
    public final List<String> requests = new CopyOnWriteArrayList<>();

    /** Starts a server that answers with {@code handler}. */
    public Http(HttpHandler handler) throws IOException {
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      server.setExecutor(threads);
      server.createContext(
          "/",
          exchange -> {
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
            try (exchange) {
              handler.handle(exchange);
            }
          });
      server.start();
    }

    /** The server's address. */
    public IpfsAddress address() {
      return IpfsAddress.parse("127.0.0.1:" + server.getAddress().getPort());
    }

    @Override
    public void close() {
      server.stop(0);
      threads.shutdownNow();
    }
  }

  /** What a {@link Raw} server does with its only connection. */
  interface Script {
    void run(Socket socket) throws Exception;
  }

  /** A server that says exactly what the test writes, for answers no HTTP server would send. */
  static final class Raw implements AutoCloseable {
    private final ServerSocket server;

    Raw(Script script) throws IOException {
      server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
      Thread thread =
          new Thread(
              () -> {
                try (Socket socket = server.accept()) {
                  script.run(socket);
                } catch (Exception e) {
                  // the client went away, which is what some tests are about
                }
              });
      thread.setDaemon(true);
      thread.start();
    }

    /** Reads a whole request with a chunked body or none, then answers {@code answer}. */
    static Raw answering(String answer) throws IOException {
      return new Raw(
          socket -> {
            readRequest(socket.getInputStream());
            socket.getOutputStream().write(answer.getBytes(StandardCharsets.UTF_8));
          });
    }

    static void readRequest(InputStream socket) throws IOException {
      InputStream in = new java.io.BufferedInputStream(socket);
      String head = readUntil(in, "\r\n\r\n");
      if (head.contains("chunked")) {
        readUntil(in, "\r\n0\r\n\r\n");
      }
    }

    /** Reads up to {@code end} and returns the last few bytes before it. */
    private static String readUntil(InputStream in, String end) throws IOException {
      StringBuilder seen = new StringBuilder();
      while (seen.length() < end.length()
          || !seen.substring(seen.length() - end.length()).equals(end)) {
        int b = in.read();
        if (b < 0) {
          throw new IOException("cut short");
        }
        seen.append((char) b);
        if (seen.length() > 8192) {
          seen.delete(0, 4096);
        }
      }
      return seen.toString();
    }

    IpfsAddress address() {
      return IpfsAddress.parse("127.0.0.1:" + server.getLocalPort());
    }

    @Override
    public void close() throws IOException {
      server.close();
    }
  }

  /** An address nothing listens on. */
  static IpfsAddress refused() throws IOException {
    try (ServerSocket gone = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
      return IpfsAddress.parse("127.0.0.1:" + gone.getLocalPort());
    }
  }
}
