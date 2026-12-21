/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui.transfers;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import android.app.Application;
import com.frostwire.android.core.ConfigurationManager;
import com.frostwire.android.gui.NetworkManager;
import com.frostwire.android.libtorrent.LoopbackTorrent;
import com.frostwire.android.libtorrent.TestEngine;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.bittorrent.BTDownload;
import com.frostwire.transfers.TransferState;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * How the daily data limit (frostwire/frostwire#28) pauses and resumes torrents, over a real
 * libtorrent session on 127.0.0.1: it stops only torrents that were running, resumes only those it
 * stopped, never takes over a pause by the user or the network policy, and its pause is not saved
 * as the user's.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class DailyDataLimitTorrentHoldTest {

  @Rule public TemporaryFolder tmp = new TemporaryFolder();

  private LoopbackTorrent torrent;
  private TransferManager manager;
  private MockedStatic<SystemUtils> system;
  private MockedStatic<TransferManager> managers;
  private MockedStatic<ConfigurationManager> configStatic;
  private MockedStatic<NetworkManager> networkStatic;

  @Before
  public void setUp() throws Exception {
    system = mockStatic(SystemUtils.class, CALLS_REAL_METHODS);
    system
        .when(() -> SystemUtils.postToHandler(any(), any(Runnable.class)))
        .thenAnswer(
            call -> {
              ((Runnable) call.getArgument(1)).run();
              return null;
            });
    torrent = new LoopbackTorrent(tmp.newFolder("root").toPath());
    manager = mock(TransferManager.class);
    managers = mockStatic(TransferManager.class);
    managers.when(TransferManager::getCurrentMountAvailableBytes).thenReturn(Long.MAX_VALUE);
    configStatic = mockStatic(ConfigurationManager.class);
    configStatic.when(ConfigurationManager::instance).thenReturn(mock(ConfigurationManager.class));
    NetworkManager network = mock(NetworkManager.class);
    networkStatic = mockStatic(NetworkManager.class);
    networkStatic.when(NetworkManager::instance).thenReturn(network);
  }

  @After
  public void tearDown() {
    torrent.close();
    networkStatic.close();
    configStatic.close();
    managers.close();
    system.close();
  }

  /** A running transfer of the loopback album. */
  private UIBittorrentDownload running() throws Exception {
    UIBittorrentDownload ui = new UIBittorrentDownload(manager, torrent.add(null, false));
    assertRunning(ui);
    return ui;
  }

  /**
   * Waits until libtorrent reports the torrent running (it pauses and resumes asynchronously),
   * reading its status here rather than waiting for the shared refresh pool. A timeout says what
   * every input of the pause state was.
   */
  private void assertRunning(UIBittorrentDownload ui) {
    TestEngine.await(
        () -> {
          ui.getDl().refreshStatusCache();
          ui.updateCachedState();
          return !ui.isPaused() && !ui.getDl().isPaused();
        },
        "the torrent to run",
        () -> describe(ui));
  }

  /** Waits until libtorrent reports the torrent paused, reading its status as above. */
  private void assertHeld(UIBittorrentDownload ui) {
    TestEngine.await(
        () -> {
          ui.getDl().refreshStatusCache();
          ui.updateCachedState();
          // the state comes from a status libtorrent may report a moment later
          return ui.isPaused() && ui.getDl().isPaused() && ui.getState() == TransferState.PAUSED;
        },
        "the torrent to pause",
        () -> describe(ui));
  }

  private String describe(UIBittorrentDownload ui) {
    BTDownload dl = ui.getDl();
    return "ui paused="
        + ui.isPaused()
        + " ui state="
        + ui.getState()
        + " data limit paused="
        + ui.isPausedForDataLimit()
        + " dl paused="
        + dl.isPaused()
        + " dl was paused="
        + dl.wasPaused()
        + " dl state="
        + dl.getState()
        + " network hold="
        + dl.getNetworkHold()
        + " engine running="
        + torrent.local.engine.isRunning()
        + " engine paused="
        + torrent.local.engine.isPausedCached()
        + " libtorrent: "
        + TestEngine.describe(dl.getTorrentHandle());
  }

  @Test
  public void theLimitPausesARunningTorrentAndResumesItWhenItLifts() throws Exception {
    UIBittorrentDownload ui = running();
    BTDownload dl = ui.getDl();

    ui.pauseForDataLimit();

    assertHeld(ui);
    assertTrue(ui.isPausedForDataLimit());
    assertFalse("the limit's pause is not the user's, so a restart resumes it", dl.wasPaused());
    // holding it again changes nothing
    ui.pauseForDataLimit();
    assertTrue(ui.isPausedForDataLimit());

    ui.resumeFromDataLimit(false);

    assertRunning(ui);
    assertFalse(ui.isPausedForDataLimit());
    // nothing held any more: resuming again does nothing
    ui.resumeFromDataLimit(false);
    assertRunning(ui);
  }

  @Test
  public void theLimitNeverTouchesATorrentTheUserPaused() throws Exception {
    UIBittorrentDownload ui = running();
    ui.pause();

    ui.pauseForDataLimit();
    assertFalse(ui.isPausedForDataLimit());
    ui.resumeFromDataLimit(false);

    assertHeld(ui);
    assertTrue(ui.getDl().wasPaused());
  }

  @Test
  public void aTorrentTheUserPausesWhileHeldStaysPausedWhenTheLimitLifts() throws Exception {
    UIBittorrentDownload ui = running();
    ui.pauseForDataLimit();

    ui.pause();
    ui.resumeFromDataLimit(false);

    assertHeld(ui);
    assertFalse(ui.isPausedForDataLimit());
    assertTrue(ui.getDl().wasPaused());
  }

  @Test
  public void theLimitLeavesANetworkPolicyPauseToThePolicy() throws Exception {
    UIBittorrentDownload ui = running();
    ui.pauseForPolicy();

    ui.pauseForDataLimit();
    assertFalse(ui.isPausedForDataLimit());
    ui.resumeFromDataLimit(false);
    assertHeld(ui);

    ui.resumeFromPolicy();
    assertRunning(ui);
  }

  @Test
  public void aResumeAskedForWhileTheLimitIsReachedWaitsForTheLimitToLift() throws Exception {
    UIBittorrentDownload ui = running();
    ui.pause();
    when(manager.isDailyDataLimitReached()).thenReturn(true);

    ui.resume();

    assertHeld(ui);
    assertTrue("it runs once the limit lifts", ui.isPausedForDataLimit());
    assertFalse("the user's pause is over, also after a restart", ui.getDl().wasPaused());
    when(manager.isDailyDataLimitReached()).thenReturn(false);
    ui.resumeFromDataLimit(false);
    assertRunning(ui);
    assertFalse(ui.getDl().wasPaused());
  }

  @Test
  public void aResumeAskedForWhileTheLimitIsReachedSurvivesARestartBeforeItLifts()
      throws Exception {
    UIBittorrentDownload ui = running();
    ui.pause();
    when(manager.isDailyDataLimitReached()).thenReturn(true);
    ui.resume();

    // the app restarts the same day: the transfers list wraps the saved torrent again
    UIBittorrentDownload restored = new UIBittorrentDownload(manager, ui.getDl());

    assertHeld(restored);
    assertTrue(restored.isPausedForDataLimit());
    when(manager.isDailyDataLimitReached()).thenReturn(false);
    restored.resumeFromDataLimit(false);
    assertRunning(restored);
  }

  @Test
  public void aTorrentAddedWhileTheLimitIsReachedWaitsPaused() throws Exception {
    when(manager.isDailyDataLimitReached()).thenReturn(true);

    UIBittorrentDownload ui = new UIBittorrentDownload(manager, torrent.add(null, false));

    assertHeld(ui);
    assertTrue(ui.isPausedForDataLimit());
    assertFalse(ui.getDl().wasPaused());
    when(manager.isDailyDataLimitReached()).thenReturn(false);
    ui.resumeFromDataLimit(false);
    assertRunning(ui);
  }

  @Test
  public void aResumeRacingTheLimitLiftingStillRuns() throws Exception {
    UIBittorrentDownload ui = running();
    ui.pause();
    // reached when the resume looks, lifted (and its resume gone past) right after
    when(manager.isDailyDataLimitReached()).thenReturn(true, false);

    ui.resume();

    assertRunning(ui);
    assertFalse(ui.isPausedForDataLimit());
  }

  @Test
  public void aTorrentAddedAsTheLimitLiftsRuns() throws Exception {
    when(manager.isDailyDataLimitReached()).thenReturn(true, false);

    UIBittorrentDownload ui = new UIBittorrentDownload(manager, torrent.add(null, false));

    assertRunning(ui);
    assertFalse(ui.isPausedForDataLimit());
  }

  @Test
  public void aNetworkPolicyLiftingWhileTheLimitIsReachedHandsTheTorrentToTheLimit()
      throws Exception {
    UIBittorrentDownload ui = running();
    ui.pauseForPolicy();
    when(manager.isDailyDataLimitReached()).thenReturn(true);

    ui.resumeFromPolicy();

    assertHeld(ui);
    assertTrue(ui.isPausedForDataLimit());
    when(manager.isDailyDataLimitReached()).thenReturn(false);
    ui.resumeFromDataLimit(false);
    assertRunning(ui);
  }

  @Test
  public void theLimitLiftingWhileTheNetworkPolicyForbidsTorrentsHandsThemToThePolicy()
      throws Exception {
    UIBittorrentDownload ui = running();
    ui.pauseForDataLimit();

    ui.resumeFromDataLimit(true);

    assertHeld(ui);
    assertFalse(ui.isPausedForDataLimit());
    // the network policy resumes it once it allows torrents again
    ui.resumeFromPolicy();
    assertRunning(ui);
  }
}
