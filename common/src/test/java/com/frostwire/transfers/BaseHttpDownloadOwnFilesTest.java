/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.mp3.SoundcloudTrack;
import com.frostwire.platform.DefaultFileSystem;
import com.frostwire.platform.Platform;
import com.frostwire.platform.Platforms;
import com.frostwire.platform.SystemPaths;
import com.frostwire.util.http.UnsteadyServer;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Web downloads of the Android app with the same file name never share a file. */
class BaseHttpDownloadOwnFilesTest {
  @TempDir Path folder;
  private Platform before;

  @BeforeEach
  void setUp() throws Exception {
    SystemPaths paths =
        fake(
            SystemPaths.class,
            name -> folder.resolve(name.equals("data") ? "data" : "temp").toFile());
    DefaultFileSystem files = new DefaultFileSystem();
    before =
        platform()
            .getAndSet(fake(Platform.class, name -> name.equals("fileSystem") ? files : paths));
  }

  @AfterEach
  void tearDown() throws Exception {
    platform().set(before);
  }

  /** Platforms.set only counts the first time, and other tests need theirs back. */
  @SuppressWarnings("unchecked")
  private static AtomicReference<Platform> platform() throws ReflectiveOperationException {
    Field field = Platforms.class.getDeclaredField("platform");
    field.setAccessible(true);
    return (AtomicReference<Platform>) field.get(null);
  }

  @Test
  void soundcloudWithoutArtworkStillGetsTags() throws Exception {
    finishSoundcloudTrack(null);
  }

  @Test
  void soundcloudTaggingPreservesAnotherDownloadsTempFile() throws Exception {
    SoundcloudDownload track = new SoundcloudDownload(SoundcloudTrack.track(null));
    SoundcloudTrack.writeAudio(track.tempPath);
    Download other = new Download(track.tempPath.getName() + ".tmp");
    other.receive("two");

    track.onFinishing();
    other.finishNow();

    SoundcloudTrack.assertTrackTags(track.getSavePath());
    assertContent("two", other);
  }

  @Test
  void soundcloudWithMissingArtworkStillGetsTags() throws Exception {
    try (UnsteadyServer server = new UnsteadyServer()) {
      finishSoundcloudTrack(server.url().replace("/file", "/missing-large.jpg"));
    }
  }

  private static void finishSoundcloudTrack(String artwork) throws Exception {
    SoundcloudDownload download = new SoundcloudDownload(SoundcloudTrack.track(artwork));
    SoundcloudTrack.writeAudio(download.tempPath);
    download.onFinishing();
    SoundcloudTrack.assertTrackTags(download.getSavePath());
  }

  @Test
  void twoUnfinishedDownloadsOfOneNameHaveTheirOwnFiles() throws IOException {
    Download first = new Download("song.mp3");
    Download second = new Download("song.mp3");
    assertNotEquals(first.savePath, second.savePath);
    assertNotEquals(first.tempPath, second.tempPath);

    second.receive("two");
    first.receive("one");
    second.finishNow();
    first.finishNow();

    assertEquals("song.mp3", first.getSavePath().getName());
    assertContent("one", first);
    assertEquals("song (1).mp3", second.getSavePath().getName());
    assertContent("two", second);
  }

  @Test
  void removingAnUnfinishedDownloadLeavesTheFileSomebodyElsePutThere() throws IOException {
    Download download = new Download("song.mp3");
    Files.writeString(download.getSavePath().toPath(), "a torrent's file");

    download.remove(true);

    assertEquals("a torrent's file", Files.readString(download.getSavePath().toPath()));
  }

  /** Such as while the cover is added to a song. */
  @Test
  void aDownloadRemovedWhileItsFileIsWorkedOnKeepsItsNamesUntilThatEnds() throws Exception {
    CountDownLatch working = new CountDownLatch(1);
    CountDownLatch goOn = new CountDownLatch(1);
    Download removed =
        new Download("song.mp3") {
          @Override
          protected void onFinishing() {
            working.countDown();
            try {
              goOn.await();
              receive("tagged"); // the work writes the file again
            } catch (IOException | InterruptedException e) {
              throw new IllegalStateException(e);
            }
            super.onFinishing();
          }
        };
    removed.receive("one");
    removed.finish();
    assertTrue(working.await(10, TimeUnit.SECONDS));

    removed.remove(true);
    Download next = new Download("song.mp3");
    assertNotEquals(removed.tempPath, next.tempPath);
    assertNotEquals(removed.savePath, next.savePath);
    next.receive("two");
    goOn.countDown();

    String name = "";
    for (int i = 0; i < 500 && !name.equals("song.mp3"); i++) {
      Thread.sleep(20);
      Download later = new Download("song.mp3");
      name = later.savePath.getName();
      later.remove(true);
    }
    assertEquals("song.mp3", name);
    assertFalse(removed.tempPath.exists());
    assertFalse(removed.savePath.exists());
    next.finishNow();
    assertContent("two", next);
  }

  @Test
  void aFileThatAppearsUnderTheNameIsNotReplaced() throws IOException {
    Download download = new Download("song.mp3");
    File other = download.getSavePath();
    Files.writeString(other.toPath(), "other");
    download.receive("mine");

    download.finishNow();

    assertEquals("other", Files.readString(other.toPath()));
    assertEquals("song (1).mp3", download.getSavePath().getName());
    assertContent("mine", download);
  }

  @Test
  void theNameIsFreeAfterACancelOrAnError() throws IOException {
    Download canceled = new Download("song.mp3");
    canceled.receive("half");
    canceled.remove(true);
    assertFalse(canceled.tempPath.exists());

    Download failed = new Download("song.mp3");
    assertEquals("song.mp3", failed.getSavePath().getName());
    failed.error(new IOException("broken"));

    assertEquals("song.mp3", new Download("song.mp3").getSavePath().getName());
  }

  @Test
  void aDownloadGoesOnAfterTheConnectionIsLost() throws Exception {
    try (UnsteadyServer server = new UnsteadyServer()) {
      server.drops.addAll(List.of(5, 2));
      assertDownloads(server);
      assertEquals(List.of("null", "5", "7"), server.requested);

      server.ranges = false; // it can't continue, so it has to send the file again
      server.drops.add(5);
      assertDownloads(server);
    }
  }

  private static void assertDownloads(UnsteadyServer server) throws Exception {
    CountDownLatch ended = new CountDownLatch(1);
    HttpDownload download =
        new HttpDownload(new BaseHttpDownload.Info(server.url(), "clip.mp4", "clip", 10)) {
          @Override
          long firstWait() {
            return 1;
          }
        };
    download.addListener(
        new TransferStateListener() {
          @Override
          public void onTransferStateChanged(Transfer t, TransferState from, TransferState to) {
            if (download.isComplete()) {
              ended.countDown();
            }
          }

          @Override
          public void onTransferProgressChanged(Transfer t, int progress) {}
        });
    download.start();
    assertTrue(ended.await(10, TimeUnit.SECONDS));
    assertEquals(TransferState.COMPLETE, download.getState());
    assertEquals(UnsteadyServer.FILE, Files.readString(download.getSavePath().toPath()));
    assertEquals(UnsteadyServer.FILE.length(), download.getBytesReceived());
  }

  /** It went on showing the last speed while something else was done to the file. */
  @Test
  void onlyADownloadThatReceivesDataHasASpeed() {
    Download download = new Download("song.mp3");
    download.state = TransferState.DOWNLOADING;
    download.stat.update(Long.MAX_VALUE / 2000);
    assertTrue(download.getDownloadSpeed() > 0);

    download.state = TransferState.FINISHING;

    assertEquals(0, download.getDownloadSpeed());
  }

  private static void assertContent(String expected, Download download) throws IOException {
    assertEquals(TransferState.COMPLETE, download.getState());
    assertArrayEquals(expected.getBytes(), Files.readAllBytes(download.getSavePath().toPath()));
  }

  private static <T> T fake(Class<T> type, java.util.function.Function<String, Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> answer.apply(method.getName())));
  }

  private static class Download extends HttpDownload {
    Download(String name) {
      super(new Info("http://127.0.0.1:1/unused", name, name, 3));
    }

    void receive(String content) throws IOException {
      Files.writeString(tempPath.toPath(), content);
    }

    void finishNow() {
      onFinishing();
    }
  }
}
