/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.services;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.i2p.EmbeddedI2pRouter;
import com.frostwire.i2p.I2pRouterLifecycle;
import com.frostwire.jlibtorrent.SettingsPack;
import com.frostwire.jlibtorrent.swig.settings_pack;
import org.junit.Test;
import org.mockito.MockedStatic;

public class AndroidI2pRouterTest {

  @Test
  public void numbersStoredAsTextParseWithAFallback() {
    assertEquals(7656, AndroidI2pRouter.parseInt("7656", 1));
    assertEquals(42, AndroidI2pRouter.parseInt(" 42 ", 1));
    assertEquals(3, AndroidI2pRouter.parseInt("", 3));
    assertEquals(3, AndroidI2pRouter.parseInt("abc", 3));
    assertEquals(3, AndroidI2pRouter.parseInt(null, 3));
  }

  private static ConfigurationManager configuration(boolean enabled, String host, String port) {
    ConfigurationManager cm = mock(ConfigurationManager.class);
    when(cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ENABLED)).thenReturn(enabled);
    when(cm.getBoolean(Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED)).thenReturn(true);
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_HOSTNAME)).thenReturn(host);
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_PORT)).thenReturn(port);
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY)).thenReturn("2");
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY)).thenReturn("oops");
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH)).thenReturn("1");
    when(cm.getString(Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH)).thenReturn(null);
    return cm;
  }

  @Test
  public void theEmbeddedSettingsPointAtLoopbackOnTheRoutersPortWhateverTheExternalOnesSay() {
    try (MockedStatic<ConfigurationManager> configurations =
        mockStatic(ConfigurationManager.class)) {
      ConfigurationManager cm1 = configuration(false, "192.168.1.5", "7777");
      configurations.when(ConfigurationManager::instance).thenReturn(cm1);
      SettingsPack pack = new SettingsPack();
      AndroidI2pRouter.fillEmbedded(pack, 40123);
      assertEquals(
          "127.0.0.1", pack.getString(settings_pack.string_types.i2p_hostname.swigValue()));
      assertEquals(40123, pack.getInteger(settings_pack.int_types.i2p_port.swigValue()));
      assertEquals(2, pack.getInteger(settings_pack.int_types.i2p_inbound_quantity.swigValue()));
      assertEquals(3, pack.getInteger(settings_pack.int_types.i2p_outbound_quantity.swigValue()));
      assertEquals(1, pack.getInteger(settings_pack.int_types.i2p_inbound_length.swigValue()));
      assertEquals(3, pack.getInteger(settings_pack.int_types.i2p_outbound_length.swigValue()));
    }
  }

  @Test
  public void theSavedSettingsAreTheExternalRouterOrNoI2pAtAll() {
    try (MockedStatic<ConfigurationManager> configurations =
        mockStatic(ConfigurationManager.class)) {
      ConfigurationManager cm2 = configuration(true, "192.168.1.5", "7777");
      configurations.when(ConfigurationManager::instance).thenReturn(cm2);
      SettingsPack external = new SettingsPack();
      AndroidI2pRouter.fillSaved(external);
      assertEquals(
          "192.168.1.5", external.getString(settings_pack.string_types.i2p_hostname.swigValue()));
      assertEquals(7777, external.getInteger(settings_pack.int_types.i2p_port.swigValue()));

      ConfigurationManager cm3 = configuration(false, "192.168.1.5", "7777");
      configurations.when(ConfigurationManager::instance).thenReturn(cm3);
      SettingsPack off = new SettingsPack();
      AndroidI2pRouter.fillSaved(off);
      assertEquals("", off.getString(settings_pack.string_types.i2p_hostname.swigValue()));
    }
  }

  @Test
  public void theServiceGoingAwayNeverCreatesTheRouter() {
    assertNull(AndroidI2pRouter.peek());
    AndroidI2pRouter.onServiceDestroyed(null);
    assertNull(AndroidI2pRouter.peek());
  }

  private static final class Runner implements I2pRouterLifecycle.Runner {
    final java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);

    @Override
    public void start() throws Exception {
      release.await(10, java.util.concurrent.TimeUnit.SECONDS);
    }

    @Override
    public void stop() {}
  }

  @Test
  public void theUsersChoiceIsRememberedByTurnOnAndForgottenByTurnOffButNotByAServiceStop()
      throws Exception {
    try (MockedStatic<ConfigurationManager> configurations =
        mockStatic(ConfigurationManager.class)) {
      ConfigurationManager cm = mock(ConfigurationManager.class);
      configurations.when(ConfigurationManager::instance).thenReturn(cm);
      Runner runner = new Runner();
      AndroidI2pRouter router =
          new AndroidI2pRouter(
              new EmbeddedI2pRouter(runner, fill -> {}, () -> 1, (s, p) -> {}, s -> {}));

      assertFalse("nothing to stop yet", router.stopKeepingUserChoice());

      assertTrue(router.turnOn());
      verify(cm).setBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON, true);
      // a service stop while it is starting stops it and leaves the choice alone
      assertTrue(router.stopKeepingUserChoice());
      verify(cm, never()).setBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON, false);
      runner.release.countDown();
      long end = System.currentTimeMillis() + 10_000;
      while (router.lifecycle().getState() != I2pRouterLifecycle.State.OFF
          && System.currentTimeMillis() < end) {
        Thread.sleep(5);
      }
      assertEquals(I2pRouterLifecycle.State.OFF, router.lifecycle().getState());
      assertFalse("already off: no message", router.stopKeepingUserChoice());

      router.turnOff();
      verify(cm).setBoolean(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_WAS_ON, false);
    }
  }
}
