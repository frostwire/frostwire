/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.telluride;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A video whose sound is a file of its own gets it, or stays as it is. */
class DashSoundTest {
  @TempDir File folder;
  private final AtomicInteger requests = new AtomicInteger();
  private HttpServer server;
  private volatile byte[] sound;
  private volatile int failures;
  private byte[] silent;
  private File video;

  @BeforeEach
  void setUp() throws IOException {
    sound = fixture("a-in.m4a");
    silent = fixture("v-in.mp4");
    video = new File(folder, "video.mp4");
    Files.write(video.toPath(), silent);
    server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
    server.createContext(
        "/sound",
        exchange -> {
          boolean fails = requests.incrementAndGet() <= failures;
          exchange.sendResponseHeaders(fails ? 503 : 200, fails ? -1 : sound.length);
          if (!fails) {
            exchange.getResponseBody().write(sound);
          }
          exchange.close();
        });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  private static byte[] fixture(String name) throws IOException {
    try (InputStream in = DashSoundTest.class.getResourceAsStream("/mp4/" + name)) {
      return in.readAllBytes();
    }
  }

  private boolean addSound(String extension, BooleanSupplier canceled) {
    String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/sound";
    return new DashSound(url, extension, Map.of()).addTo(video, canceled);
  }

  private void assertSilent() throws IOException {
    assertArrayEquals(silent, Files.readAllBytes(video.toPath()));
    assertNothingLeft();
  }

  private void assertNothingLeft() {
    assertArrayEquals(new String[] {"video.mp4"}, folder.list());
  }

  @Test
  void theVideoGetsItsSound() throws IOException {
    assertTrue(addSound("m4a", () -> false));

    assertTrue(Files.size(video.toPath()) > silent.length);
    assertEquals(1, requests.get());
    assertNothingLeft();
  }

  @Test
  void aFailedFetchIsTriedAgain() {
    failures = 2;

    assertTrue(addSound("m4a", () -> false));

    assertEquals(3, requests.get());
    assertNothingLeft();
  }

  @Test
  void itGivesUpAfterThreeFailedFetches() throws IOException {
    failures = 3;

    assertFalse(addSound("m4a", () -> false));

    assertEquals(3, requests.get());
    assertSilent();
  }

  @Test
  void aSoundThatCannotBeMergedIsFetchedOnce() throws IOException {
    sound = "noise".getBytes();

    assertFalse(addSound("m4a", () -> false));

    assertEquals(1, requests.get());
    assertSilent();
  }

  @Test
  void aKindThatDoesNotFitTheVideoIsNotMerged() throws IOException {
    assertFalse(addSound("webm", () -> false));

    assertEquals(1, requests.get());
    assertSilent();
  }

  @Test
  void nothingIsFetchedForAVideoThatIsGone() {
    assertTrue(video.delete());

    assertFalse(addSound("m4a", () -> false));

    assertEquals(0, requests.get());
  }

  @Test
  void nothingIsFetchedOnceItIsCanceled() throws IOException {
    assertFalse(addSound("m4a", () -> true));

    assertEquals(0, requests.get());
    assertSilent();
  }

  @Test
  void aSoundIsNotMergedAfterACancel() throws IOException {
    assertFalse(addSound("m4a", () -> requests.get() > 0));

    assertEquals(1, requests.get());
    assertSilent();
  }

  @Test
  void aVideoThatIsCanceledDuringTheMergeIsNotReplaced() throws IOException {
    File merged = new File(folder, ".mux-video.mp4.merged.mp4");

    assertFalse(addSound("m4a", merged::exists));

    assertSilent();
  }
}
