/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The SearchManager reports every search's results, errors and end to each of its listeners: the
 * search window and the MCP server listen at the same time, and neither may cut the other off. A
 * listener that throws is logged and skipped; the others still hear the event.
 */
class SearchManagerListenersTest {

  private final SearchManager manager = SearchManager.getInstance();
  private final List<SearchListener> added = new CopyOnWriteArrayList<>();

  @AfterEach
  void removeListeners() {
    for (SearchListener listener : added) {
      manager.removeListener(listener);
    }
  }

  @Test
  void everyListenerHearsTheResultsErrorsAndEndOfASearch() throws InterruptedException {
    long token = token();
    Recorder window = add(new Recorder(token));
    Recorder mcp = add(new Recorder(token));

    manager.perform(new OneShotPerformer(token));

    for (Recorder recorder : List.of(window, mcp)) {
      assertTrue(recorder.stopped.await(10, TimeUnit.SECONDS), "the search ended");
      assertEquals(List.of("results 2", "error 7 boom", "stopped"), recorder.events);
    }
  }

  @Test
  void deliversEveryBatchBeforeStopping() throws InterruptedException {
    long token = token();
    Recorder recorder = add(new Recorder(token));
    List<Named> results = IntStream.range(0, 2000).mapToObj(i -> new Named("result-" + i)).toList();
    manager.perform(new OneShotPerformer(token, results, 100));

    assertTrue(recorder.stopped.await(10, TimeUnit.SECONDS), "the search ended");
    List<String> expected = new ArrayList<>(Collections.nCopies(20, "results 100"));
    expected.add("error 7 boom");
    expected.add("stopped");
    assertEquals(expected, recorder.events);
  }

  @Test
  void aListenerThatThrowsDoesNotKeepTheOthersFromHearing() throws InterruptedException {
    long token = token();
    Recorder before = add(new Recorder(token));
    add(
        new SearchListener() {
          @Override
          public void onResults(long t, List<? extends SearchResult> results) {
            throw new IllegalStateException("broken window");
          }

          @Override
          public void onError(long t, SearchError error) {
            throw new IllegalStateException("broken window");
          }

          @Override
          public void onStopped(long t) {
            throw new IllegalStateException("broken window");
          }
        });
    Recorder after = add(new Recorder(token));

    manager.perform(new OneShotPerformer(token));

    for (Recorder recorder : List.of(before, after)) {
      assertTrue(recorder.stopped.await(10, TimeUnit.SECONDS), "the search ended");
      assertEquals(List.of("results 2", "error 7 boom", "stopped"), recorder.events);
    }
  }

  @Test
  void aRemovedListenerHearsNothingMoreAndAddingTwiceDeliversOnce() throws InterruptedException {
    long token = token();
    Recorder removed = add(new Recorder(token));
    manager.removeListener(removed);
    Recorder twice = add(new Recorder(token));
    manager.addListener(twice);

    manager.perform(new OneShotPerformer(token));

    assertTrue(twice.stopped.await(10, TimeUnit.SECONDS), "the search ended");
    assertEquals(List.of("results 2", "error 7 boom", "stopped"), twice.events);
    assertTrue(removed.events.isEmpty());
  }

  /** The first search to end took the tasks of the others along, and they never ended. */
  @Test
  void stoppingAllSearchesEndsEachOfThem() throws InterruptedException {
    CountDownLatch started = new CountDownLatch(2);
    CountDownLatch firstMayEnd = new CountDownLatch(1);
    CountDownLatch secondMayEnd = new CountDownLatch(1);
    long firstToken = token();
    long secondToken = firstToken + 1;
    Recorder first = add(new Recorder(firstToken));
    Recorder second = add(new Recorder(secondToken));
    manager.perform(new HeldPerformer(firstToken, started, firstMayEnd));
    manager.perform(new HeldPerformer(secondToken, started, secondMayEnd));
    assertTrue(started.await(10, TimeUnit.SECONDS), "both searches run");

    manager.stop();
    firstMayEnd.countDown();
    assertTrue(first.stopped.await(10, TimeUnit.SECONDS), "the first search ended");
    secondMayEnd.countDown();

    assertTrue(second.stopped.await(10, TimeUnit.SECONDS), "the second search ended");
    assertEquals(List.of("stopped"), first.events);
    assertEquals(List.of("stopped"), second.events);
  }

  private <T extends SearchListener> T add(T listener) {
    added.add(listener);
    manager.addListener(listener);
    return listener;
  }

  private static long token() {
    return System.nanoTime() & Long.MAX_VALUE;
  }

  /** Records the events of one search; other searches in this JVM are ignored. */
  private static final class Recorder implements SearchListener {
    final long token;
    final List<String> events = new CopyOnWriteArrayList<>();
    final CountDownLatch stopped = new CountDownLatch(1);

    Recorder(long token) {
      this.token = token;
    }

    @Override
    public void onResults(long t, List<? extends SearchResult> results) {
      if (t == token) {
        events.add("results " + results.size());
      }
    }

    @Override
    public void onError(long t, SearchError error) {
      if (t == token) {
        events.add("error " + error.code() + " " + error.message());
      }
    }

    @Override
    public void onStopped(long t) {
      if (t == token) {
        events.add("stopped");
        stopped.countDown();
      }
    }
  }

  /** Works until it is let go, as a request that is under way when its search is stopped. */
  private static final class HeldPerformer extends OneShotPerformer {
    private final CountDownLatch started;
    private final CountDownLatch mayEnd;

    HeldPerformer(long token, CountDownLatch started, CountDownLatch mayEnd) {
      super(token);
      this.started = started;
      this.mayEnd = mayEnd;
    }

    @Override
    public void perform() {
      started.countDown();
      try {
        mayEnd.await(10, TimeUnit.SECONDS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    }
  }

  /** Delivers results in batches and reports one error. */
  private static class OneShotPerformer implements ISearchPerformer {
    private final long token;
    private volatile SearchListener listener;
    private volatile boolean stopped;

    private final List<Named> results;
    private final int batchSize;

    OneShotPerformer(long token) {
      this(token, List.of(new Named("a"), new Named("b")), 2);
    }

    OneShotPerformer(long token, List<Named> results, int batchSize) {
      this.token = token;
      this.results = results;
      this.batchSize = batchSize;
    }

    @Override
    public long getToken() {
      return token;
    }

    @Override
    public void perform() {
      for (int i = 0; i < results.size(); i += batchSize) {
        listener.onResults(token, results.subList(i, Math.min(i + batchSize, results.size())));
      }
      listener.onError(token, new SearchError(7, "boom"));
    }

    @Override
    public void crawl(CrawlableSearchResult sr) {}

    @Override
    public void stop() {
      stopped = true;
    }

    @Override
    public boolean isStopped() {
      return stopped;
    }

    @Override
    public SearchListener getListener() {
      return listener;
    }

    @Override
    public void setListener(SearchListener listener) {
      this.listener = listener;
    }

    @Override
    public boolean isDDOSProtectionActive() {
      return false;
    }

    @Override
    public boolean isCrawler() {
      return false;
    }
  }

  private record Named(String name) implements SearchResult {
    @Override
    public String getDisplayName() {
      return name;
    }

    @Override
    public String getDetailsUrl() {
      return null;
    }

    @Override
    public long getCreationTime() {
      return 0;
    }

    @Override
    public String getSource() {
      return "test";
    }

    @Override
    public com.frostwire.licenses.License getLicense() {
      return null;
    }

    @Override
    public String getThumbnailUrl() {
      return null;
    }
  }
}
