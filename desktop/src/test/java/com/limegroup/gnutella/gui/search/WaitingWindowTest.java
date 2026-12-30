/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/** The waiting window of an icebridge:// link closes when the answer is there (it never did). */
class WaitingWindowTest {
  private final List<String> events = new CopyOnWriteArrayList<>();

  @Test
  void theWindowThatWasOpenedIsClosedBeforeTheResult() throws Exception {
    waitFor(
        () -> {
          log("work", false);
          return "answer";
        });

    assertEquals(List.of("open", "work", "close window", "result answer"), events);
  }

  @Test
  void theWindowIsClosedWhenTheWorkFails() throws Exception {
    waitFor(
        () -> {
          throw new IllegalStateException("no peer");
        });

    assertEquals(List.of("open", "close window", "result null"), events);
  }

  private void waitFor(Supplier<String> work) throws Exception {
    CountDownLatch done = new CountDownLatch(1);
    SwingUtilities.invokeAndWait(
        () ->
            WaitingWindow.during(
                () -> {
                  log("open", true);
                  return "window";
                },
                window -> log("close " + window, true),
                work,
                result -> {
                  log("result " + result, true);
                  done.countDown();
                }));
    assertTrue(done.await(30, TimeUnit.SECONDS), "a result");
  }

  private void log(String event, boolean onUiThread) {
    events.add(event);
    if (SwingUtilities.isEventDispatchThread() != onUiThread) {
      events.add(event + " on the wrong thread");
    }
  }
}
