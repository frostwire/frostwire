/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.frostwire.search.telluride.TellurideSearchResult;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Test;

/**
 * Telluride asks the native library (libtelluride_jni.so, which a JVM cannot load) through {@link
 * Telluride.Backend}; a fake stands in for it here.
 */
public class TellurideTest {

  private static final String URL = "https://example.com/watch?v=1";

  private static final String ONE_VIDEO =
      "{\"id\":\"abc\",\"title\":\"Test Video\",\"extractor\":\"Youtube\","
          + "\"webpage_url\":\"https://example.com/watch?v=1\","
          + "\"thumbnail\":\"https://example.com/x.jpg\",\"upload_date\":\"20240101\","
          + "\"formats\":[{\"url\":\"https://ex/itag18.mp4\",\"ext\":\"mp4\","
          + "\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1.42001E\",\"filesize\":4494476,"
          + "\"height\":360,\"width\":640}]}";

  private static final String ONE_PLAYLIST =
      "{\"type\":\"playlist\",\"extractor\":\"YoutubeTab\",\"entries\":["
          + "{\"id\":\"v1\",\"title\":\"First\",\"url\":\"https://example.com/watch?v=v1\"},"
          + "{\"id\":\"v2\",\"title\":\"Second\",\"webpage_url\":\"https://example.com/v2\"}]}";

  private static final class FakeBackend implements Telluride.Backend {
    String videoAnswer;
    String playlistAnswer;
    String versionAnswer = "telluride-rs 49.0.0 (build 49)";
    RuntimeException failure;
    int versionCalls;
    int warmUpCalls;
    final List<String> asked = new ArrayList<>();

    @Override
    public String queryVideo(String url) {
      asked.add(url);
      if (failure != null) throw failure;
      return videoAnswer;
    }

    @Override
    public String queryPlaylist(String url) {
      asked.add(url);
      if (failure != null) throw failure;
      return playlistAnswer;
    }

    @Override
    public String version() {
      versionCalls++;
      if (failure != null) throw failure;
      return versionAnswer;
    }

    @Override
    public String warmUp() {
      warmUpCalls++;
      if (failure != null) throw failure;
      return "b485e332";
    }
  }

  @After
  public void restoreTheNativeBackend() {
    Telluride.setBackend(null);
  }

  private static FakeBackend fake() {
    FakeBackend backend = new FakeBackend();
    Telluride.setBackend(backend);
    return backend;
  }

  @Test
  public void aVideoPageBecomesItsResults() {
    FakeBackend backend = fake();
    backend.videoAnswer = ONE_VIDEO;

    List<TellurideSearchResult> results = Telluride.video(URL);

    assertEquals(List.of(URL), backend.asked);
    assertEquals("the video row and its audio row", 2, results.size());
    assertEquals(URL, results.get(0).getDetailsUrl());
  }

  @Test
  public void aPlaylistPageBecomesItsEntries() {
    FakeBackend backend = fake();
    backend.playlistAnswer = ONE_PLAYLIST;

    List<TellurideSearchResult> results = Telluride.playlist(URL);

    assertEquals(2, results.size());
    assertEquals("First", results.get(0).getDisplayName());
    assertEquals("https://example.com/v2", results.get(1).getDetailsUrl());
  }

  @Test
  public void whenTellurideFindsNothingTheListIsEmpty() {
    FakeBackend backend = fake();

    assertTrue(Telluride.video(URL).isEmpty());
    assertTrue(Telluride.playlist(URL).isEmpty());
    assertEquals(2, backend.asked.size());
  }

  @Test
  public void aPlaylistErrorObjectIsEmpty() {
    FakeBackend backend = fake();
    backend.playlistAnswer = "{\"type\":\"error\",\"message\":\"Unsupported URL\"}";

    assertTrue(Telluride.playlist(URL).isEmpty());
  }

  @Test
  public void malformedJsonIsEmptyNotACrash() {
    FakeBackend backend = fake();
    backend.videoAnswer = "{\"formats\": [oops";
    backend.playlistAnswer = "not json at all";

    assertTrue(Telluride.video(URL).isEmpty());
    assertTrue(Telluride.playlist(URL).isEmpty());
  }

  @Test
  public void aFailingNativeCallIsEmptyNotACrash() {
    FakeBackend backend = fake();
    backend.failure = new IllegalStateException("boom");

    assertTrue(Telluride.video(URL).isEmpty());
    assertTrue(Telluride.playlist(URL).isEmpty());
  }

  @Test
  public void aMissingNativeLibraryIsEmptyNotACrash() {
    Telluride.setBackend(
        new Telluride.Backend() {
          @Override
          public String queryVideo(String url) {
            throw new UnsatisfiedLinkError("libtelluride_jni.so not found");
          }

          @Override
          public String queryPlaylist(String url) {
            throw new UnsatisfiedLinkError("libtelluride_jni.so not found");
          }

          @Override
          public String version() {
            throw new UnsatisfiedLinkError("libtelluride_jni.so not found");
          }
        });

    assertTrue(Telluride.video(URL).isEmpty());
    assertTrue(Telluride.playlist(URL).isEmpty());
    assertEquals("<unavailable>", Telluride.version());
  }

  @Test
  public void errorMessageReadsTellurideErrorObjectsOnly() {
    assertEquals(
        "tik.porn is blocked",
        Telluride.errorMessage("{\"type\":\"error\",\"message\":\"tik.porn is blocked\"}"));
    assertEquals("", Telluride.errorMessage("{\"type\":\"error\"}"));
    assertEquals("", Telluride.errorMessage("{\"type\":\"error\",\"message\":{\"a\":1}}"));
    assertEquals("", Telluride.errorMessage("{\"type\":\"error\",\"message\":"));
    assertNull(Telluride.errorMessage(null));
    assertNull(Telluride.errorMessage("{\"id\":\"1\",\"formats\":[]}"));
    assertNull(Telluride.errorMessage(""));
  }

  @Test
  public void lookupSaysWhyThereAreNoResults() {
    FakeBackend backend = fake();
    backend.videoAnswer = "{\"type\":\"error\",\"message\":\"blocked by a bot check\"}";

    Telluride.Outcome outcome = Telluride.lookup(URL, false);

    assertTrue(outcome.results.isEmpty());
    assertEquals("blocked by a bot check", outcome.error);
    assertTrue(Telluride.video(URL).isEmpty());
  }

  @Test
  public void lookupOfAnEmptyPageHasNoReason() {
    fake();

    Telluride.Outcome outcome = Telluride.lookup(URL, false);

    assertTrue(outcome.results.isEmpty());
    assertNull(outcome.error);
  }

  @Test
  public void warmUpAsksTheLibraryToPrepareYouTube() {
    FakeBackend backend = fake();

    Telluride.warmUp();

    assertEquals(1, backend.warmUpCalls);
  }

  @Test
  public void warmUpNeverThrowsWhenTheLibraryIsMissing() {
    FakeBackend backend = fake();
    backend.failure = new IllegalStateException("no library");

    Telluride.warmUp();

    assertEquals(1, backend.warmUpCalls);
  }

  @Test
  public void theVersionIsAskedOnceAndRemembered() {
    FakeBackend backend = fake();

    assertEquals("telluride-rs 49.0.0 (build 49)", Telluride.version());
    assertEquals("telluride-rs 49.0.0 (build 49)", Telluride.version());

    assertEquals(1, backend.versionCalls);
  }

  @Test
  public void aVersionThatCouldNotBeReadIsNotRemembered() {
    FakeBackend backend = fake();
    backend.versionAnswer = null;
    assertEquals("<unavailable>", Telluride.version());

    backend.versionAnswer = "telluride-rs 49.0.0 (build 49)";
    assertEquals("telluride-rs 49.0.0 (build 49)", Telluride.version());
    assertEquals(2, backend.versionCalls);
  }

  @Test
  public void theJavaScriptHeapIsASixteenthOfTheRamBetween192And256Mb() {
    // a raw video website player needs about 140 MB: 128 MB failed on every query (a 256 MB-heap
    // phone)
    assertEquals(192, Telluride.jsHeapLimitMb(0));
    assertEquals(192, Telluride.jsHeapLimitMb(2048));
    assertEquals(200, Telluride.jsHeapLimitMb(3200));
    assertEquals(256, Telluride.jsHeapLimitMb(4096));
    assertEquals(256, Telluride.jsHeapLimitMb(15109));
  }
}
