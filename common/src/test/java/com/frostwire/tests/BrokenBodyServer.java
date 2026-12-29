/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Arrays;
import java.util.zip.GZIPOutputStream;

/**
 * A loopback web server that closes the connection halfway through each body, in the way that the
 * path asks for: {@code /length}, {@code /chunked} or {@code /gzip}. {@code /whole} and {@code
 * /both} (chunked, with a wrong length) send all.
 */
public final class BrokenBodyServer implements AutoCloseable {
  private final ServerSocket server;
  private final byte[] body;

  public BrokenBodyServer(String body) throws IOException {
    this.body = body.getBytes(UTF_8);
    server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
    Thread thread = new Thread(this::serve, "BrokenBodyServer");
    thread.setDaemon(true);
    thread.start();
  }

  public String url(String path) {
    return "http://127.0.0.1:" + server.getLocalPort() + path;
  }

  private void serve() {
    while (!server.isClosed()) {
      try (Socket socket = server.accept()) {
        String path = readRequest(socket.getInputStream()).split(" ")[1];
        OutputStream out = socket.getOutputStream();
        byte[] half = Arrays.copyOf(body, body.length / 2);
        switch (path) {
          case "/whole" -> send(out, "Content-Length: " + body.length, body);
          case "/length" -> send(out, "Content-Length: " + body.length, half);
          case "/both" -> {
            // Allowed by no standard, but the chunks count: the body is whole.
            String wrong = "Transfer-Encoding: chunked\r\nContent-Length: " + 2 * body.length;
            send(out, wrong, (Integer.toHexString(body.length) + "\r\n").getBytes(UTF_8));
            out.write(body);
            out.write("\r\n0\r\n\r\n".getBytes(UTF_8));
          }
          case "/chunked" -> {
            send(out, "Transfer-Encoding: chunked", new byte[0]);
            out.write((Integer.toHexString(body.length) + "\r\n").getBytes(UTF_8));
            out.write(half);
          }
          case "/gzip" -> {
            ByteArrayOutputStream zipped = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(zipped)) {
              gzip.write(body);
            }
            byte[] all = zipped.toByteArray();
            send(out, "Content-Encoding: gzip", Arrays.copyOf(all, all.length - 12));
          }
          default -> throw new IllegalArgumentException(path);
        }
        out.flush();
      } catch (IOException e) {
        // The client went away, or the test is over.
      }
    }
  }

  private static void send(OutputStream out, String header, byte[] bytes) throws IOException {
    String head = "HTTP/1.1 200 OK\r\nConnection: close\r\n" + header + "\r\n\r\n";
    out.write(head.getBytes(UTF_8));
    out.write(bytes);
  }

  private static String readRequest(InputStream in) throws IOException {
    StringBuilder request = new StringBuilder();
    while (request.indexOf("\r\n\r\n") < 0) {
      int c = in.read();
      if (c < 0) {
        throw new IOException("no request");
      }
      request.append((char) c);
    }
    return request.toString();
  }

  @Override
  public void close() throws IOException {
    server.close();
  }
}
