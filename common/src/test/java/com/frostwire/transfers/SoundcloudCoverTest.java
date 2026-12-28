/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The cover written into a SoundCloud song: the whole picture or none. */
class SoundcloudCoverTest {
  private static final int MEGABYTE = 1024 * 1024;

  private HttpServer server;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  @Test
  void aWholePictureIsReturned() {
    assertArrayEquals(new byte[MEGABYTE], SoundcloudDownload.downloadCoverArt(picture(1)));
  }

  @Test
  void aPictureWithoutEndIsNotKeptInMemory() {
    // Not assertNull: it would write 40 MB of numbers into its message.
    assertTrue(SoundcloudDownload.downloadCoverArt(picture(40)) == null, "it was kept");
  }

  @Test
  void noAddressIsNoCover() {
    assertNull(SoundcloudDownload.downloadCoverArt(null));
  }

  /** The address of a picture of this size, sent without saying how large it is. */
  private String picture(int megabytes) {
    server.createContext(
        "/cover.jpg",
        exchange -> {
          exchange.sendResponseHeaders(200, 0);
          try (OutputStream out = exchange.getResponseBody()) {
            for (int i = 0; i < megabytes; i++) {
              out.write(new byte[MEGABYTE]);
            }
          }
        });
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/cover.jpg";
  }
}
