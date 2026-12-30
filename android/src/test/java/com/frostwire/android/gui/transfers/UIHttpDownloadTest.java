/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui.transfers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyByte;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.frostwire.android.gui.services.Engine;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.android.util.TorrentUtils;
import com.frostwire.frostclick.Slide;
import com.frostwire.platform.FileSystem;
import com.frostwire.platform.Platforms;
import com.frostwire.search.CompositeFileSearchResult;
import com.frostwire.search.HttpSearchResult;
import com.frostwire.search.telluride.DashMux;
import com.frostwire.search.telluride.TellurideSearchResult;
import com.frostwire.transfers.TransferState;
import com.frostwire.util.HttpClientFactory;
import com.frostwire.util.http.HttpClient;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class UIHttpDownloadTest {
  private File dir;
  private FileSystem fs;
  private Engine engine;
  private TransferManager manager;
  private MockedStatic<Platforms> platforms;
  private MockedStatic<Engine> engineStatic;
  private MockedStatic<TorrentUtils> torrentUtils;
  private MockedStatic<SystemUtils> system;
  private final List<Runnable> posted = new ArrayList<>();

  @Before
  public void setUp() throws IOException {
    dir = Files.createTempDirectory("uihttp").toFile();
    fs = mock(FileSystem.class);
    when(fs.isDirectory(any())).thenReturn(true);
    when(fs.copy(any(), any())).thenReturn(true);
    when(fs.delete(any())).thenReturn(true);
    platforms = mockStatic(Platforms.class);
    platforms.when(Platforms::data).thenReturn(new File(dir, "data"));
    platforms.when(Platforms::temp).thenReturn(new File(dir, "temp"));
    platforms.when(Platforms::fileSystem).thenReturn(fs);
    engine = mock(Engine.class);
    engineStatic = mockStatic(Engine.class);
    engineStatic.when(Engine::instance).thenReturn(engine);
    torrentUtils = mockStatic(TorrentUtils.class);
    system = mockStatic(SystemUtils.class);
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            call -> {
              posted.add(call.getArgument(1));
              return null;
            });
    manager = mock(TransferManager.class);
  }

  @After
  public void tearDown() {
    system.close();
    torrentUtils.close();
    engineStatic.close();
    platforms.close();
    deleteRecursively(dir);
  }

  @Test
  public void searchResultConstructorCopiesTheResultIntoTheTransfer() {
    HttpSearchResult sr = mock(HttpSearchResult.class);
    when(sr.getDownloadUrl()).thenReturn("https://example.invalid/a.mp3");
    when(sr.getFilename()).thenReturn("a.mp3");
    when(sr.getDisplayName()).thenReturn("A song");
    when(sr.getSize()).thenReturn(77L);
    UIHttpDownload d = new UIHttpDownload(manager, sr);
    assertEquals("https://example.invalid/a.mp3", d.getDownloadUrl());
    assertEquals("A song", d.getDisplayName());
    assertEquals(77, d.getSize());
    assertEquals(TransferState.WAITING, d.getState());
    assertEquals("a.mp3", d.getSavePath().getName());
  }

  @Test
  public void compositeConstructorUsesTheHttpUrlOrNone() {
    CompositeFileSearchResult sr = mock(CompositeFileSearchResult.class);
    when(sr.getHttpDownloadUrl()).thenReturn(Optional.of("https://example.invalid/b.mp4"));
    when(sr.getFilename()).thenReturn("b.mp4");
    when(sr.getDisplayName()).thenReturn("A video");
    when(sr.getSize()).thenReturn(5L);
    UIHttpDownload d = new UIHttpDownload(manager, sr);
    assertEquals("https://example.invalid/b.mp4", d.getDownloadUrl());
    when(sr.getHttpDownloadUrl()).thenReturn(Optional.empty());
    assertEquals(null, new UIHttpDownload(manager, sr).getDownloadUrl());
  }

  @Test
  public void slideConstructorPrefersTheHttpUrlOverTheTorrent() {
    Slide slide = new Slide();
    slide.title = "Slide";
    slide.size = 9;
    slide.httpDownloadURL = "https://example.invalid/dir/file.zip";
    slide.torrent = "https://example.invalid/file.torrent";
    UIHttpDownload http = new UIHttpDownload(manager, slide);
    assertEquals("https://example.invalid/dir/file.zip", http.getDownloadUrl());
    assertEquals("file.zip", http.getSavePath().getName());
    slide.httpDownloadURL = null;
    UIHttpDownload torrent = new UIHttpDownload(manager, slide);
    assertEquals("https://example.invalid/file.torrent", torrent.getDownloadUrl());
    assertEquals("file.torrent", torrent.getSavePath().getName());
  }

  @Test
  public void removingACancelledTransferUnregistersItFromTheManager() {
    HttpSearchResult sr = plainResult("c.mp3", null);
    UIHttpDownload d = new UIHttpDownload(manager, sr);
    d.remove(false);
    assertEquals(TransferState.CANCELED, d.getState());
    assertTrue(d.isComplete());
    verify(manager).remove(d);
  }

  @Test
  public void completingATransferAnnouncesAndSeedsIt() {
    UIHttpDownload d = new UIHttpDownload(manager, plainResult("d.mp3", null));
    d.moveAndComplete(new File(dir, "temp/d.mp3"), d.getSavePath());
    assertEquals(TransferState.COMPLETE, d.getState());
    verify(manager).incrementDownloadsToReview();
    verify(engine).notifyDownloadFinished("d.mp3 title", d.getSavePath());
    torrentUtils.verify(
        () ->
            TorrentUtils.seedFinishedHttpDownloadIfEnabled(
                eq(d.getSavePath()), eq("d.mp3 title"), anyByte(), eq(manager), eq(d)));
    assertEquals("no thumbnail, no sidecar download", 0, posted.size());
  }

  @Test
  public void aFailedCopyDoesNotAnnounceTheDownload() {
    when(fs.copy(any(), any())).thenReturn(false);
    UIHttpDownload d = new UIHttpDownload(manager, plainResult("e.mp3", null));
    d.moveAndComplete(new File(dir, "temp/e.mp3"), d.getSavePath());
    assertEquals(TransferState.ERROR_MOVING_INCOMPLETE, d.getState());
    verify(manager, never()).incrementDownloadsToReview();
  }

  @Test
  public void mediaScanRunsOnNewerAndroidWhenAContextExists() {
    system.when(SystemUtils::hasAndroid11OrNewer).thenReturn(true);
    system.when(SystemUtils::getApplicationContext).thenReturn(null);
    UIHttpDownload d = new UIHttpDownload(manager, plainResult("f.mp3", null));
    d.moveAndComplete(new File(dir, "temp/f.mp3"), d.getSavePath());
    assertEquals(TransferState.COMPLETE, d.getState());
    assertEquals("no context: the scan and the sidecar are skipped", 0, posted.size());
  }

  @Test
  public void aThumbnailIsSavedNextToTheFileAsAHiddenSidecar() throws Exception {
    try (ServerSocket server = serve(ok("art-bytes".length()), "art-bytes")) {
      UIHttpDownload d = finished("g.mp3", server);
      assertEquals("art-bytes", Files.readString(sidecar(d).toPath()));
      assertEquals("it does not wait in a queue shared with others", 0, posted.size());
    }
  }

  @Test
  public void aThumbnailThatBreaksOffLeavesNoFile() throws Exception {
    try (ServerSocket server = serve(ok(1000), "only the start")) {
      assertFalse(sidecar(finished("j.mp3", server)).exists());
    }
  }

  @Test
  public void anEmptyThumbnailOrAnErrorPageLeavesNoFile() throws Exception {
    try (ServerSocket server = serve(ok(0), "")) {
      assertFalse(sidecar(finished("k.mp3", server)).exists());
    }
    String notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 4\r\nConnection: close\r\n\r\n";
    try (ServerSocket server = serve(notFound, "oops")) {
      assertFalse(sidecar(finished("l.mp3", server)).exists());
    }
  }

  @Test
  public void theThumbnailOfADeletedFileWithTheSameNameIsReplaced() throws Exception {
    File old = new File(dir, "data/.m.mp3.art");
    old.getParentFile().mkdirs();
    Files.write(old.toPath(), new byte[] {1});
    try (ServerSocket server = serve(ok("new".length()), "new")) {
      UIHttpDownload d = finished("m.mp3", server);
      assertEquals(old, sidecar(d));
      assertEquals("new", Files.readString(old.toPath()));
    }

    UIHttpDownload without = new UIHttpDownload(manager, plainResult("m.mp3", null));
    finish(without);
    assertFalse("no picture is better than the deleted file's", old.exists());
  }

  @Test
  public void aFileThatCouldNotBeSavedGetsNoThumbnail() throws Exception {
    when(fs.copy(any(), any())).thenReturn(false);
    try (ServerSocket server = serve(ok(3), "art")) {
      assertFalse(sidecar(finished("n.mp3", server)).exists());
    }
  }

  @Test
  public void anUnreachableThumbnailIsIgnored() {
    UIHttpDownload d =
        new UIHttpDownload(manager, plainResult("h.mp3", "http://127.0.0.1:1/missing.jpg"));
    finish(d);
    assertEquals(TransferState.COMPLETE, d.getState());
    assertFalse(sidecar(d).exists());
  }

  private UIHttpDownload finished(String filename, ServerSocket thumbnails) {
    new File(dir, "data").mkdirs();
    String url = "http://127.0.0.1:" + thumbnails.getLocalPort() + "/art.jpg";
    UIHttpDownload d = new UIHttpDownload(manager, plainResult(filename, url));
    finish(d);
    return d;
  }

  /** Completes the download, and whatever it left for another thread. */
  private void finish(UIHttpDownload d) {
    d.moveAndComplete(new File(dir, "temp/" + d.getSavePath().getName()), d.getSavePath());
    posted.forEach(Runnable::run);
  }

  private static File sidecar(UIHttpDownload d) {
    return new File(d.getSavePath().getParent(), "." + d.getSavePath().getName() + ".art");
  }

  private static String ok(int length) {
    return "HTTP/1.1 200 OK\r\nContent-Length: " + length + "\r\nConnection: close\r\n\r\n";
  }

  /** A server that gives this answer to every request, then closes the connection. */
  private static ServerSocket serve(String head, String body) throws IOException {
    return serve(out -> out.write((head + body).getBytes(StandardCharsets.UTF_8)));
  }

  private interface Answer {
    void write(OutputStream out) throws IOException;
  }

  private static ServerSocket serve(Answer answer) throws IOException {
    ServerSocket server = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
    Thread thread =
        new Thread(
            () -> {
              while (!server.isClosed()) {
                try (Socket socket = server.accept()) {
                  if (socket.getInputStream().read(new byte[4096]) > 0) {
                    answer.write(socket.getOutputStream());
                  }
                } catch (IOException closed) {
                  // by the test, or by the client
                }
              }
            });
    thread.setDaemon(true);
    thread.start();
    return server;
  }

  @Test
  public void aSilentDashVideoGetsItsAudioMuxedIn() throws Exception {
    TellurideSearchResult sr = telluride("v.mp4");
    UIHttpDownload d = new UIHttpDownload(manager, sr);
    File video = downloadedVideo(d);
    HttpClient client = mock(HttpClient.class);
    try (MockedStatic<HttpClientFactory> http = mockStatic(HttpClientFactory.class);
        MockedStatic<DashMux> mux = mockStatic(DashMux.class)) {
      http.when(() -> HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD))
          .thenReturn(client);
      mux.when(() -> DashMux.muxIfSupported(any(), any(), any(), any(), any()))
          .thenAnswer(
              call -> {
                Files.write(((File) call.getArgument(4)).toPath(), new byte[] {9, 9});
                return true;
              });
      d.onFinishing();
    }
    verify(client).save(eq("https://example.invalid/audio"), any(File.class), eq(false), any());
    assertEquals("merged file replaced the video", 2, video.length());
    assertEquals(TransferState.COMPLETE, d.getState());
    verify(engine).notifyDownloadFinished(any(), eq(d.getSavePath()));
  }

  @Test
  public void anUnsupportedMuxKeepsTheSilentVideo() throws Exception {
    UIHttpDownload d = new UIHttpDownload(manager, telluride("w.mp4"));
    File video = downloadedVideo(d);
    try (MockedStatic<HttpClientFactory> http = mockStatic(HttpClientFactory.class);
        MockedStatic<DashMux> mux = mockStatic(DashMux.class)) {
      http.when(() -> HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD))
          .thenReturn(mock(HttpClient.class));
      mux.when(() -> DashMux.muxIfSupported(any(), any(), any(), any(), any())).thenReturn(false);
      d.onFinishing();
    }
    assertEquals(1, video.length());
    assertEquals(TransferState.COMPLETE, d.getState());
  }

  @Test
  public void aFailingAudioFetchIsRetriedThreeTimesThenGivenUp() throws Exception {
    UIHttpDownload d = new UIHttpDownload(manager, telluride("x.mp4"));
    File video = downloadedVideo(d);
    HttpClient client = mock(HttpClient.class);
    org.mockito.Mockito.doThrow(new IOException("throttled"))
        .when(client)
        .save(any(), any(File.class), org.mockito.ArgumentMatchers.anyBoolean(), any());
    try (MockedStatic<HttpClientFactory> http = mockStatic(HttpClientFactory.class)) {
      http.when(() -> HttpClientFactory.newInstance(HttpClientFactory.HttpContext.DOWNLOAD))
          .thenReturn(client);
      d.onFinishing();
    }
    verify(client, org.mockito.Mockito.times(3))
        .save(any(), any(File.class), org.mockito.ArgumentMatchers.anyBoolean(), any());
    verify(client).save(any(), any(File.class), eq(false), any());
    assertEquals(1, video.length());
    assertEquals(TransferState.COMPLETE, d.getState());
  }

  @Test
  public void aSoundThatCannotBeMergedIsFetchedOnce() throws Exception {
    AtomicInteger requests = new AtomicInteger();
    try (ServerSocket server =
        serve(
            out -> {
              requests.incrementAndGet();
              out.write((ok(5) + "noise").getBytes(StandardCharsets.UTF_8));
            })) {
      UIHttpDownload d = withSoundFrom(server);
      d.onFinishing();
      assertEquals(TransferState.COMPLETE, d.getState());
      assertEquals(1, downloaded(d).length());
    }
    assertEquals(1, requests.get());
  }

  @Test
  public void removingTheDownloadEndsTheFetchOfItsSound() throws Exception {
    byte[] block = new byte[1000];
    int blocks = 300;
    AtomicInteger sent = new AtomicInteger();
    CompletableFuture<Void> fetching = new CompletableFuture<>();
    CompletableFuture<Void> removed = new CompletableFuture<>();
    try (ServerSocket server =
        serve(
            out -> {
              out.write(ok(blocks * block.length).getBytes(StandardCharsets.UTF_8));
              out.write(block);
              fetching.complete(null);
              removed.join();
              while (sent.incrementAndGet() < blocks) {
                // a stopped client reads on for 100 ms before it hangs up
                LockSupport.parkNanos(10_000_000);
                out.write(block);
              }
            })) {
      UIHttpDownload d = withSoundFrom(server);
      CompletableFuture<Void> finishing = CompletableFuture.runAsync(d::onFinishing);
      fetching.get(20, TimeUnit.SECONDS);
      d.remove(false); // here, because Platforms is replaced only for this thread
      removed.complete(null);
      finishing.get(20, TimeUnit.SECONDS);
      assertEquals(TransferState.CANCELED, d.getState());
      assertEquals(1, downloaded(d).getParentFile().list().length);
    }
    assertTrue("the server went on", sent.get() > 0);
    assertTrue("all of the sound was fetched", sent.get() < blocks);
    verify(engine, never()).notifyDownloadFinished(any(), any());
  }

  private UIHttpDownload withSoundFrom(ServerSocket server) throws IOException {
    TellurideSearchResult sr = telluride("s.mp4");
    when(sr.getMuxAudioUrl()).thenReturn("http://127.0.0.1:" + server.getLocalPort() + "/sound");
    UIHttpDownload d = new UIHttpDownload(manager, sr);
    downloadedVideo(d);
    return d;
  }

  private File downloaded(UIHttpDownload d) {
    return new File(dir, "temp/" + d.getSavePath().getName());
  }

  /** Writes the file that is there when a download finishes. */
  private File downloadedVideo(UIHttpDownload d) throws IOException {
    File video = downloaded(d);
    video.getParentFile().mkdirs();
    Files.write(video.toPath(), new byte[] {1});
    return video;
  }

  /** "Clear all finished" removes those that are complete, which left this one silent. */
  @Test
  public void aVideoIsNotCompleteBeforeItHasItsSound() throws Exception {
    AtomicReference<TransferState> during = new AtomicReference<>();
    CompletableFuture<UIHttpDownload> download = new CompletableFuture<>();
    try (ServerSocket server =
        serve(
            out -> {
              during.set(download.join().getState());
              out.write((ok(5) + "noise").getBytes(StandardCharsets.UTF_8));
            })) {
      UIHttpDownload d = withSoundFrom(server);
      download.complete(d);
      d.onFinishing();
      assertEquals(TransferState.COMPLETE, d.getState());
    }
    assertNotEquals(TransferState.COMPLETE, during.get());
  }

  @Test
  public void noMuxHappensWithoutAnAudioSiblingOrWithoutTheVideoFile() throws Exception {
    // video-only result but the downloaded file is missing
    UIHttpDownload missing = new UIHttpDownload(manager, telluride("y.mp4"));
    try (MockedStatic<HttpClientFactory> http = mockStatic(HttpClientFactory.class)) {
      missing.onFinishing();
      http.verifyNoInteractions();
    }
    // Telluride result that does not need muxing
    TellurideSearchResult plain = mock(TellurideSearchResult.class);
    when(plain.needsAudioMux()).thenReturn(false);
    when(plain.getFilename()).thenReturn("z.mp4");
    when(plain.getDisplayName()).thenReturn("z");
    when(plain.getHttpHeaders()).thenReturn(Collections.singletonMap("k", "v"));
    UIHttpDownload d = new UIHttpDownload(manager, plain);
    File video = downloadedVideo(d);
    try (MockedStatic<HttpClientFactory> http = mockStatic(HttpClientFactory.class)) {
      d.onFinishing();
      http.verifyNoInteractions();
    }
  }

  private TellurideSearchResult telluride(String filename) {
    TellurideSearchResult sr = mock(TellurideSearchResult.class);
    Map<String, String> headers = new HashMap<>();
    headers.put("Referer", "https://example.invalid/");
    when(sr.needsAudioMux()).thenReturn(true);
    when(sr.getMuxAudioUrl()).thenReturn("https://example.invalid/audio");
    when(sr.getMuxAudioExt()).thenReturn("m4a");
    when(sr.getMuxAudioHeaders()).thenReturn(headers);
    when(sr.getFilename()).thenReturn(filename);
    when(sr.getDisplayName()).thenReturn(filename + " title");
    when(sr.getHttpHeaders()).thenReturn(headers);
    return sr;
  }

  private static HttpSearchResult plainResult(String filename, String thumbnail) {
    HttpSearchResult sr = mock(HttpSearchResult.class);
    when(sr.getDownloadUrl()).thenReturn("https://example.invalid/" + filename);
    when(sr.getFilename()).thenReturn(filename);
    when(sr.getDisplayName()).thenReturn(filename + " title");
    when(sr.getThumbnailUrl()).thenReturn(thumbnail);
    return sr;
  }

  private static void deleteRecursively(File f) {
    File[] children = f.listFiles();
    if (children != null) {
      for (File c : children) {
        deleteRecursively(c);
      }
    }
    f.delete();
  }
}
