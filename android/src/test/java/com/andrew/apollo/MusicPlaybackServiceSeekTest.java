/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static com.andrew.apollo.FakeMediaStore.cursor;
import static com.andrew.apollo.FakeMediaStore.row;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;
import androidx.media3.common.Player;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** Picking a song and dragging the slider at once, while its file is still being opened. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceSeekTest {

  @Rule public TemporaryFolder folder = new TemporaryFolder();

  private ApolloServiceFixture fixture;
  private MusicPlaybackService service;

  @Before
  public void setUp() throws Exception {
    fixture = ApolloServiceFixture.start();
    FakeMediaStore.install();
    FakeConfig.install();
    service = fixture.service;
    final File song = folder.newFile("song.wav");
    Files.write(song.toPath(), silence(30));
    FakeMediaStore.openableFile = song;
    FakeMediaStore.onQuery =
        (uri, columns, where, args, order) ->
            uri.getPath().contains("/albums")
                ? cursor(columns, row("artist", "Band"))
                : cursor(
                    columns,
                    row("_id", 3L, "title", "Song", "album_id", 9L, "_data", song.getPath()));
    // Without audio focus nothing plays: here even a moment of playing can end the song, or the
    // next one, since Robolectric's AudioTrack takes all of it at once.
    shadowOf(service.getSystemService(AudioManager.class))
        .setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED);
    service.handleCommandIntent(new Intent()); // the service makes its own player, for real files
    idle();
  }

  @After
  public void tearDown() throws Exception {
    final Player player = service.getSessions().get(0).getPlayer();
    fixture.stop();
    player.release();
    FakeConfig.uninstall();
  }

  private static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  private static byte[] silence(int seconds) {
    final int rate = 8_000;
    final int size = 2 * rate * seconds;
    final ByteBuffer wav = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN);
    wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + size);
    wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
    wav.putShort((short) 1).putShort((short) 1).putInt(rate).putInt(2 * rate);
    wav.putShort((short) 2).putShort((short) 16);
    wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(size);
    return wav.array();
  }

  @Test
  public void aSeekRightAfterPickingASongIsKept() throws Exception {
    final Player player = service.getSessions().get(0).getPlayer();
    service.open(new long[] {1, 2, 3, 4}, 0);
    service.setQueuePosition(2);
    // Media3 lets controllers seek only when it knows that the song can be seeked.
    assertFalse(player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
    service.seek(28_500);
    service.pause();

    waitUntilReady(player);
    assertEquals(30_000, player.getDuration());
    assertEquals(2, service.getQueuePosition());
    assertEquals(28_500, player.getCurrentPosition());
    assertTrue(player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
  }

  /**
   * The player thread hasn't got to the pick when the slider moves; the song before was shorter.
   */
  @Test
  public void aSeekIsNotLimitedByTheSongBefore() throws Exception {
    final Player player = service.getSessions().get(0).getPlayer();
    service.open(new long[] {1}, 0); // alone: ExoPlayer opens the next songs early
    service.pause();
    waitUntilReady(player);
    assertEquals(30_000, service.duration());
    final File longer = folder.newFile("longer.wav");
    Files.write(longer.toPath(), silence(60));
    FakeMediaStore.openableFile = longer;

    final Thread screen =
        new Thread(
            () -> {
              service.open(new long[] {2}, 0);
              service.seek(45_000);
              service.pause();
            });
    screen.start();
    screen.join();
    idle();
    waitUntilReady(player);

    assertEquals(2, service.getAudioId());
    assertEquals(60_000, player.getDuration());
    assertEquals(45_000, player.getCurrentPosition());
    assertEquals("not past the end", 60_000, service.seek(70_000));
    assertEquals(60_000, player.getCurrentPosition(), 10);
  }

  /** The player thread has neither the queue nor the seek yet when the screen sends both. */
  @Test
  public void aSeekRightAfterOpeningTheFirstQueueIsKept() throws Exception {
    final Player player = service.getSessions().get(0).getPlayer();
    assertEquals("nothing is queued", 0, service.getQueue().length);

    final Thread screen =
        new Thread(
            () -> {
              service.open(new long[] {1, 2, 3, 4}, 1);
              service.seek(20_000);
              service.pause();
            });
    screen.start();
    screen.join();
    idle();
    waitUntilReady(player);

    assertEquals(1, service.getQueuePosition());
    assertEquals(20_000, player.getCurrentPosition());
    assertEquals(20_000, service.position());
  }

  /** ExoPlayer would keep the position for songs a controller adds, which come without one. */
  @Test
  public void aSeekWithNothingQueuedDoesNotMoveTheNextSong() throws Exception {
    final Player player = service.getSessions().get(0).getPlayer();

    assertEquals(-1, service.seek(20_000));
    idle();
    player.addMediaItem(PlaybackQueue.mediaItemOf(2));
    player.prepare();
    waitUntilReady(player);

    assertEquals(0, player.getCurrentPosition());
    assertEquals(0, service.position());
  }

  private static void waitUntilReady(Player player) throws InterruptedException {
    final long deadline = System.currentTimeMillis() + 20_000;
    while (player.getPlaybackState() != Player.STATE_READY
        && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
      Thread.sleep(5); // for the player's other threads
    }
    idle();
    assertEquals(Player.STATE_READY, player.getPlaybackState());
  }
}
