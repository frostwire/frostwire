/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.mp3.ID3v2;
import com.frostwire.mp3.SoundcloudTrack;
import com.sun.net.httpserver.HttpServer;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** SoundCloud MP3 metadata survives missing, failed and oversized covers. */
class SoundcloudTagsTest {
  private static final int MEGABYTE = 1024 * 1024;

  @TempDir Path directory;
  private HttpServer server;

  @BeforeEach
  void start() throws IOException {
    server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.start();
  }

  @AfterEach
  void stop() {
    server.stop(0);
  }

  @Test
  void noAddressIsNoCover() throws Exception {
    assertNull(savedTags(null).getAlbumImage());
  }

  @Test
  void missingPictureLeavesTheTextTags() throws Exception {
    server.createContext(
        "/cover-t300x300.jpg",
        exchange -> {
          exchange.sendResponseHeaders(404, -1);
          exchange.close();
        });
    assertNull(savedTags(coverUrl()).getAlbumImage());
  }

  @Test
  void aWholePictureIsEmbedded() throws Exception {
    assertArrayEquals(new byte[MEGABYTE], savedTags(picture(1)).getAlbumImage());
  }

  @Test
  void anOversizedPictureLeavesTheTextTags() throws Exception {
    // Avoid printing 40 MB of numbers on failure.
    assertTrue(savedTags(picture(40)).getAlbumImage() == null, "the picture was kept");
  }

  @Test
  void invalidAudioIsLeftAlone() throws Exception {
    byte[] audio = {1, 2, 3};
    Path input = Files.write(directory.resolve("invalid.mp3"), audio);
    File output = directory.resolve("tagged.mp3").toFile();
    assertFalse(SoundcloudTags.write(SoundcloudTrack.track(null), input.toFile(), output));
    assertArrayEquals(audio, Files.readAllBytes(input));
  }

  @Test
  void outOfMemoryWhileSavingFallsBackToOriginalAudio() throws Exception {
    File input = directory.resolve("track.mp3").toFile();
    SoundcloudTrack.writeAudio(input);
    byte[] audio = Files.readAllBytes(input.toPath());
    File output =
        new File(directory.toFile(), "tagged.mp3") {
          @Override
          public String getAbsolutePath() {
            throw new OutOfMemoryError("simulated tagging failure");
          }
        };
    assertFalse(SoundcloudTags.write(SoundcloudTrack.track(null), input, output));
    assertArrayEquals(audio, Files.readAllBytes(input.toPath()));
  }

  @Test
  void aFailedWriteLeavesTheOriginalAudio() throws Exception {
    File input = directory.resolve("track.mp3").toFile();
    SoundcloudTrack.writeAudio(input);
    byte[] audio = Files.readAllBytes(input.toPath());
    assertFalse(SoundcloudTags.write(SoundcloudTrack.track(null), input, directory.toFile()));
    assertArrayEquals(audio, Files.readAllBytes(input.toPath()));
  }

  private ID3v2 savedTags(String artwork) throws Exception {
    File input = directory.resolve("track.mp3").toFile();
    File output = directory.resolve("tagged.mp3").toFile();
    SoundcloudTrack.writeAudio(input);
    assertTrue(SoundcloudTags.write(SoundcloudTrack.track(artwork), input, output));
    return SoundcloudTrack.assertTrackTags(output);
  }

  private String coverUrl() {
    return "http://127.0.0.1:" + server.getAddress().getPort() + "/cover-large.jpg";
  }

  /** The address of a picture of this size, sent without saying how large it is. */
  private String picture(int megabytes) {
    server.createContext(
        "/cover-t300x300.jpg",
        exchange -> {
          exchange.sendResponseHeaders(200, 0);
          try (OutputStream out = exchange.getResponseBody()) {
            for (int i = 0; i < megabytes; i++) {
              out.write(new byte[MEGABYTE]);
            }
          }
        });
    return coverUrl();
  }
}
