/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class I2pRouterLifecycleTest {

  /** A runner that records its calls; start/stop can be held, and start can be made to fail. */
  private static final class FakeRunner implements I2pRouterLifecycle.Runner {
    final List<String> calls = new CopyOnWriteArrayList<>();
    volatile CountDownLatch holdStart = new CountDownLatch(0);
    volatile Exception startFailure;
    volatile RuntimeException stopFailure;
    final CountDownLatch startEntered = new CountDownLatch(1);

    @Override
    public void start() throws Exception {
      calls.add("start");
      startEntered.countDown();
      holdStart.await(10, TimeUnit.SECONDS);
      if (startFailure != null) {
        throw startFailure;
      }
    }

    @Override
    public void stop() {
      calls.add("stop");
      if (stopFailure != null) {
        throw stopFailure;
      }
    }
  }

  private static final class Recorder implements I2pRouterLifecycle.Listener {
    final List<State> states = new CopyOnWriteArrayList<>();
    final List<String> errors = new CopyOnWriteArrayList<>();

    @Override
    public void onStateChanged(State state, String error) {
      states.add(state);
      if (error != null) {
        errors.add(error);
      }
    }
  }

  private static void awaitState(I2pRouterLifecycle l, State s) throws InterruptedException {
    long end = System.currentTimeMillis() + 10_000;
    while (l.getState() != s && System.currentTimeMillis() < end) {
      Thread.sleep(5);
    }
    assertEquals(s, l.getState());
  }

  @Test
  void itIsOffAndNeverStartsByItself() throws Exception {
    FakeRunner runner = new FakeRunner();
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    Thread.sleep(50);
    assertEquals(State.OFF, l.getState());
    assertTrue(runner.calls.isEmpty());
    assertFalse(l.stop(), "stopping an off router does nothing");
  }

  @Test
  void startGoesThroughStartingToStartedAndStopThroughStoppingToOff() throws Exception {
    FakeRunner runner = new FakeRunner();
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    Recorder rec = new Recorder();
    l.addListener(rec);

    assertTrue(l.start());
    awaitState(l, State.STARTED);
    assertTrue(l.stop());
    awaitState(l, State.OFF);

    assertEquals(List.of(State.STARTING, State.STARTED, State.STOPPING, State.OFF), rec.states);
    assertEquals(List.of("start", "stop"), runner.calls);
    assertNull(l.getLastError());
  }

  @Test
  void aSecondStartWhileStartingOrStartedIsIgnored() throws Exception {
    FakeRunner runner = new FakeRunner();
    runner.holdStart = new CountDownLatch(1);
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);

    assertTrue(l.start());
    assertTrue(runner.startEntered.await(5, TimeUnit.SECONDS));
    assertFalse(l.start(), "already starting");
    runner.holdStart.countDown();
    awaitState(l, State.STARTED);
    assertFalse(l.start(), "already started");
    assertEquals(List.of("start"), runner.calls);
  }

  @Test
  void aFailedStartCleansUpReturnsToOffAndKeepsTheError() throws Exception {
    FakeRunner runner = new FakeRunner();
    runner.startFailure = new java.io.IOException("port 7656 is in use");
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    Recorder rec = new Recorder();
    l.addListener(rec);

    assertTrue(l.start());
    awaitState(l, State.OFF);

    assertEquals("port 7656 is in use", l.getLastError());
    assertEquals(
        List.of("start", "stop"), runner.calls, "a failed start still stops what it started");
    assertEquals(List.of(State.STARTING, State.OFF), rec.states);
    assertEquals(List.of("port 7656 is in use"), rec.errors);

    runner.startFailure = null;
    assertTrue(l.start(), "it can be started again");
    awaitState(l, State.STARTED);
    assertNull(l.getLastError(), "the next start clears the error");
  }

  @Test
  void aStopAskedWhileStartingWaitsForTheStartThenStops() throws Exception {
    FakeRunner runner = new FakeRunner();
    runner.holdStart = new CountDownLatch(1);
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    Recorder rec = new Recorder();
    l.addListener(rec);

    assertTrue(l.start());
    assertTrue(runner.startEntered.await(5, TimeUnit.SECONDS));
    assertTrue(l.stop());
    assertEquals(State.STARTING, l.getState(), "the start is still running");
    runner.holdStart.countDown();
    awaitState(l, State.OFF);

    assertEquals(List.of("start", "stop"), runner.calls);
    assertEquals(
        List.of(State.STARTING, State.STOPPING, State.OFF), rec.states, "it never reports STARTED");
  }

  @Test
  void aStartAskedWhileStoppingIsNotQueued() throws Exception {
    final CountDownLatch inStop = new CountDownLatch(1);
    final CountDownLatch release = new CountDownLatch(1);
    I2pRouterLifecycle slow =
        new I2pRouterLifecycle(
            new I2pRouterLifecycle.Runner() {
              @Override
              public void start() {}

              @Override
              public void stop() {
                inStop.countDown();
                try {
                  release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                  Thread.currentThread().interrupt();
                }
              }
            });
    assertTrue(slow.start());
    awaitState(slow, State.STARTED);
    assertTrue(slow.stop());
    assertTrue(inStop.await(5, TimeUnit.SECONDS));
    assertEquals(State.STOPPING, slow.getState());
    assertFalse(slow.start());
    assertFalse(slow.stop());
    release.countDown();
    awaitState(slow, State.OFF);
  }

  @Test
  void aStopThatThrowsStillEndsOffWithTheError() throws Exception {
    FakeRunner runner = new FakeRunner();
    runner.stopFailure = new IllegalStateException("router would not stop");
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    assertTrue(l.start());
    awaitState(l, State.STARTED);
    assertTrue(l.stop());
    awaitState(l, State.OFF);
    assertEquals("router would not stop", l.getLastError());
  }

  @Test
  void aListenerThatThrowsDoesNotBreakTheLifecycleOrTheOtherListeners() throws Exception {
    FakeRunner runner = new FakeRunner();
    I2pRouterLifecycle l = new I2pRouterLifecycle(runner);
    l.addListener(
        (s, e) -> {
          throw new IllegalStateException("bad listener");
        });
    Recorder rec = new Recorder();
    l.addListener(rec);
    assertTrue(l.start());
    awaitState(l, State.STARTED);
    assertEquals(List.of(State.STARTING, State.STARTED), rec.states);
    l.removeListener(rec);
    assertTrue(l.stop());
    awaitState(l, State.OFF);
    assertEquals(2, rec.states.size(), "a removed listener hears nothing more");
  }
}
