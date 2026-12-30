/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

/** Serves a file on the loopback address, and drops the connection when a test says so. */
public final class UnsteadyServer implements AutoCloseable {
  public static final String FILE = "0123456789";

  /** The first byte that each request asked for, or null for the whole file. */
  public final List<String> requested = new CopyOnWriteArrayList<>();

  /** How many bytes each of the next requests gets before the connection drops. */
  public final Queue<Integer> drops = new ConcurrentLinkedQueue<>();

  /** Whether it can send a file from the middle on. */
  public volatile boolean ranges = true;

  /** Drop every connection after this many bytes; -1 for none. */
  public volatile int alwaysDrop = -1;

  /** What it serves. */
  public volatile String file = FILE;

  /** Names the version of the file, when not null. */
  public volatile String tag;

  /** The most bytes in one reply to a request for a range. */
  public volatile int longestRange = Integer.MAX_VALUE;

  private final HttpServer server;

  public UnsteadyServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    server.createContext("/file", this::answer);
    server.start();
  }

  public String url() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/file";
  }

  private void answer(HttpExchange exchange) throws IOException {
    String range = exchange.getRequestHeaders().getFirst("Range");
    String from = range == null ? null : range.substring("bytes=".length(), range.indexOf('-'));
    requested.add(String.valueOf(from));
    if (tag != null) {
      exchange.getResponseHeaders().add("ETag", tag);
    }
    boolean partial = from != null && ranges;
    int start = partial ? Integer.parseInt(from) : 0;
    if (start > file.length()) {
      exchange.sendResponseHeaders(416, -1);
      exchange.close();
      return;
    }
    int end = partial ? (int) Math.min(file.length(), (long) start + longestRange) : file.length();
    if (partial) {
      String content = "bytes " + start + "-" + (end - 1) + "/" + file.length();
      exchange.getResponseHeaders().add("Content-Range", content);
    }
    byte[] body = file.substring(start, end).getBytes(StandardCharsets.UTF_8);
    Integer drop = alwaysDrop >= 0 ? Integer.valueOf(alwaysDrop) : drops.poll();
    exchange.sendResponseHeaders(partial ? 206 : 200, body.length);
    exchange.getResponseBody().write(body, 0, drop == null ? body.length : drop);
    exchange.getResponseBody().flush();
    exchange.close(); // with bytes missing, this closes the connection
  }

  @Override
  public void close() {
    server.stop(0);
  }
}
