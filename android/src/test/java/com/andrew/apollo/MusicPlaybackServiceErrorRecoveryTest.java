/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.doReturn;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.os.Looper;
import android.os.Message;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.ExoPlayer;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.Mockito;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * After ExoPlayer fails to play a song the service skips to the next one while it is playing, and
 * gives up once as many songs as the queue holds (at most ten) failed in a row, instead of cycling
 * through a queue of unplayable files forever.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceErrorRecoveryTest {

  private static final int SERVER_DIED = 4;

  private ApolloServiceFixture fixture;
  private MusicPlaybackService service;
  private ExoPlayer failing;

  @Before
  public void setUp() throws Exception {
    fixture = ApolloServiceFixture.start();
    FakeMediaStore.install();
    service = fixture.service;
    failing = Mockito.spy(fixture.player);
    service.attachPlayer(failing);
  }

  @After
  public void tearDown() throws Exception {
    fixture.stop();
  }

  private static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  private static void playerFailed() {
    MusicPlaybackService.MusicPlayerHandler handler = MusicPlaybackService.getMusicPlayerHandler();
    handler.handleMessage(Message.obtain(handler, SERVER_DIED));
    idle();
  }

  private void failEveryPlayback() {
    doReturn(
            ExoPlaybackException.createForSource(
                new java.io.IOException("cannot decode"),
                androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED))
        .when(failing)
        .getPlayerError();
  }

  @Test
  public void aFailedSongWhilePlayingSkipsToTheNextOne() {
    service.open(new long[] {10, 20, 30}, 0);
    idle();
    assertEquals(10, service.getAudioId());
    failEveryPlayback();

    playerFailed();

    assertEquals(20, service.getAudioId());
  }

  @Test
  public void aQueueOfUnplayableSongsIsGivenUpOnAfterEverySongFailedOnce() {
    service.setRepeatMode(MusicPlaybackService.REPEAT_ALL);
    service.open(new long[] {10, 20, 30}, 0);
    idle();
    failEveryPlayback();

    playerFailed(); // 10 -> 20
    playerFailed(); // 20 -> 30
    playerFailed(); // 30 -> 10: three songs, three failures
    assertEquals(10, service.getAudioId());
    assertTrue("still trying", service.isPlaying());
    playerFailed(); // one more than the queue holds

    assertFalse("the player was stopped", service.isPlaying());
  }

  @Test
  public void aRecoveredPlayerIsLeftAlone() {
    service.open(new long[] {10, 20}, 0);
    idle();
    failEveryPlayback();
    playerFailed();
    playerFailed(); // two songs, two failures: still trying
    assertTrue(service.getAudioId() > 0);

    // the player recovered: no error is pending, so nothing is skipped
    doReturn(null).when(failing).getPlayerError();
    long current = service.getAudioId();
    playerFailed();
    assertEquals(current, service.getAudioId());
  }
}
