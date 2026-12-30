/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.search.telluride.DashSound;
import com.frostwire.transfers.TransferState;
import com.limegroup.gnutella.settings.SharingSettings;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A video that is stopped while its sound is fetched does not fetch the rest of it. */
class HttpDownloadWithSoundTest {
  private static final int BLOCKS = 300;
  @TempDir Path directory;
  private final CompletableFuture<HttpDownload> download = new CompletableFuture<>();
  private final CompletableFuture<Integer> blocksSent = new CompletableFuture<>();
  private volatile Consumer<HttpDownload> stop;
  private File previousDirectory;
  private HttpServer server;

  @BeforeEach
  void setUp() throws IOException {
    previousDirectory = SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(
        Files.createDirectory(directory.resolve("complete")).toFile());
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    server.createContext(
        "/video",
        exchange -> {
          exchange.sendResponseHeaders(200, 5);
          exchange.getResponseBody().write("video".getBytes());
          exchange.close();
        });
    server.createContext(
        "/sound",
        exchange -> {
          byte[] block = new byte[1000];
          exchange.sendResponseHeaders(200, (long) BLOCKS * block.length);
          int sent = 0;
          try (OutputStream body = exchange.getResponseBody()) {
            body.write(block);
            body.flush();
            stop.accept(download.join());
            while (++sent < BLOCKS) {
              Thread.sleep(10); // a stopped client reads on for 100 ms before it hangs up
              body.write(block);
              body.flush();
            }
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          } finally {
            blocksSent.complete(sent);
          }
        });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
    SharingSettings.TORRENT_DATA_DIR_SETTING.setValue(previousDirectory);
  }

  private void assertStops(Consumer<HttpDownload> how) throws Exception {
    stop = how;
    String url = "http://127.0.0.1:" + server.getAddress().getPort();
    HttpDownload started =
        HttpDownload.withSound(
            url + "/video",
            "clip",
            "clip.mp4",
            5,
            null,
            new DashSound(url + "/sound", "m4a", null));
    download.complete(started);

    assertTrue(blocksSent.get(20, TimeUnit.SECONDS) < BLOCKS, "all of the sound was fetched");
    long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
    while (started.getState() != TransferState.CANCELED && System.nanoTime() < end) {
      Thread.sleep(10);
    }
    assertEquals(TransferState.CANCELED, started.getState());
    assertArrayEquals(new String[0], directory.resolve("complete").toFile().list());
  }

  @Test
  void removingItEndsTheFetch() throws Exception {
    assertStops(HttpDownload::remove);
  }

  @Test
  void pausingItEndsTheFetch() throws Exception {
    assertStops(HttpDownload::pause);
  }
}
