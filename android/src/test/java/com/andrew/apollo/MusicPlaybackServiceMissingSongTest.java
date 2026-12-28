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
import android.os.Looper;
import androidx.media3.common.Player;
import java.io.File;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Songs whose file is gone stay in the queue (GitHub #1705), so playback comes to them: it skips
 * them, and stops when too many follow each other. With the service's own ExoPlayer.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceMissingSongTest {

  @Rule public TemporaryFolder folder = new TemporaryFolder();

  private ApolloServiceFixture fixture;
  private MusicPlaybackService service;
  private Player player;

  /** The queue positions that were current, in order. */
  private final List<Integer> visited = new ArrayList<>();

  @Before
  public void setUp() throws Exception {
    fixture = ApolloServiceFixture.start();
    FakeMediaStore.install();
    FakeConfig.install();
    service = fixture.service;
    final File song = folder.newFile("song.wav");
    Files.write(song.toPath(), MusicPlaybackServiceSeekTest.silence(1));
    FakeMediaStore.openableFile = song;
    FakeMediaStore.onQuery =
        (uri, columns, where, args, order) ->
            uri.getPath().contains("/albums")
                ? cursor(columns, row("artist", "Band"))
                : cursor(
                    columns,
                    row("_id", 3L, "title", "Song", "album_id", 9L, "_data", song.getPath()));
    service.handleCommandIntent(new Intent()); // the service makes its own player, for real files
    shadowOf(Looper.getMainLooper()).idle();
    player = service.getSessions().get(0).getPlayer();
  }

  @After
  public void tearDown() throws Exception {
    fixture.stop();
    player.release();
    FakeConfig.uninstall();
  }

  private void runUntil(BooleanSupplier done) throws InterruptedException {
    final long deadline = System.currentTimeMillis() + 30_000;
    while (!done.getAsBoolean() && System.currentTimeMillis() < deadline) {
      shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10));
      final int position = service.getQueuePosition();
      if (visited.isEmpty() || visited.get(visited.size() - 1) != position) {
        visited.add(position);
      }
      Thread.sleep(2); // for the player's other threads
    }
    assertTrue("at " + visited, done.getAsBoolean());
  }

  /** Not playing, and nothing starts it again. */
  private void assertStopsForGood() throws InterruptedException {
    runUntil(() -> !service.isPlaying());
    final int end = service.getQueuePosition();
    final long until = System.currentTimeMillis() + 1_000;
    runUntil(() -> System.currentTimeMillis() > until);
    assertFalse(service.isPlaying());
    assertEquals(end, service.getQueuePosition());
  }

  @Test
  public void oneMissingSongIsSkipped() throws Exception {
    FakeMediaStore.missingFiles = Set.of(2L);
    service.setRepeatMode(MusicPlaybackService.REPEAT_NONE);
    service.open(new long[] {1, 2, 3}, 0);

    runUntil(() -> service.getQueuePosition() == 2 && player.getCurrentPosition() > 0);

    assertEquals(List.of(0, 1, 2), visited);
    assertEquals(3, service.getQueue().length);
  }

  @Test
  public void severalMissingSongsInARowAreSkipped() throws Exception {
    FakeMediaStore.missingFiles = Set.of(2L, 3L, 4L, 5L);
    service.setRepeatMode(MusicPlaybackService.REPEAT_NONE);
    service.open(new long[] {1, 2, 3, 4, 5, 6}, 0);

    runUntil(() -> service.getQueuePosition() == 5 && player.getCurrentPosition() > 0);

    assertEquals(List.of(0, 1, 2, 3, 4, 5), visited);
  }

  @Test
  public void aQueueOfOnlyMissingSongsStopsInEveryMode() throws Exception {
    for (int repeat :
        new int[] {
          MusicPlaybackService.REPEAT_NONE,
          MusicPlaybackService.REPEAT_CURRENT,
          MusicPlaybackService.REPEAT_ALL
        }) {
      for (int size : new int[] {1, 3, 2_500}) {
        final long[] ids = LongStream.range(0, size).toArray();
        FakeMediaStore.missingFiles = LongStream.of(ids).boxed().collect(Collectors.toSet());
        service.setRepeatMode(repeat);
        visited.clear();
        service.open(ids, 0);
        service.play();
        shadowOf(Looper.getMainLooper()).idle();

        assertStopsForGood();
        assertTrue("repeat " + repeat + ", " + visited, visited.size() <= 11);
        assertEquals(size, service.getQueue().length);
      }
    }
  }

  @Test
  public void aMissingSongPickedWhilePausedDoesNotStartPlaying() throws Exception {
    FakeMediaStore.missingFiles = Set.of(2L);
    service.open(new long[] {1, 2, 3}, 0);
    service.pause();
    player.seekTo(1, 0);

    assertStopsForGood();

    assertEquals(1, service.getQueuePosition());
  }
}
