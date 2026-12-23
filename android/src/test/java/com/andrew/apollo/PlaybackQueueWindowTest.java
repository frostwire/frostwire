/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.session.MediaSession;
import androidx.media3.test.utils.FakeMediaSourceFactory;
import androidx.media3.test.utils.TestExoPlayerBuilder;
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper;
import androidx.test.core.app.ApplicationProvider;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.LongStream;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

/**
 * A queue too long to be ExoPlayer's playlist keeps only the songs around the current one there
 * (GitHub #1705), and nobody can tell: it does what a queue that is the whole playlist does. Most
 * tests run the same steps on both, on real ExoPlayers with fake media, and compare them after each
 * one.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class PlaybackQueueWindowTest {

  private static final int MAX_PLAYLIST = 8;
  private static final int REACH = 3;
  private static final int NONE = MusicPlaybackService.REPEAT_NONE;
  private static final int ALL = MusicPlaybackService.REPEAT_ALL;
  private static final int ONE = MusicPlaybackService.REPEAT_CURRENT;

  /** Shuffles as told by its seed; how often ExoPlayer is given a seed of its own is no matter. */
  private static final class OrderRandom extends Random {
    private static final long serialVersionUID = 1;

    OrderRandom(long seed) {
      super(seed);
    }

    @Override
    public long nextLong() {
      return 1;
    }
  }

  /** A queue, its player and what its listener heard. */
  private static final class Rig {
    final ExoPlayer player;
    final PlaybackQueue queue;
    final List<String> events = new ArrayList<>();
    int longestPlaylist;

    Rig(int maxPlaylist, int reach, long seed, MediaSource.Factory media) {
      player =
          new TestExoPlayerBuilder(ApplicationProvider.getApplicationContext())
              .setMediaSourceFactory(media)
              .build();
      queue =
          new PlaybackQueue(
              player,
              new PlaybackQueue.Listener() {
                @Override
                public void onQueueChanged() {
                  events.add("queue " + Arrays.toString(queueIds()));
                }

                @Override
                public void onSongChanged(long audioId) {
                  events.add("song " + audioId + " at " + queueIndex());
                }
              },
              new OrderRandom(seed),
              maxPlaylist,
              reach);
      player.addListener(
          new Player.Listener() {
            @Override
            public void onTimelineChanged(Timeline timeline, int reason) {
              longestPlaylist = Math.max(longestPlaylist, timeline.getWindowCount());
            }
          });
    }

    private long[] queueIds() {
      return queue.snapshot().ids();
    }

    private int queueIndex() {
      return queue.snapshot().index();
    }

    /** The songs a controller sees after the current one, in the order they play. */
    List<Long> upNext(int most) {
      return walk(most, true);
    }

    List<Long> playedBefore(int most) {
      return walk(most, false);
    }

    private List<Long> walk(int most, boolean forward) {
      final List<Long> ids = new ArrayList<>();
      int i = player.getCurrentMediaItemIndex();
      while (ids.size() < most) {
        i = step(i, forward);
        if (i == C.INDEX_UNSET) {
          break;
        }
        ids.add(PlaybackQueue.audioIdOf(player.getMediaItemAt(i)));
      }
      return ids;
    }

    private int step(int index, boolean forward) {
      final Timeline timeline = player.getCurrentTimeline();
      final boolean shuffle = player.getShuffleModeEnabled();
      final int repeat =
          player.getRepeatMode() == Player.REPEAT_MODE_ONE
              ? Player.REPEAT_MODE_OFF
              : player.getRepeatMode();
      if (timeline.isEmpty()) {
        return C.INDEX_UNSET;
      }
      return forward
          ? timeline.getNextWindowIndex(index, repeat, shuffle)
          : timeline.getPreviousWindowIndex(index, repeat, shuffle);
    }

    /** What a controller does to play one of the next songs it shows. */
    void controllerPlaysUpNext(int steps) {
      int i = player.getCurrentMediaItemIndex();
      for (int k = 0; k < steps; k++) {
        final int next = step(i, true);
        if (next == C.INDEX_UNSET) {
          break;
        }
        i = next;
      }
      player.seekTo(i, C.TIME_UNSET);
    }

    void settle() {
      try {
        TestPlayerRunHelper.runUntilPendingCommandsAreFullyHandled(player);
        if (player.getPlaybackState() == Player.STATE_BUFFERING) {
          TestPlayerRunHelper.advance(player).untilState(Player.STATE_READY);
        }
      } catch (Exception e) {
        throw new AssertionError(e);
      }
      Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    /** Plays the current song to its end, then pauses at the start of what follows. */
    void playSongThrough() {
      if (player.getPlaybackState() == Player.STATE_IDLE
          || player.getPlaybackState() == Player.STATE_ENDED
          || player.getMediaItemCount() == 0) {
        return;
      }
      final boolean last =
          player.getRepeatMode() != Player.REPEAT_MODE_ONE && !player.hasNextMediaItem();
      try {
        player.seekTo(9_900); // fake songs are 10 s long
        player.play();
        if (last) {
          TestPlayerRunHelper.advance(player).untilState(Player.STATE_ENDED);
          player.pause();
        } else {
          TestPlayerRunHelper.advance(player)
              .untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
          player.pause();
          player.seekTo(0);
        }
      } catch (Exception e) {
        throw new AssertionError(e);
      }
    }
  }

  private final List<Rig> rigs = new ArrayList<>();
  private final List<String> steps = new ArrayList<>();

  /** Keeps every song in the playlist. */
  private Rig whole;

  /** Keeps {@link #REACH} songs on each side of the current one once the queue is long. */
  private Rig windowed;

  @After
  public void tearDown() {
    for (Rig rig : rigs) {
      rig.player.release();
    }
  }

  private Rig newRig(int maxPlaylist, int reach, long seed, MediaSource.Factory media) {
    final Rig rig = new Rig(maxPlaylist, reach, seed, media);
    rigs.add(rig);
    return rig;
  }

  private void twoRigs(long seed) {
    whole = newRig(Integer.MAX_VALUE, REACH, seed, new FakeMediaSourceFactory());
    windowed = newRig(MAX_PLAYLIST, REACH, seed, new FakeMediaSourceFactory());
  }

  private void both(String step, Consumer<Rig> action) {
    steps.add(step);
    for (Rig rig : List.of(whole, windowed)) {
      try {
        action.accept(rig);
        rig.settle();
      } catch (Throwable t) {
        throw new AssertionError(rig == windowed ? "windowed: " + steps : "whole: " + steps, t);
      }
    }
    assertSame();
  }

  private void assertSame() {
    final String after = steps.toString();
    assertArrayEquals(after, whole.queueIds(), windowed.queueIds());
    assertEquals(after, whole.queueIndex(), windowed.queueIndex());
    assertEquals(after, whole.events, windowed.events);
    final long current = PlaybackQueue.audioIdOf(windowed.player.getCurrentMediaItem());
    assertEquals(after, current, windowed.queue.snapshot().audioId());
    assertEquals(after, whole.queue.snapshot().audioId(), current);
    assertEquals(after, whole.player.getPlaybackState(), windowed.player.getPlaybackState());
    assertEquals(after, whole.player.getCurrentPosition(), windowed.player.getCurrentPosition());
    assertEquals(after, whole.player.getRepeatMode(), windowed.player.getRepeatMode());
    assertEquals(
        after, whole.player.getShuffleModeEnabled(), windowed.player.getShuffleModeEnabled());
    assertEquals(after, whole.player.hasNextMediaItem(), windowed.player.hasNextMediaItem());
    assertEquals(
        after, whole.player.hasPreviousMediaItem(), windowed.player.hasPreviousMediaItem());
    final int size = whole.queueIds().length;
    if (size > MAX_PLAYLIST) {
      assertTrue(after, windowed.player.getMediaItemCount() <= 2 * REACH + 1);
      final int near = (REACH + 1) / 2;
      assertEquals(after, whole.upNext(near), windowed.upNext(near));
      assertEquals(after, whole.playedBefore(near), windowed.playedBefore(near));
    } else {
      assertEquals(after, size, windowed.player.getMediaItemCount());
      assertEquals(after, whole.upNext(size), windowed.upNext(size));
      assertEquals(after, whole.playedBefore(size), windowed.playedBefore(size));
    }
  }

  @Test
  public void aWindowedQueueDoesWhatAWholeOneDoes() {
    for (int seed = 0; seed < 40; seed++) {
      steps.clear();
      steps.add("seed " + seed);
      twoRigs(seed);
      final Random random = new Random(seed);
      for (int i = 0; i < 60; i++) {
        randomStep(random);
      }
      tearDown();
      rigs.clear();
    }
  }

  private void randomStep(Random random) {
    final int size = whole.queueIds().length;
    final int a = random.nextInt(size + 1);
    final int b = random.nextInt(size + 1);
    final int few = 1 + random.nextInt(3);
    switch (random.nextInt(size == 0 ? 3 : 27)) {
      case 0:
        final long[] list = songs(random, 1 + random.nextInt(30));
        final int start = random.nextInt(list.length + 1) - 1;
        final long position = 1000L * random.nextInt(8);
        both("open " + list.length + " at " + start, r -> r.queue.open(list, start, position));
        break;
      case 1:
      case 2:
        final long[] added = songs(random, 1 + random.nextInt(9));
        final boolean next = random.nextBoolean();
        both("add " + Arrays.toString(added) + " " + next, r -> r.queue.add(added, next));
        break;
      case 3:
        both("reopen at " + (a - 1), r -> r.queue.open(r.queueIds(), a - 1, 2_000));
        break;
      case 4:
      case 5:
        both("move " + a + " to " + b, r -> r.queue.move(a, b));
        break;
      case 6:
        both("move current to " + b, r -> r.queue.move(r.queueIndex(), b));
        break;
      case 7:
        final long[] gone = songs(random, few);
        both("remove " + Arrays.toString(gone), r -> r.queue.remove(gone));
        break;
      case 8:
        both("remove from " + a, r -> r.queue.removeRange(a, a + few));
        break;
      case 9:
        both(
            "remove current and " + few,
            r -> r.queue.removeRange(r.queueIndex(), r.queueIndex() + few));
        break;
      case 10:
        if (few == 1) {
          both("remove the others", r -> r.queue.removeAllButCurrent());
        }
        break;
      case 11:
      case 12:
        both("seek to " + a, r -> r.queue.seekTo(a));
        break;
      case 13:
        both("next", r -> r.queue.next());
        break;
      case 14:
        both("previous", r -> r.queue.previous());
        break;
      case 15:
        both("controller's next", r -> r.player.seekToNext());
        break;
      case 16:
        both("controller's previous", r -> r.player.seekToPrevious());
        break;
      case 17:
        both("controller's up next " + few, r -> r.controllerPlaysUpNext((few + 1) / 2));
        break;
      case 18:
        final int mode = List.of(NONE, ALL, ONE).get(few - 1);
        both("repeat " + mode, r -> r.queue.setRepeatMode(mode));
        break;
      case 19:
        both("controller's repeat", r -> r.player.setRepeatMode(Player.REPEAT_MODE_ALL));
        break;
      case 20:
        final boolean on = random.nextInt(3) > 0;
        both("shuffle " + on, r -> r.queue.setShuffle(on));
        break;
      case 21:
        if (few == 1) {
          both("controller's shuffle off", r -> r.player.setShuffleModeEnabled(false));
        }
        break;
      case 22:
        both("seek in the song", r -> r.player.seekTo(5_000));
        break;
      case 23:
        both("restart if ended", r -> r.queue.restartIfEnded());
        break;
      case 24:
        both("stop", r -> r.player.stop());
        both(
            "skip the failed song",
            r -> {
              r.queue.next();
              r.player.prepare();
            });
        break;
      default:
        both("play through", Rig::playSongThrough);
    }
  }

  /** From 25 songs, so queues of up to 30 have some twice. */
  private static long[] songs(Random random, int count) {
    return random.longs(count, 1, 26).toArray();
  }

  @Test
  public void everySongPlaysInTheSameOrderThroughTheWholeQueueAndAround() {
    for (int mode : new int[] {NONE, ALL}) {
      for (boolean shuffle : new boolean[] {false, true}) {
        steps.clear();
        twoRigs(7);
        both("repeat " + mode, r -> r.queue.setRepeatMode(mode));
        both("shuffle " + shuffle, r -> r.queue.setShuffle(shuffle));
        both("open", r -> r.queue.open(LongStream.range(0, 20).toArray(), 4, 0));
        for (int i = 0; i < 25; i++) {
          both("play through", Rig::playSongThrough);
        }
        for (int i = 0; i < 25; i++) {
          both("previous", r -> r.queue.previous());
        }
        final Set<String> played = new HashSet<>(windowed.events);
        if (mode == ALL || shuffle) {
          assertEquals("the queue and every song", 21, played.size());
        }
        assertTrue(windowed.longestPlaylist <= 2 * REACH + 1);
        tearDown();
        rigs.clear();
      }
    }
  }

  /** The next copy of the song is beyond the window, and still counts as a song that starts. */
  @Test
  public void goingToAnotherCopyOfTheSongStartsItAgain() {
    twoRigs(1);
    final long[] ids = LongStream.range(0, 20).map(i -> i % 10).toArray();
    both("open", r -> r.queue.open(ids, 5, 4_000));
    both("remove up to the next copy", r -> r.queue.removeRange(5, 14));
    assertEquals("song 5 at 5", windowed.events.get(windowed.events.size() - 1));
    both("open", r -> r.queue.open(ids, 5, 4_000));
    both("seek to the next copy", r -> r.queue.seekTo(15));
    assertEquals("song 5 at 15", windowed.events.get(windowed.events.size() - 1));
  }

  @Test
  public void songsThatFailAreSkippedAlike() throws Exception {
    final Application app = ApplicationProvider.getApplicationContext();
    whole = newRig(Integer.MAX_VALUE, REACH, 1, new DefaultMediaSourceFactory(app));
    windowed = newRig(MAX_PLAYLIST, REACH, 1, new DefaultMediaSourceFactory(app));
    both("repeat all", r -> r.queue.setRepeatMode(ALL));
    for (Rig rig : List.of(whole, windowed)) {
      rig.queue.open(LongStream.range(0, 12).toArray(), 6, 0);
      for (int i = 0; i < 14; i++) {
        TestPlayerRunHelper.runUntilError(rig.player);
        rig.queue.next();
        rig.player.prepare();
      }
      TestPlayerRunHelper.runUntilError(rig.player);
    }
    assertSame();
    assertEquals(8, windowed.queueIndex());
  }

  @Test
  public void aHugeQueueNeverPutsMoreThanTheWindowIntoExoPlayer() {
    final long[] ids = LongStream.range(0, 30_000).toArray();
    final int most = 2 * PlaybackQueue.WINDOW_REACH + 1;
    final Rig rig = hugeRig();
    final int[] lookedUp = {0};
    rig.queue.setMetadataLookup(
        songs -> {
          lookedUp[0] += songs.length;
          return Map.of();
        });
    rig.queue.setRepeatMode(ALL);
    rig.queue.open(ids, 29_000, 0);
    assertEquals(most, lookedUp[0]);

    for (int i = 0; i < 2_000; i++) {
      rig.queue.next();
      assertEquals((29_001 + i) % 30_000, rig.queue.snapshot().audioId());
      if (i % 50 == 0) {
        rig.settle();
      }
    }
    assertTrue("only the songs that enter it", lookedUp[0] <= most + 2_000);
    rig.playSongThrough();
    rig.settle();
    assertEquals(1_001, rig.queue.snapshot().audioId());
    rig.queue.setShuffle(true);
    for (int i = 0; i < 1_000; i++) {
      rig.queue.next();
      if (i % 50 == 0) {
        rig.settle();
      }
    }
    final Random random = new Random(3);
    for (int i = 0; i < 20; i++) {
      final int index = random.nextInt(30_000);
      rig.queue.seekTo(index);
      assertEquals(index, rig.queue.snapshot().audioId());
      rig.player.seekToPrevious();
      rig.settle();
    }
    rig.queue.setShuffle(false);
    rig.queue.setRepeatMode(NONE);
    rig.queue.seekTo(29_999);
    assertFalse(rig.player.hasNextMediaItem());
    rig.queue.next();
    assertEquals(29_999, rig.queue.snapshot().index());

    assertArrayEquals(ids, rig.queueIds());
    assertEquals(most, rig.longestPlaylist);
  }

  @Test
  public void aSongChangeInALongQueueIsNoQueueChange() {
    final Rig rig = hugeRig();
    rig.queue.open(LongStream.range(0, 10_000).toArray(), 0, 0);
    final int changes = rig.events.size();

    for (int i = 0; i < 1_000; i++) {
      rig.queue.next();
    }

    assertEquals("one event per song", changes + 1_000, rig.events.size());
    assertEquals(
        "the queue didn't change",
        1,
        rig.events.stream().filter(event -> event.startsWith("queue")).count());
  }

  @Test
  public void aQueueUpToTheLimitIsStillThePlaylist() {
    final Rig rig = hugeRig();

    rig.queue.open(LongStream.range(0, PlaybackQueue.MAX_PLAYLIST).toArray(), 5, 0);
    assertEquals(PlaybackQueue.MAX_PLAYLIST, rig.player.getMediaItemCount());
    rig.queue.add(new long[] {-7}, false);
    assertEquals(5 + 1 + PlaybackQueue.WINDOW_REACH, rig.player.getMediaItemCount());
    rig.queue.remove(new long[] {-7});
    assertEquals(PlaybackQueue.MAX_PLAYLIST, rig.player.getMediaItemCount());
  }

  private Rig hugeRig() {
    return newRig(
        PlaybackQueue.MAX_PLAYLIST, PlaybackQueue.WINDOW_REACH, 1, new FakeMediaSourceFactory());
  }

  /** The playing song goes on, without a gap, loading or a seek, as in a whole queue. */
  @Test
  public void changingThePlaylistDoesNotInterruptTheSong() throws Exception {
    twoRigs(1);
    final List<List<String>> heard = new ArrayList<>();
    for (Rig rig : List.of(whole, windowed)) {
      rig.queue.setRepeatMode(ALL);
      rig.queue.open(LongStream.range(0, 6).toArray(), 2, 0);
      TestPlayerRunHelper.play(rig.player).untilState(Player.STATE_READY);
      final List<String> interruptions = interruptionsOf(rig.player);

      rig.queue.add(LongStream.range(10, 30).toArray(), false);
      rig.queue.setShuffle(true);
      rig.queue.setShuffle(false);
      rig.queue.move(2, 20);
      rig.queue.setRepeatMode(NONE);
      rig.queue.add(LongStream.range(30, 40).toArray(), true);
      TestPlayerRunHelper.runUntilPendingCommandsAreFullyHandled(rig.player);
      assertEquals(List.of(), interruptions);
      for (int i = 0; i < 12; i++) {
        TestPlayerRunHelper.advance(rig.player)
            .untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
      }
      heard.add(List.copyOf(interruptions));
      rig.player.pause(); // or the song could end meanwhile
      final Object song = uidOf(rig.player, rig.player.getCurrentMediaItemIndex());
      rig.queue.removeRange(0, 15);
      rig.queue.removeAllButCurrent();
      TestPlayerRunHelper.runUntilPendingCommandsAreFullyHandled(rig.player);
      assertEquals(song, uidOf(rig.player, 0));
    }
    assertEquals(heard.get(0), heard.get(1));
  }

  /** ExoPlayer loads the next song ahead; it would start over if the song left and came back. */
  @Test
  public void theNextSongStaysInThePlaylistWhenTheWindowMoves() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    rig.queue.setRepeatMode(ALL);
    rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0);

    for (int i = 0; i < 40; i++) {
      final Object next = uidOf(rig.player, rig.player.getNextMediaItemIndex());
      rig.queue.next();
      rig.settle();
      assertEquals(next, uidOf(rig.player, rig.player.getCurrentMediaItemIndex()));
    }
  }

  /** What ExoPlayer calls a playlist entry; adding the same song again makes another one. */
  private static Object uidOf(ExoPlayer player, int index) {
    return player.getCurrentTimeline().getWindow(index, new Timeline.Window()).uid;
  }

  private static List<String> interruptionsOf(ExoPlayer player) {
    final List<String> interruptions = new ArrayList<>();
    player.addListener(
        new Player.Listener() {
          @Override
          public void onPlaybackStateChanged(int state) {
            interruptions.add("state " + state);
          }

          @Override
          public void onPositionDiscontinuity(
              Player.PositionInfo from, Player.PositionInfo to, int reason) {
            if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
              interruptions.add("discontinuity " + reason);
            }
          }
        });
    return interruptions;
  }

  @Test
  public void aSongKeepsItsTitleAndOnlyNewOnesAreLookedUp() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    final List<Long> lookedUp = new ArrayList<>();
    rig.queue.setMetadataLookup(
        ids -> {
          final Map<Long, MediaMetadata> found = new HashMap<>();
          for (long id : ids) {
            lookedUp.add(id);
            found.put(id, new MediaMetadata.Builder().setTitle("song " + id).build());
          }
          return found;
        });

    rig.queue.open(LongStream.range(0, 20).toArray(), 5, 0);
    assertEquals(List.of(2L, 3L, 4L, 5L, 6L, 7L, 8L), lookedUp);
    lookedUp.clear();
    rig.queue.add(new long[] {50}, true);
    rig.queue.next();

    assertEquals(List.of(50L), lookedUp);
    for (int i = 0; i < rig.player.getMediaItemCount(); i++) {
      assertEquals(
          "song " + rig.player.getMediaItemAt(i).mediaId,
          String.valueOf(rig.player.getMediaItemAt(i).mediaMetadata.title));
    }
  }

  @Test
  public void aFileMediaStoreDoesNotKnowComesBackIntoTheWindow() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    final Uri file = Uri.parse("file:///storage/emulated/0/Download/a.mp3");
    rig.queue.openUri(file);
    rig.queue.add(LongStream.range(1, 20).toArray(), false);

    rig.queue.seekTo(15);
    rig.queue.seekTo(0);

    assertEquals(file, rig.player.getCurrentMediaItem().localConfiguration.uri);
    rig.queue.openUri(file);
    assertEquals(1, rig.queue.snapshot().size());
    assertEquals(1, rig.player.getMediaItemCount());
  }

  @Test
  public void aControllersShufflePlaysEveryOtherSongAfterTheCurrentOne() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    rig.queue.open(LongStream.range(0, 20).toArray(), 9, 0);

    rig.player.setShuffleModeEnabled(true);
    rig.settle();

    assertTrue(rig.player.getShuffleModeEnabled());
    assertEquals(9, rig.queueIndex());
    final Set<Long> played = new HashSet<>();
    final List<Long> order = new ArrayList<>();
    while (rig.player.hasNextMediaItem()) {
      rig.player.seekToNext();
      rig.settle();
      played.add(rig.queue.snapshot().audioId());
      order.add(rig.queue.snapshot().audioId());
    }
    assertEquals(19, played.size());
    assertEquals(19, order.size());
    assertFalse("shuffled", order.equals(order.stream().sorted().toList()));

    rig.queue.removeRange(0, 14);
    rig.queue.setShuffle(false);
    rig.player.setShuffleModeEnabled(true);
    assertEquals(
        "ExoPlayer shuffles the short queue again",
        5,
        rig.upNext(9).size() + rig.playedBefore(9).size() + 1);
  }

  @Test
  public void whatAControllerDoesToThePlaylistHappensToTheQueue() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0); // the playlist is 7 to 13
    rig.events.clear();

    rig.player.removeMediaItem(4);
    rig.settle();
    assertEquals(19, rig.queue.snapshot().size());
    assertEquals(List.of(12L, 13L, 14L), rig.upNext(9));
    rig.player.moveMediaItem(3, 0);
    rig.settle();
    assertArrayEquals(
        new long[] {0, 1, 2, 3, 4, 5, 6, 10, 7, 8, 9, 12, 13, 14, 15, 16, 17, 18, 19},
        rig.queueIds());
    assertEquals(7, rig.queueIndex());
    assertEquals(List.of(6L, 5L, 4L), rig.playedBefore(9));
    assertEquals("one change each, same song", 2, rig.events.size());
    rig.player.removeMediaItems(2, 4); // 6 and the current song
    rig.settle();
    assertEquals(7, rig.queue.snapshot().audioId());
    assertEquals(6, rig.queueIndex());
    assertEquals(List.of(5L, 4L, 3L), rig.playedBefore(9));

    rig.player.clearMediaItems();
    rig.settle();
    assertEquals(0, rig.queue.snapshot().size());
    assertEquals(-1, rig.queueIndex());
    assertNull(rig.player.getCurrentMediaItem());
    rig.queue.add(new long[] {1, 2}, false);
    assertEquals(2, rig.player.getMediaItemCount());
  }

  @Test
  public void aControllerRemovesSongsFromAShuffledRepeatingQueue() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    rig.queue.setRepeatMode(ALL);
    rig.queue.setShuffle(true);
    rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0); // first to play: wraps before it
    final List<Long> next = rig.upNext(3);
    final List<Long> before = rig.playedBefore(3);

    rig.player.removeMediaItems(0, 2);
    rig.settle();

    assertEquals(18, rig.queue.snapshot().size());
    assertEquals(10, rig.queue.snapshot().audioId());
    assertEquals(next, rig.upNext(3));
    assertEquals(before.get(0), rig.playedBefore(1).get(0));
    assertEquals(0, rig.queue.snapshot().count(new long[] {before.get(1), before.get(2)}));
    final Set<Long> played = new HashSet<>();
    for (int i = 0; i < 18; i++) {
      rig.queue.next();
      played.add(rig.queue.snapshot().audioId());
    }
    assertEquals(18, played.size());
    assertEquals(10, rig.queue.snapshot().audioId());
  }

  /** The MediaSession throws when its playlist and position stop matching. */
  @Test
  public void aMediaSessionFollowsThePlaylist() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    final MediaSession session =
        new MediaSession.Builder(ApplicationProvider.getApplicationContext(), rig.player)
            .setId("window")
            .build();
    try {
      rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0);
      rig.settle();
      final Random random = new Random(5);
      for (int i = 0; i < 200; i++) {
        switch (random.nextInt(6)) {
          case 0 -> rig.player.seekToPreviousMediaItem();
          case 1 -> rig.player.setShuffleModeEnabled(random.nextBoolean());
          case 2 -> rig.player.setRepeatMode(random.nextInt(3));
          case 3 -> rig.playSongThrough();
          case 4 -> rig.queue.move(random.nextInt(20), random.nextInt(20));
          default -> rig.player.seekToNextMediaItem();
        }
        rig.settle();
        assertEquals(
            "it plays what the queue says",
            PlaybackQueue.audioIdOf(rig.player.getCurrentMediaItem()),
            rig.queue.snapshot().audioId());
      }
    } finally {
      session.release();
    }
  }
}
