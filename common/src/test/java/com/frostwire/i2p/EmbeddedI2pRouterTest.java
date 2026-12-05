/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.i2p.I2pRouterLifecycle.State;
import com.frostwire.jlibtorrent.SettingsPack;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class EmbeddedI2pRouterTest {

  /** Records what the engine was told, in order; the fillers write a tag instead of a pack. */
  private static final class Harness implements I2pRouterLifecycle.Runner {
    final List<String> engineCalls = new CopyOnWriteArrayList<>();
    final List<String> runnerCalls = new CopyOnWriteArrayList<>();
    volatile Exception startFailure;
    volatile CountDownLatch holdStart = new CountDownLatch(0);
    final CountDownLatch startEntered = new CountDownLatch(1);
    volatile int port = 43210;
    final EmbeddedI2pRouter router =
        new EmbeddedI2pRouter(
            this,
            fill -> fill.accept(null),
            () -> port,
            (settings, p) -> engineCalls.add("embedded:" + p),
            settings -> engineCalls.add("saved"));

    @Override
    public void start() throws Exception {
      runnerCalls.add("start");
      startEntered.countDown();
      holdStart.await(10, TimeUnit.SECONDS);
      if (startFailure != null) {
        throw startFailure;
      }
    }

    @Override
    public void stop() {
      runnerCalls.add("stop");
    }
  }

  private static void awaitState(EmbeddedI2pRouter r, State wanted) throws Exception {
    long end = System.currentTimeMillis() + 10_000;
    while (r.lifecycle().getState() != wanted) {
      if (System.currentTimeMillis() > end) {
        throw new AssertionError("still " + r.lifecycle().getState() + ", wanted " + wanted);
      }
      Thread.sleep(5);
    }
  }

  private static void awaitCalls(List<String> calls, int n) throws Exception {
    long end = System.currentTimeMillis() + 10_000;
    while (calls.size() < n) {
      if (System.currentTimeMillis() > end) {
        throw new AssertionError("calls " + calls);
      }
      Thread.sleep(5);
    }
  }

  @Test
  void aNewRouterIsOffAndNothingStartsByItself() throws Exception {
    Harness h = new Harness();
    Thread.sleep(50);
    assertEquals(State.OFF, h.router.lifecycle().getState());
    assertTrue(h.runnerCalls.isEmpty());
    assertTrue(h.engineCalls.isEmpty());
    assertFalse(h.router.isEngineOnEmbedded());
  }

  @Test
  void startedPointsTheEngineAtTheEmbeddedBridgeOnItsPort() throws Exception {
    Harness h = new Harness();
    h.port = 51234;
    assertTrue(h.router.turnOn());
    awaitState(h.router, State.STARTED);
    awaitCalls(h.engineCalls, 1);
    assertEquals(List.of("embedded:51234"), h.engineCalls);
    assertTrue(h.router.isEngineOnEmbedded());
  }

  @Test
  void turningOffGivesTheEngineBackTheSavedSettingsOnceAndStopsTheRouter() throws Exception {
    Harness h = new Harness();
    h.router.turnOn();
    awaitState(h.router, State.STARTED);
    awaitCalls(h.engineCalls, 1);
    assertTrue(h.router.turnOff());
    awaitState(h.router, State.OFF);
    awaitCalls(h.runnerCalls, 2);
    assertEquals(List.of("embedded:43210", "saved"), h.engineCalls);
    assertEquals(List.of("start", "stop"), h.runnerCalls);
    assertFalse(h.router.isEngineOnEmbedded());
  }

  @Test
  void aFailedStartNeverTouchesTheEngineAndKeepsTheReason() throws Exception {
    Harness h = new Harness();
    h.startFailure = new java.io.IOException("The SAM bridge port 7656 is already in use");
    h.router.turnOn();
    awaitState(h.router, State.OFF);
    Thread.sleep(50);
    assertTrue(h.engineCalls.isEmpty(), "libtorrent was never pointed at a router that is not up");
    assertTrue(h.router.lifecycle().getLastError().contains("already in use"));
    assertFalse(h.router.isEngineOnEmbedded());
  }

  @Test
  void aStopAskedWhileStartingEndsOffAndLeavesTheEngineAlone() throws Exception {
    Harness h = new Harness();
    h.holdStart = new CountDownLatch(1);
    h.router.turnOn();
    assertTrue(h.startEntered.await(10, TimeUnit.SECONDS));
    assertTrue(h.router.turnOff());
    h.holdStart.countDown();
    awaitState(h.router, State.OFF);
    awaitCalls(h.runnerCalls, 2);
    assertEquals(List.of("start", "stop"), h.runnerCalls);
    // it went from STARTING straight to STOPPING: the engine was never pointed at it
    Thread.sleep(50);
    assertTrue(h.engineCalls.isEmpty(), h.engineCalls.toString());
  }

  @Test
  void turningOnTwiceDoesNotStartTwice() throws Exception {
    Harness h = new Harness();
    h.holdStart = new CountDownLatch(1);
    assertTrue(h.router.turnOn());
    assertFalse(h.router.turnOn());
    h.holdStart.countDown();
    awaitState(h.router, State.STARTED);
    assertEquals(List.of("start"), h.runnerCalls);
  }

  @Test
  void theRealFillersWriteTheSamHostAndPortIntoThePack() {
    SettingsPack pack = new SettingsPack();
    I2pEngineSettings.fill(pack, true, "127.0.0.1", 40001, true, 2, 3, 1, 2);
    assertEquals(
        "127.0.0.1",
        pack.getString(
            com.frostwire.jlibtorrent.swig.settings_pack.string_types.i2p_hostname.swigValue()));
    assertEquals(
        40001,
        pack.getInteger(
            com.frostwire.jlibtorrent.swig.settings_pack.int_types.i2p_port.swigValue()));
    I2pEngineSettings.fill(pack, false, "127.0.0.1", 40001, true, 2, 3, 1, 2);
    assertEquals(
        "",
        pack.getString(
            com.frostwire.jlibtorrent.swig.settings_pack.string_types.i2p_hostname.swigValue()));
  }
}
