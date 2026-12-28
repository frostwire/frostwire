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
import com.frostwire.jlibtorrent.swig.settings_pack;
import com.limegroup.gnutella.settings.ConnectionSettings;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class BuiltinI2pRouterTest {

  private boolean savedEnabled;
  private String savedHost;
  private int savedPort;
  private final List<SettingsPack> applied = new ArrayList<>();
  private BuiltinI2pRouter router;
  private boolean failStart;

  @BeforeEach
  void setUp() {
    savedEnabled = ConnectionSettings.I2P_ENABLED.getValue();
    savedHost = ConnectionSettings.I2P_HOSTNAME.getValue();
    savedPort = ConnectionSettings.I2P_PORT.getValue();
    router =
        new BuiltinI2pRouter(
            new I2pRouterLifecycle.Runner() {
              @Override
              public void start() throws Exception {
                if (failStart) {
                  throw new Exception("boom");
                }
              }

              @Override
              public void stop() {}
            },
            fill -> {
              SettingsPack sp = new SettingsPack();
              fill.accept(sp);
              synchronized (applied) {
                applied.add(sp);
              }
            },
            () -> 17656);
  }

  @AfterEach
  void restore() {
    ConnectionSettings.I2P_ENABLED.setValue(savedEnabled);
    ConnectionSettings.I2P_HOSTNAME.setValue(savedHost);
    ConnectionSettings.I2P_PORT.setValue(savedPort);
  }

  private void await(State s) throws InterruptedException {
    long end = System.currentTimeMillis() + 10_000;
    while (router.lifecycle().getState() != s && System.currentTimeMillis() < end) {
      Thread.sleep(5);
    }
    assertEquals(s, router.lifecycle().getState());
  }

  private int appliedCount() {
    synchronized (applied) {
      return applied.size();
    }
  }

  private void awaitApplied(int n) throws InterruptedException {
    long end = System.currentTimeMillis() + 10_000;
    while (appliedCount() < n && System.currentTimeMillis() < end) {
      Thread.sleep(5);
    }
    assertEquals(n, appliedCount());
  }

  private static String host(SettingsPack sp) {
    return sp.getString(settings_pack.string_types.i2p_hostname.swigValue());
  }

  private static int port(SettingsPack sp) {
    return sp.getInteger(settings_pack.int_types.i2p_port.swigValue());
  }

  @Test
  void nothingTouchesTheEngineUntilTheUserTurnsItOn() throws Exception {
    Thread.sleep(50);
    assertEquals(0, appliedCount());
    assertEquals(State.OFF, router.lifecycle().getState());
  }

  @Test
  void turnedOnPointsTheEngineAtTheBuiltinBridgeAndOffRestoresTheSavedSettings() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(false);

    assertTrue(router.turnOn());
    await(State.STARTED);
    awaitApplied(1);
    assertEquals("127.0.0.1", host(applied.get(0)));
    assertEquals(17656, port(applied.get(0)));

    assertTrue(router.turnOff());
    await(State.OFF);
    awaitApplied(2);
    assertEquals("", host(applied.get(1)), "I2P was off before: it is off again");

    Thread.sleep(50);
    assertEquals(2, appliedCount(), "the stop restores once, not again when it reaches OFF");
  }

  @Test
  void theExternalRouterIsKeptButNotChosenAgainWhenTheBuiltinOneStops() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("192.168.1.9");
    ConnectionSettings.I2P_PORT.setValue(7656);

    assertTrue(router.turnOn());
    await(State.STARTED);
    awaitApplied(1);
    assertTrue(router.turnOff());
    await(State.OFF);
    awaitApplied(2);

    // Either one router or the other: starting the built-in one gave up the external choice,
    // so stopping it leaves I2P off until the user chooses the external router again.
    assertEquals("", host(applied.get(1)));
    assertEquals("192.168.1.9", ConnectionSettings.I2P_HOSTNAME.getValue(), "still saved");
    assertEquals(false, ConnectionSettings.I2P_ENABLED.getValue());
  }

  @Test
  void aStartThatFailsNeverPointsTheEngineAtItAndRestoresNothing() throws Exception {
    failStart = true;
    assertTrue(router.turnOn());
    await(State.OFF);
    Thread.sleep(100);
    assertEquals(0, appliedCount());
    assertEquals("boom", router.lifecycle().getLastError());
  }

  @Test
  void startingTheBuiltInRouterGivesUpTheExternalChoice() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    router.turnOn();
    await(State.STARTED);
    assertEquals(false, ConnectionSettings.I2P_ENABLED.getValue(), "either one, never both");
    assertTrue(
        I2pEventLog.instance().snapshot().stream()
            .anyMatch(e -> e.text().contains("Switched to the built-in router")));
  }

  @Test
  void theLifecycleOfTheBuiltInRouterIsLogged() throws Exception {
    long before =
        I2pEventLog.instance().since(0, 1).stream()
            .mapToLong(I2pEventLog.Entry::id)
            .max()
            .orElse(0);
    router.turnOn();
    await(State.STARTED);
    router.turnOff();
    await(State.OFF);
    String all =
        I2pEventLog.instance().since(before, 50).stream()
            .map(I2pEventLog.Entry::text)
            .reduce("", (a, b) -> a + "\n" + b);
    assertTrue(all.contains("Starting the built-in I2P router"), all);
    assertTrue(all.contains("is running"), all);
    assertTrue(all.contains("Stopping the built-in I2P router"), all);
    assertTrue(all.contains("is off"), all);
  }

  /** Choosing an external router in this time has to stop this one too. */
  @Test
  void itIsStartingFromTheRequestUntilTheEngineUsesIt() throws Exception {
    java.util.concurrent.CountDownLatch up = new java.util.concurrent.CountDownLatch(1);
    BuiltinI2pRouter slow =
        new BuiltinI2pRouter(
            new I2pRouterLifecycle.Runner() {
              @Override
              public void start() throws Exception {
                up.await();
              }

              @Override
              public void stop() {}
            },
            change -> {},
            () -> 7656);
    java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
    slow.lifecycle()
        .addListener(
            (state, error) -> {
              if (state == State.STARTED) {
                started.countDown();
              }
            });
    assertFalse(slow.startingOrNotOnEngine());

    slow.turnOn();
    assertTrue(slow.startingOrNotOnEngine());

    up.countDown();
    assertTrue(started.await(10, java.util.concurrent.TimeUnit.SECONDS));
    assertFalse(slow.startingOrNotOnEngine(), "the engine is on it now");
    slow.turnOff();
  }
}
