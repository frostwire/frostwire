/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.UrlUtils;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Any web page can send a GET to 127.0.0.1:45099. It may offer a magnet, which asks the user, but
 * only another FrostWire may name a file: opening one adds the torrent without asking, and a
 * network path makes Windows log in to the server it names.
 */
class ExternalControlWebPageTest {

  private static final String HOST = "Host: 127.0.0.1:45099\r\n";
  private static final String OURS = "X-FrostWire-Instance: 1\r\n";

  private final List<String> calls = new CopyOnWriteArrayList<>();
  private final ExternalControl running = new ExternalControl(callback());

  @Test
  void aWebPageCannotMakeFrostWireOpenAFile() throws IOException {
    for (String file :
        List.of(
            "\\\\host\\share\\x.torrent",
            "//host/share/x.torrent",
            "/tmp/x.torrent",
            "/tmp/X.TORRENT",
            "https://example.com/a.torrent",
            "https://example.com/A.TORRENT?key=1",
            "file:///x")) {
      assertTrue(send(file, HOST + "Origin: https://example.com\r\n").startsWith("HTTP/1.1 403"));
      assertTrue(send(file, "").startsWith("HTTP/1.1 403"));
      // A page whose own domain name was pointed at 127.0.0.1 may add headers, but not this Host.
      assertTrue(send(file, "Host: example.com:45099\r\n" + OURS).startsWith("HTTP/1.1 403"));
    }
    assertEquals(List.of(), calls, "nothing is opened and the window stays where it is");
  }

  @Test
  void anotherFrostWireMayHandOverAFile() throws IOException {
    assertTrue(send("\\\\nas\\files\\x.torrent", HOST + OURS).startsWith("HTTP/1.1 200"));
    assertEquals(
        List.of("restoreApplication", "showDownloads", "handleTorrent \\\\nas\\files\\x.torrent"),
        calls);
  }

  @Test
  void aFileNamedInCapitalsIsHandedOverToo() throws IOException {
    assertTrue(send("/tmp/X.TORRENT", HOST + OURS).startsWith("HTTP/1.1 200"));
    assertEquals(
        List.of(
            "restoreApplication", "showDownloads", "handleTorrent " + new File("/tmp/X.TORRENT")),
        calls);
  }

  @Test
  void aWebLinkToATorrentIsDownloadedNotReadFromTheDisk() throws IOException {
    for (String link :
        List.of("https://example.com/a.torrent", "https://example.com/A.TORRENT?key=1")) {
      calls.clear();
      assertTrue(send(link, HOST + OURS).startsWith("HTTP/1.1 200"));
      assertEquals(
          List.of("restoreApplication", "showDownloads", "handleTorrentMagnet " + link), calls);
    }
  }

  @Test
  void aWebPageMayStillOfferAMagnet() throws IOException {
    String magnet = "magnet:?xt=urn:btih:0123456789abcdef0123456789abcdef01234567";
    assertTrue(send(magnet, "Host: localhost:45099\r\n").startsWith("HTTP/1.1 200"));
    assertEquals(
        List.of("restoreApplication", "showDownloads", "handleTorrentMagnet " + magnet), calls);
  }

  @Test
  void aRequestWithoutAnEndIsDropped() throws IOException {
    String show = "GET /show HTTP/1.1\r\n";
    assertEquals("", serve(show + "a: b\r\n".repeat(300_000) + "\r\n"));
    assertEquals("", serve(show + "a: " + "b".repeat(2_000_000) + "\r\n\r\n"));
    assertEquals("", serve("GET /" + "b".repeat(2_000_000)));
    assertEquals(List.of(), calls);
    assertTrue(serve(show + HOST + "\r\n").startsWith("HTTP/1.1 200"));
    assertEquals(List.of("restoreApplication", "showDownloads"), calls);
  }

  /** What a second FrostWire sends when a .torrent is opened on Windows or Linux. */
  @ParameterizedTest
  @ValueSource(strings = {"/tmp/50% off & más+.torrent", "/tmp/ALBUM.TORRENT"})
  @Timeout(20)
  void aFileOpenedWhileFrostWireRunsReachesIt(String file) throws Exception {
    try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      running.serverPort = server.getLocalPort();
      Thread answer =
          new Thread(
              () -> {
                try (Socket socket = server.accept()) {
                  running.serve(socket.getInputStream(), socket.getOutputStream());
                } catch (IOException e) {
                  calls.add(e.toString());
                }
              });
      answer.start();
      ExternalControl second = new ExternalControl(null);
      second.serverPort = server.getLocalPort();

      assertTrue(second.otherInstanceProbe.test(file));

      answer.join();
      assertEquals(
          List.of("restoreApplication", "showDownloads", "handleTorrent " + new File(file)), calls);
    }
  }

  private String send(String url, String headers) throws IOException {
    return serve("GET /download?url=" + UrlUtils.encode(url) + " HTTP/1.1\r\n" + headers + "\r\n");
  }

  private String serve(String request) throws IOException {
    ByteArrayOutputStream reply = new ByteArrayOutputStream();
    running.serve(new ByteArrayInputStream(request.getBytes(StandardCharsets.UTF_8)), reply);
    return reply.toString(StandardCharsets.UTF_8);
  }

  private ActivityCallback callback() {
    return (ActivityCallback)
        Proxy.newProxyInstance(
            ActivityCallback.class.getClassLoader(),
            new Class<?>[] {ActivityCallback.class},
            (proxy, method, args) -> {
              if (method.getName().equals("isRemoteDownloadsAllowed")) {
                return true;
              }
              calls.add(args == null ? method.getName() : method.getName() + " " + args[0]);
              return null;
            });
  }
}
