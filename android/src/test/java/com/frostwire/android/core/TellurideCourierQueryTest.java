/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.frostwire.android.gui.views.AbstractListAdapter;
import com.frostwire.platform.Platform;
import com.frostwire.platform.Platforms;
import com.frostwire.search.SearchError;
import com.frostwire.search.SearchListener;
import com.frostwire.search.SearchResult;
import com.frostwire.search.telluride.TellurideSearchResult;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * TellurideCourier asks Telluride's native library (libtelluride_jni.so, which a JVM cannot load)
 * through {@link TellurideCourier.Backend}; a fake stands in for it here. The calls run on a plain
 * worker thread because the courier insists on being off the main thread and Mockito's static mocks
 * are per thread.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class TellurideCourierQueryTest {

  private static final String URL = "https://example.com/watch?v=1";

  private static final String ONE_VIDEO =
      "{\"id\":\"abc\",\"title\":\"Test Video\",\"extractor\":\"Youtube\","
          + "\"webpage_url\":\"https://example.com/watch?v=1\","
          + "\"thumbnail\":\"https://example.com/x.jpg\",\"upload_date\":\"20240101\","
          + "\"formats\":[{\"url\":\"https://ex/itag18.mp4\",\"ext\":\"mp4\","
          + "\"acodec\":\"mp4a.40.2\",\"vcodec\":\"avc1.42001E\",\"filesize\":4494476,"
          + "\"height\":360,\"width\":640}]}";

  private static final class RecordingListener implements SearchListener {
    final List<SearchResult> results = new ArrayList<>();
    final List<Long> stopped = new ArrayList<>();

    @Override
    public void onResults(long token, List<? extends SearchResult> results) {
      this.results.addAll(results);
    }

    @Override
    public void onError(long token, SearchError error) {}

    @Override
    public void onStopped(long token) {
      stopped.add(token);
    }
  }

  /** What the native library does when the courier talks to it, and what it was asked. */
  private static class FakeBackend implements TellurideCourier.Backend {
    String videoAnswer;
    String playlistAnswer;
    RuntimeException failure;
    final List<String> videoQueries = new ArrayList<>();
    final List<String> playlistQueries = new ArrayList<>();

    @Override
    public String queryVideo(String url) {
      videoQueries.add(url);
      if (failure != null) throw failure;
      return videoAnswer;
    }

    @Override
    public String queryPlaylist(String url) {
      playlistQueries.add(url);
      if (failure != null) throw failure;
      return playlistAnswer;
    }

    @Override
    public String version() {
      return "fake";
    }
  }

  private interface Body {
    void run(FakeBackend backend) throws Exception;
  }

  @After
  public void restoreTheNativeBackend() {
    TellurideCourier.setBackend(null);
  }

  private static void withBackend(FakeBackend backend, Body body) throws Exception {
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread worker =
        new Thread(
            () -> {
              Platform platform = mock(Platform.class);
              when(platform.isUIThread()).thenReturn(false);
              try (MockedStatic<Platforms> platforms = Mockito.mockStatic(Platforms.class)) {
                platforms.when(Platforms::get).thenReturn(platform);
                TellurideCourier.setBackend(backend);
                body.run(backend);
              } catch (Throwable t) {
                failure.set(t);
              }
            },
            "courier-test-worker");
    worker.start();
    worker.join(30_000);
    if (worker.isAlive()) {
      fail("worker did not finish");
    }
    if (failure.get() != null) {
      throw new AssertionError(failure.get());
    }
  }

  private static TellurideCourierSearchPerformer performer(
      RecordingListener listener, boolean playlist) {
    TellurideCourierSearchPerformer p = new TellurideCourierSearchPerformer(5, URL, playlist);
    p.setListener(listener);
    return p;
  }

  @Test
  public void theVideoJsonTelluridePrintsBecomesSearchResults() throws Exception {
    FakeBackend fake = new FakeBackend();
    fake.videoAnswer = ONE_VIDEO;
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          assertEquals(List.of(URL), backend.videoQueries);
          assertTrue(backend.playlistQueries.isEmpty());
          assertEquals("one video row and its audio row", 2, listener.results.size());
        });
  }

  @Test
  public void aFailingNativeCallEndsTheSearchEmpty() throws Exception {
    FakeBackend fake = new FakeBackend();
    fake.failure = new IllegalStateException("native crash");
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          assertTrue(listener.results.isEmpty());
          assertEquals(List.of(5L), listener.stopped);
        });
  }

  /** The library that cannot be loaded throws UnsatisfiedLinkError, an Error, not an Exception. */
  @Test
  public void aMissingNativeLibraryEndsTheSearchEmpty() throws Exception {
    withBackend(
        new FakeBackend(),
        backend -> {
          TellurideCourier.setBackend(
              new TellurideCourier.Backend() {
                @Override
                public String queryVideo(String url) {
                  throw new UnsatisfiedLinkError("libtelluride_jni.so");
                }

                @Override
                public String queryPlaylist(String url) {
                  throw new UnsatisfiedLinkError("libtelluride_jni.so");
                }

                @Override
                public String version() {
                  throw new UnsatisfiedLinkError("libtelluride_jni.so");
                }
              });
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          performer(listener, true).perform();
          assertTrue(listener.results.isEmpty());
          assertEquals(List.of(5L, 5L), listener.stopped);
        });
  }

  /**
   * The real backend in a JVM: there is no application context to take the cache directory from and
   * no libtelluride_jni.so to load. Neither may crash a search.
   */
  @Test
  public void theRealBackendWithoutItsLibraryEndsTheSearchEmpty() throws Exception {
    withBackend(
        new FakeBackend(),
        backend -> {
          TellurideCourier.setBackend(null);
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          assertTrue(listener.results.isEmpty());
          assertEquals(List.of(5L), listener.stopped);
        });
  }

  @Test
  public void aNullVideoAnswerEndsTheSearchEmpty() throws Exception {
    withBackend(
        new FakeBackend(),
        backend -> {
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          assertEquals(List.of(URL), backend.videoQueries);
          assertTrue(listener.results.isEmpty());
          assertEquals(List.of(5L), listener.stopped);
        });
  }

  @Test
  public void anAbortedCallbackStopsBeforeCallingTelluride() throws Exception {
    FakeBackend fake = new FakeBackend();
    fake.videoAnswer = ONE_VIDEO;
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          TellurideCourierSearchPerformer p = performer(listener, false);
          p.stop();
          listener.stopped.clear();
          p.perform();
          assertTrue(backend.videoQueries.isEmpty());
          assertTrue(listener.results.isEmpty());
          assertTrue(listener.stopped.isEmpty());
        });
  }

  @Test
  public void aSearchAbortedWhileTellurideWorkedDropsTheLateAnswer() throws Exception {
    FakeBackend fake =
        new FakeBackend() {
          @Override
          public String queryVideo(String url) {
            TellurideCourier.abortCurrentQuery();
            return ONE_VIDEO;
          }
        };
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          performer(listener, false).perform();
          assertTrue(listener.results.isEmpty());
        });
  }

  @Test
  public void abortCurrentQueryAbortsTheCallbackThatWasLeftBehind() throws Exception {
    withBackend(
        new FakeBackend(),
        backend -> {
          RecordingListener listener = new RecordingListener();
          TellurideCourierSearchPerformer p = performer(listener, false);
          p.perform();
          listener.stopped.clear();
          TellurideCourier.abortCurrentQuery();
          // The callback is aborted now: a late result is dropped.
          TellurideCourierCallback<?> late = new TellurideCourierCallback<>(p, URL);
          late.onResults(List.of(), false);
          assertFalse(p.isStopped());
        });
  }

  @Test
  public void playlistJsonIsPassedThrough() throws Exception {
    FakeBackend fake = new FakeBackend();
    fake.playlistAnswer =
        "{\"type\":\"playlist\",\"title\":\"P\",\"extractor\":\"Youtube\",\"entries\":[]}";
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          performer(listener, true).perform();
          assertEquals(List.of(URL), backend.playlistQueries);
          assertTrue(backend.videoQueries.isEmpty());
        });
  }

  @Test
  public void playlistFailuresEndTheSearchEmpty() throws Exception {
    FakeBackend fake = new FakeBackend();
    withBackend(
        fake,
        backend -> {
          RecordingListener listener = new RecordingListener();
          TellurideCourierSearchPerformer p = new TellurideCourierSearchPerformer(8, URL, true);
          p.setListener(listener);

          // The library answered null: it could not even run.
          p.perform();
          backend.failure = new IllegalStateException("native crash");
          p.perform();

          assertTrue(listener.results.isEmpty());
          assertEquals(List.of(8L, 8L), listener.stopped);
        });
  }

  @Test
  public void aQueryWithoutACallbackAndWithoutAResultJustReturns() throws Exception {
    withBackend(
        new FakeBackend(),
        backend -> {
          TellurideCourier.<AbstractListAdapter<TellurideSearchResult>>queryPage(URL, null);
          assertEquals(List.of(URL), backend.videoQueries);
        });
  }

  @Test
  public void theJavaScriptHeapIsHalfTheMemoryClassBetween128And256Mb() {
    assertEquals(128, TellurideCourier.jsHeapLimitMb(64));
    assertEquals(128, TellurideCourier.jsHeapLimitMb(256));
    assertEquals(192, TellurideCourier.jsHeapLimitMb(384));
    assertEquals(256, TellurideCourier.jsHeapLimitMb(512));
    assertEquals(256, TellurideCourier.jsHeapLimitMb(1024));
  }
}
