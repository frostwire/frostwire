/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Test;

/**
 * Telluride on Android reports through the performer's search listener, like any engine, instead of
 * writing into the results list adapter (frostwire/frostwire#1002).
 */
public class TellurideCourierSearchPerformerTest {

  private static final String ONE_VIDEO =
      "{\"id\":\"abc\",\"title\":\"Test Video\",\"extractor\":\"Youtube\","
          + "\"webpage_url\":\"https://example.com/v\","
          + "\"formats\":[{\"url\":\"https://ex/itag18.mp4\",\"ext\":\"mp4\","
          + "\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1.42001E\",\"filesize\":4494476,"
          + "\"height\":360,\"width\":640}]}";

  private static final String ONE_PLAYLIST =
      "{\"type\":\"playlist\",\"extractor\":\"YoutubeTab\",\"entries\":["
          + "{\"id\":\"v1\",\"title\":\"First\",\"url\":\"https://example.com/watch?v=v1\"}]}";

  private static final class RecordingListener implements SearchListener {
    final List<SearchResult> results = new ArrayList<>();
    final List<Long> resultTokens = new ArrayList<>();
    final List<Long> stopped = new ArrayList<>();
    final List<SearchError> errors = new ArrayList<>();

    @Override
    public void onResults(long token, List<? extends SearchResult> results) {
      resultTokens.add(token);
      this.results.addAll(results);
    }

    @Override
    public void onError(long token, SearchError error) {
      errors.add(error);
    }

    @Override
    public void onStopped(long token) {
      stopped.add(token);
    }
  }

  private static final class FakeBackend implements Telluride.Backend {
    String videoAnswer;
    String playlistAnswer;
    final List<String> asked = new ArrayList<>();

    @Override
    public String queryVideo(String url) {
      asked.add("video " + url);
      return videoAnswer;
    }

    @Override
    public String queryPlaylist(String url) {
      asked.add("playlist " + url);
      return playlistAnswer;
    }

    @Override
    public String version() {
      return "fake";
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
  public void resultsGoToTheListenerThenTheSearchStops() {
    FakeBackend backend = fake();
    backend.videoAnswer = ONE_VIDEO;
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(42, "https://example.com/v", false);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.perform();

    assertEquals(List.of("video https://example.com/v"), backend.asked);
    assertEquals("one batch", List.of(42L), listener.resultTokens);
    assertEquals("the video row and its audio row", 2, listener.results.size());
    assertEquals(List.of(42L), listener.stopped);
  }

  @Test
  public void playlistModeAsksForThePlaylist() {
    FakeBackend backend = fake();
    backend.playlistAnswer = ONE_PLAYLIST;
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(5, "https://example.com/list", true);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.perform();

    assertEquals(List.of("playlist https://example.com/list"), backend.asked);
    assertEquals(1, listener.results.size());
    assertEquals(List.of(5L), listener.stopped);
  }

  @Test
  public void aReasonForNothingIsReportedBeforeTheSearchStops() {
    FakeBackend backend = fake();
    backend.videoAnswer =
        "{\"type\":\"error\",\"message\":\"[Cloudflare] tik.porn is protected by Cloudflare's bot"
            + " check\"}";
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(9, "https://tik.porn/video/1", false);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.perform();

    assertTrue(listener.results.isEmpty());
    assertEquals(1, listener.errors.size());
    assertEquals(TellurideCourierSearchPerformer.ERROR_CODE, listener.errors.get(0).code());
    assertTrue(listener.errors.get(0).message().contains("Cloudflare"));
    assertEquals(List.of(9L), listener.stopped);
  }

  @Test
  public void aPageWithNothingAndNoReasonReportsNoError() {
    fake(); // the library answers null
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(8, "https://example.com/v", false);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.perform();

    assertTrue(listener.errors.isEmpty());
    assertEquals(List.of(8L), listener.stopped);
  }

  @Test
  public void noResultsOnlyStopsTheSearch() {
    fake();
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(7, "https://example.com/v", false);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.perform();

    assertTrue(listener.results.isEmpty());
    assertTrue(listener.resultTokens.isEmpty());
    assertEquals(List.of(7L), listener.stopped);
  }

  @Test
  public void aSearchStoppedBeforeTheAnswerReportsNothingMore() {
    FakeBackend backend = fake();
    backend.videoAnswer = ONE_VIDEO;
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(9, "https://example.com/v", false);
    RecordingListener listener = new RecordingListener();
    performer.setListener(listener);

    performer.stop(); // tells the listener once
    performer.perform();

    assertTrue(performer.isStopped());
    assertTrue(listener.results.isEmpty());
    assertEquals(List.of(9L), listener.stopped);
  }

  @Test
  public void withoutAListenerNothingBreaks() {
    FakeBackend backend = fake();
    backend.videoAnswer = ONE_VIDEO;
    TellurideCourierSearchPerformer performer =
        new TellurideCourierSearchPerformer(1, "https://example.com/v", false);

    performer.perform();
    performer.stop();

    assertTrue(performer.isStopped());
    assertEquals(1, backend.asked.size());
  }
}
