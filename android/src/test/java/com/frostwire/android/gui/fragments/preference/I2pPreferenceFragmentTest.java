/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.fragments.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

import android.app.Application;
import androidx.preference.Preference;
import androidx.preference.SwitchPreference;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.ConfigurationRepository;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.fragments.FragmentTestHost;
import com.frostwire.android.gui.services.AndroidI2pRouter;
import com.frostwire.i2p.EmbeddedI2pRouter;
import com.frostwire.i2p.I2pRouterLifecycle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** The I2P settings screen: every I2P setting is here, and the built-in router's switch works. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class I2pPreferenceFragmentTest {
  /** Every I2P setting the app has, all of them on this screen. */
  static final String[] I2P_KEYS = {
    Constants.PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER,
    Constants.PREF_KEY_NETWORK_I2P_DEFAULT_NETWORK_MODE,
    Constants.PREF_KEY_NETWORK_I2P_LOG,
    Constants.PREF_KEY_NETWORK_I2P_ENABLED,
    Constants.PREF_KEY_NETWORK_I2P_HOSTNAME,
    Constants.PREF_KEY_NETWORK_I2P_PORT,
    Constants.PREF_KEY_NETWORK_I2P_TEST_CONNECTION,
    Constants.PREF_KEY_NETWORK_I2P_ALLOW_MIXED,
    Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY,
    Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_QUANTITY,
    Constants.PREF_KEY_NETWORK_I2P_INBOUND_LENGTH,
    Constants.PREF_KEY_NETWORK_I2P_OUTBOUND_LENGTH
  };

  private MockedStatic<ConfigurationRepository> repository;
  private MockedStatic<ConfigurationManager> configurations;

  @Before
  public void setUp() {
    repository = mockStatic(ConfigurationRepository.class);
    configurations = mockStatic(ConfigurationManager.class);
    configurations
        .when(ConfigurationManager::instance)
        .thenReturn(mock(ConfigurationManager.class));
  }

  @After
  public void tearDown() {
    configurations.close();
    repository.close();
  }

  private static TestI2pPreferenceFragment launch() {
    TestI2pPreferenceFragment fragment = new TestI2pPreferenceFragment();
    FragmentTestHost.launch(fragment);
    return fragment;
  }

  @Test
  public void everyI2pSettingIsOnThisScreen() {
    TestI2pPreferenceFragment fragment = launch();
    List<String> missing = new ArrayList<>();
    for (String key : I2P_KEYS) {
      if (fragment.findPreference(key) == null) {
        missing.add(key);
      }
    }
    assertTrue("missing: " + missing, missing.isEmpty());
  }

  @Test
  public void everyGroupOnTheScreenHasAHeading() {
    // a group without a title still takes the height of one: it showed as empty gaps
    TestI2pPreferenceFragment fragment = launch();
    androidx.preference.PreferenceScreen screen = fragment.getPreferenceScreen();
    List<String> untitled = new ArrayList<>();
    for (int i = 0; i < screen.getPreferenceCount(); i++) {
      Preference p = screen.getPreference(i);
      if (p instanceof androidx.preference.PreferenceCategory
          && (p.getTitle() == null || p.getTitle().toString().trim().isEmpty())) {
        untitled.add(String.valueOf(p.getKey()));
      }
    }
    assertTrue("groups without a heading: " + untitled, untitled.isEmpty());
  }

  @Test
  public void theOtherRouterSettingsHaveTheirOwnHeading() {
    TestI2pPreferenceFragment fragment = launch();
    Preference group = fragment.findPreference("frostwire.prefs.i2p.other_router_category");
    assertNotNull(group);
    assertEquals(fragment.getString(R.string.i2p_other_router_app), group.getTitle());
    assertEquals(group, fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_PORT).getParent());
  }

  @Test
  public void theTunnelSettingsHaveTheirOwnHeading() {
    TestI2pPreferenceFragment fragment = launch();
    Preference tunnels = fragment.findPreference("frostwire.prefs.i2p.tunnels_category");
    assertNotNull(tunnels);
    assertEquals(fragment.getString(R.string.i2p_advanced_settings), tunnels.getTitle());
    assertNotNull(
        fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY).getParent());
    assertEquals(
        tunnels,
        fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_INBOUND_QUANTITY).getParent());
  }

  /** A runner that records start/stop; start can fail, and returns when {@code release} opens. */
  static final class FakeRouterRunner implements I2pRouterLifecycle.Runner {
    final List<String> calls = new java.util.concurrent.CopyOnWriteArrayList<>();
    volatile Exception startFailure;
    volatile CountDownLatch release = new CountDownLatch(0);

    @Override
    public void start() throws Exception {
      calls.add("start");
      release.await(10, TimeUnit.SECONDS);
      if (startFailure != null) {
        throw startFailure;
      }
    }

    @Override
    public void stop() {
      calls.add("stop");
    }
  }

  public static class TestI2pPreferenceFragment extends I2pPreferenceFragment {
    final FakeRouterRunner routerRunner = new FakeRouterRunner();
    final AndroidI2pRouter router =
        new AndroidI2pRouter(
            new EmbeddedI2pRouter(
                routerRunner, fill -> {}, () -> 4242, (settings, port) -> {}, settings -> {}));

    @Override
    AndroidI2pRouter currentI2pRouter() {
      return router;
    }
  }

  private static void awaitState(AndroidI2pRouter router, I2pRouterLifecycle.State wanted)
      throws InterruptedException {
    long end = System.currentTimeMillis() + 10_000;
    while (router.lifecycle().getState() != wanted) {
      if (System.currentTimeMillis() > end) {
        throw new AssertionError("router is " + router.lifecycle().getState());
      }
      Thread.sleep(5);
    }
    // the screen hears about it on the main thread
    org.robolectric.shadows.ShadowLooper.idleMainLooper();
  }

  @Test
  public void theBuiltInI2pRouterSwitchStartsOffAndNothingStartsByItself() {
    TestI2pPreferenceFragment fragment = launch();
    SwitchPreference toggle =
        fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER);
    assertNotNull(toggle);
    assertFalse(toggle.isChecked());
    assertTrue(toggle.isEnabled());
    assertEquals(
        fragment.getString(R.string.i2p_builtin_router_summary_off),
        toggle.getSummary().toString());
    assertTrue(fragment.routerRunner.calls.isEmpty());
  }

  @Test
  public void tappingTheBuiltInI2pRouterSwitchStartsTheRouterAndShowsItIsStarting()
      throws Exception {
    TestI2pPreferenceFragment fragment = launch();
    SwitchPreference toggle =
        fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER);
    fragment.routerRunner.release = new CountDownLatch(1);

    // the framework must not flip it by itself: the router's state does
    assertFalse(PreferenceTestSupport.change(toggle, true));
    assertTrue(toggle.isChecked());
    assertEquals(
        fragment.getString(R.string.i2p_builtin_router_summary_starting),
        toggle.getSummary().toString());

    fragment.routerRunner.release.countDown();
    awaitState(fragment.router, I2pRouterLifecycle.State.STARTED);
    assertEquals(
        fragment.getString(R.string.i2p_builtin_router_summary_running),
        toggle.getSummary().toString());

    assertFalse(PreferenceTestSupport.change(toggle, false));
    awaitState(fragment.router, I2pRouterLifecycle.State.OFF);
    assertFalse(toggle.isChecked());
    assertEquals(java.util.Arrays.asList("start", "stop"), fragment.routerRunner.calls);
  }

  @Test
  public void aFailedRouterStartTurnsTheSwitchBackOffWithTheReason() throws Exception {
    TestI2pPreferenceFragment fragment = launch();
    SwitchPreference toggle =
        fragment.findPreference(Constants.PREF_KEY_NETWORK_I2P_BUILTIN_ROUTER);
    fragment.routerRunner.startFailure = new java.io.IOException("port in use");

    PreferenceTestSupport.change(toggle, true);
    awaitState(fragment.router, I2pRouterLifecycle.State.OFF);
    assertFalse(toggle.isChecked());
    assertTrue(toggle.getSummary().toString().contains("port in use"));
  }
}
