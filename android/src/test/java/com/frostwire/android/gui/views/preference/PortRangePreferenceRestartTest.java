/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.views.preference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import android.app.Application;
import android.content.DialogInterface;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.FragmentActivity;
import com.frostwire.android.R;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.transfers.TransferManager;
import com.frostwire.android.gui.views.ViewTestSupport;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTContext;
import com.frostwire.bittorrent.BTEngine;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;
import org.robolectric.shadows.ShadowToast;

/** The "restart the torrent engine" prompt shown after the port range changes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class PortRangePreferenceRestartTest {

  private MockedStatic<SystemUtils> system;
  private MockedStatic<BTEngine> engines;
  private MockedStatic<TransferManager> transfers;
  private BTEngine engine;
  private TransferManager transferManager;
  private BTContext previousContext;
  private FragmentActivity activity;
  private PortRangePreference preference;

  @Before
  public void setUp() {
    ViewTestSupport.installUiThreadPlatform();
    ConfigurationManager config = ViewTestSupport.configuration();
    // other tests persist their own ranges in the shared settings
    config.setInt(
        Constants.PREF_KEY_TORRENT_INCOMING_PORT_START,
        Constants.DEFAULT_TORRENT_INCOMING_PORT_START);
    config.setInt(
        Constants.PREF_KEY_TORRENT_INCOMING_PORT_END, Constants.DEFAULT_TORRENT_INCOMING_PORT_END);
    system = mockStatic(SystemUtils.class, CALLS_REAL_METHODS);
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            i -> {
              ((Runnable) i.getArgument(1)).run();
              return null;
            });
    system
        .when(() -> SystemUtils.postToUIThread(any(Runnable.class)))
        .thenAnswer(
            i -> {
              ((Runnable) i.getArgument(0)).run();
              return null;
            });
    engine = mock(BTEngine.class);
    engines = mockStatic(BTEngine.class);
    engines.when(BTEngine::getInstance).thenReturn(engine);
    transferManager = mock(TransferManager.class);
    transfers = mockStatic(TransferManager.class);
    transfers.when(TransferManager::instance).thenReturn(transferManager);
    previousContext = BTEngine.ctx;
    BTEngine.ctx = new BTContext();
    activity = Robolectric.buildActivity(FragmentActivity.class).setup().get();
    activity.setTheme(R.style.Theme_FrostWire);
    preference = new PortRangePreference(activity, null);
  }

  @After
  public void tearDown() {
    BTEngine.ctx = previousContext;
    transfers.close();
    engines.close();
    system.close();
  }

  private AlertDialog changePortsAndGetPrompt(int start, int end) {
    preference.setPortRange(start, end);
    ShadowLooper.idleMainLooper();
    AlertDialog prompt = (AlertDialog) ShadowDialog.getLatestDialog();
    assertNotNull(prompt);
    return prompt;
  }

  private void restartNow(int start, int end) {
    changePortsAndGetPrompt(start, end).getButton(DialogInterface.BUTTON_POSITIVE).performClick();
    ShadowLooper.idleMainLooper();
  }

  @Test
  public void restartingLaterOnlyTellsTheUserTheSettingsWereSaved() {
    changePortsAndGetPrompt(2000, 3000).getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
    ShadowLooper.idleMainLooper();

    assertEquals(
        activity.getString(R.string.port_settings_saved_restart_later),
        ShadowToast.getTextOfLatestToast());
    verify(engine, never()).pause();
  }

  @Test
  public void restartingNowPausesTheTransfersAndTheEngineThenResumesIt() {
    restartNow(2000, 3000);

    InOrder order = inOrder(transferManager, engine);
    order.verify(transferManager).pauseTorrents();
    order.verify(engine).pause();
    order.verify(engine).resume();
    assertEquals(
        activity.getString(R.string.torrent_engine_restarted), ShadowToast.getTextOfLatestToast());
  }

  @Test
  public void aConfiguredRangeIsHandedToTheEngineContextAsIs() {
    restartNow(2000, 3000);

    assertEquals("0.0.0.0:2000,[::]:2000", BTEngine.ctx.interfaces);
    assertEquals(1000, BTEngine.ctx.retries);
  }

  @Test
  public void aSinglePortGetsOneRetry() {
    restartNow(4242, 4242);

    assertEquals("0.0.0.0:4242,[::]:4242", BTEngine.ctx.interfaces);
    assertEquals(1, BTEngine.ctx.retries);
  }

  @Test
  public void theDefaultRangeUsesARandomPortBetween37000And57000WithTenRetries() {
    // the default range is not what is being applied, so pick another one first
    preference.setPortRange(2000, 3000);
    ShadowLooper.idleMainLooper();
    restartNow(1024, 57000);

    String interfaces = BTEngine.ctx.interfaces;
    int port = Integer.parseInt(interfaces.substring("0.0.0.0:".length(), interfaces.indexOf(',')));
    assertTrue("port " + port, port >= 37000 && port < 57000);
    assertEquals("0.0.0.0:" + port + ",[::]:" + port, interfaces);
    assertEquals(10, BTEngine.ctx.retries);
  }

  @Test
  public void withoutAnEngineContextTheRestartStillResumesTheEngine() {
    BTEngine.ctx = null;

    restartNow(2000, 3000);

    verify(engine).resume();
  }

  @Test
  public void aFailureWhilePausingIsReportedToTheUser() {
    doThrow(new IllegalStateException("boom")).when(engine).pause();

    restartNow(2000, 3000);

    verify(engine, never()).resume();
    assertEquals(
        activity.getString(R.string.error_restarting_torrent_engine, "boom"),
        ShadowToast.getTextOfLatestToast());
  }
}
