/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.i2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
  void anExternalRouterTheUserSavedComesBackWhenTheBuiltinOneStops() throws Exception {
    ConnectionSettings.I2P_ENABLED.setValue(true);
    ConnectionSettings.I2P_HOSTNAME.setValue("192.168.1.9");
    ConnectionSettings.I2P_PORT.setValue(7656);

    assertTrue(router.turnOn());
    await(State.STARTED);
    awaitApplied(1);
    assertTrue(router.turnOff());
    await(State.OFF);
    awaitApplied(2);

    assertEquals("192.168.1.9", host(applied.get(1)));
    assertEquals(7656, port(applied.get(1)));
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
}
