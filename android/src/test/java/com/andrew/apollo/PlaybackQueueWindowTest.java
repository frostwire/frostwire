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
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.WrappingMediaSource;
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy;
import androidx.media3.session.MediaController;
import androidx.media3.session.MediaSession;
import androidx.media3.test.utils.FakeMediaSourceFactory;
import androidx.media3.test.utils.TestExoPlayerBuilder;
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper;
import androidx.test.core.app.ApplicationProvider;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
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
    final int maxPlaylist;
    final int reach;
    final ExoPlayer player;
    final PlaybackQueue queue;
    final List<String> events = new ArrayList<>();
    int longestPlaylist;
    private MediaSession session;
    private MediaController controller;

    Rig(int maxPlaylist, int reach, long seed, MediaSource.Factory media) {
      this.maxPlaylist = maxPlaylist;
      this.reach = reach;
      player =
          new TestExoPlayerBuilder(ApplicationProvider.getApplicationContext())
              .setMediaSourceFactory(media)
              .setUseLazyPreparation(true) // as the app's player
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
              // The MediaSession throws unless they match.
              assertEquals(timeline, player.getCurrentTimeline());
              assertTrue(
                  timeline.isEmpty()
                      || player.getCurrentMediaItemIndex() < timeline.getWindowCount());
            }
          });
    }

    /** A controller connected as another app's is; its commands take effect with settle(). */
    MediaController controller() {
      if (controller == null) {
        final Application app = ApplicationProvider.getApplicationContext();
        session = newSession(app, this);
        final ListenableFuture<MediaController> connecting =
            new MediaController.Builder(app, session.getToken()).buildAsync();
        while (!connecting.isDone()) {
          Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        controller = Futures.getUnchecked(connecting);
        settle();
      }
      return controller;
    }

    void release() {
      if (controller != null) {
        controller.release();
        session.release();
      }
      player.release();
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

    /** The song {@code offset} places after the current one, as the controller sees it now. */
    private int controllersIndex(int offset) {
      final int current = controller().getCurrentMediaItemIndex();
      final int index =
          offset == 0
              ? current
              : offset > 0
                  ? controller().getNextMediaItemIndex()
                  : controller().getPreviousMediaItemIndex();
      return index == C.INDEX_UNSET ? current : index;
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
    rigs.forEach(Rig::release);
    rigs.clear();
  }

  private static MediaSession newSession(Application app, Rig rig) {
    final SessionPlayer player = rig.queue.sessionPlayer();
    return new MediaSession.Builder(app, player)
        .setCallback(SessionPlayer.CALLBACK)
        .setId("rig " + System.nanoTime())
        .build();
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
    if (size > windowed.maxPlaylist) {
      assertTrue(after, windowed.player.getMediaItemCount() <= 2 * windowed.reach + 1);
      final int near = (windowed.reach + 1) / 2;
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

  /**
   * As in the app: a player that opened every song of its playlist at once would also handle
   * thousands of messages for each window, one thread switch each, and time out on a busy computer.
   */
  @Test
  public void onlyTheSongsAboutToPlayAreOpened() {
    final Set<String> opened = ConcurrentHashMap.newKeySet();
    final MediaSource.Factory media = new RecordingFactory(opened);
    final Rig rig = newRig(PlaybackQueue.MAX_PLAYLIST, PlaybackQueue.WINDOW_REACH, 1, media);

    rig.queue.open(LongStream.range(0, 30_000).toArray(), 15_000, 0);
    rig.settle();

    assertEquals(2 * PlaybackQueue.WINDOW_REACH + 1, rig.player.getMediaItemCount());
    assertTrue("opened " + opened, opened.contains("15000") && opened.size() <= 2);
  }

  /** Fake media that notes the media id of every song ExoPlayer opens. */
  private static final class RecordingFactory implements MediaSource.Factory {
    private final MediaSource.Factory fake = new FakeMediaSourceFactory();
    private final Set<String> opened;

    RecordingFactory(Set<String> opened) {
      this.opened = opened;
    }

    @Override
    public MediaSource.Factory setDrmSessionManagerProvider(DrmSessionManagerProvider provider) {
      return this;
    }

    @Override
    public MediaSource.Factory setLoadErrorHandlingPolicy(LoadErrorHandlingPolicy policy) {
      return this;
    }

    @Override
    public int[] getSupportedTypes() {
      return fake.getSupportedTypes();
    }

    @Override
    public MediaSource createMediaSource(MediaItem item) {
      return new WrappingMediaSource(fake.createMediaSource(item)) {
        @Override
        protected void prepareSourceInternal() {
          opened.add(item.mediaId);
          super.prepareSourceInternal();
        }
      };
    }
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

  private Rig longQueue(int size, int start) {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    rig.queue.open(LongStream.range(0, size).toArray(), start, 0);
    rig.settle();
    rig.controller();
    return rig;
  }

  private static MediaItem file(String name) {
    return new MediaItem.Builder().setMediaId(name).setUri("file:///music/" + name).build();
  }

  /** The controller shows the playlist the player has, at the song it plays. */
  private static void assertControllerAgrees(Rig rig) {
    rig.settle();
    final MediaController controller = rig.controller();
    assertEquals(rig.player.getMediaItemCount(), controller.getMediaItemCount());
    for (int i = 0; i < controller.getMediaItemCount(); i++) {
      assertEquals(rig.player.getMediaItemAt(i).mediaId, controller.getMediaItemAt(i).mediaId);
    }
    assertEquals(rig.player.getCurrentMediaItemIndex(), controller.getCurrentMediaItemIndex());
    assertEquals(
        rig.queue.snapshot().audioId(), PlaybackQueue.audioIdOf(rig.player.getCurrentMediaItem()));
  }

  private static final List<Consumer<Player>> EDITS =
      List.of(
          p -> p.addMediaItem(file("a.mp3")),
          p -> p.addMediaItem(0, file("a.mp3")),
          p -> p.addMediaItems(List.of(file("a.mp3"), file("b.mp3"))),
          p -> p.addMediaItems(2, List.of(file("a.mp3"), file("b.mp3"))),
          p -> p.replaceMediaItem(1, file("a.mp3")),
          p -> p.replaceMediaItems(0, 2, List.of(file("a.mp3"))),
          p -> p.moveMediaItem(0, 2),
          p -> p.moveMediaItems(0, 2, 3),
          p -> p.removeMediaItem(0),
          p -> p.removeMediaItems(1, 4),
          Player::clearMediaItems,
          p -> p.setMediaItem(file("a.mp3")),
          p -> p.setMediaItem(file("a.mp3"), 2_000),
          p -> p.setMediaItem(file("a.mp3"), false),
          p -> p.setMediaItems(List.of(file("a.mp3"), file("b.mp3"))),
          p -> p.setMediaItems(List.of(file("a.mp3"), file("b.mp3")), false),
          p -> p.setMediaItems(List.of(file("a.mp3"), file("b.mp3")), 1, 2_000));

  private static boolean canEdit(Player player) {
    final Player.Commands commands = player.getAvailableCommands();
    final boolean change = commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS);
    assertEquals(change, commands.contains(Player.COMMAND_SET_MEDIA_ITEM));
    assertEquals(change, player.isCommandAvailable(Player.COMMAND_CHANGE_MEDIA_ITEMS));
    assertEquals(change, player.isCommandAvailable(Player.COMMAND_SET_MEDIA_ITEM));
    return change;
  }

  @Test
  public void nobodyEditsALongQueueFromOutside() {
    final Rig rig = longQueue(20, 10);
    final long[] ids = rig.queueIds();
    for (Consumer<Player> edit : EDITS) {
      rig.events.clear();
      edit.accept(rig.controller());
      edit.accept(rig.queue.sessionPlayer()); // as if it had been on its way
      assertControllerAgrees(rig);

      assertArrayEquals(ids, rig.queueIds());
      assertEquals(10, rig.queueIndex());
      assertEquals(2 * REACH + 1, rig.player.getMediaItemCount());
      assertEquals(List.of(), rig.events);
    }
  }

  /** The controller sends the edits while the queue is short; they arrive when it is long. */
  @Test
  public void editsOnTheirWayWhenTheQueueGetsLongDoNothing() {
    for (Consumer<Player> edit : EDITS) {
      final Rig rig = longQueue(MAX_PLAYLIST, 4);
      final long[] ids = LongStream.range(0, MAX_PLAYLIST + 1).toArray();

      edit.accept(rig.controller());
      rig.queue.add(new long[] {MAX_PLAYLIST}, false);
      assertControllerAgrees(rig);

      assertArrayEquals(ids, rig.queueIds());
      assertEquals(4, rig.queueIndex());
      tearDown();
    }
  }

  @Test
  public void aRefusedEditDoesNotMisleadTheNextOne() {
    final Rig rig = longQueue(20, 10);
    final long[] ids = rig.queueIds();

    rig.controller().addMediaItem(0, file("a.mp3"));
    rig.controller().removeMediaItem(1);
    assertControllerAgrees(rig);

    assertArrayEquals(ids, rig.queueIds());
  }

  @Test
  public void editsAreAvailableOnlyWhileThePlaylistIsTheQueue() {
    final Rig rig = longQueue(MAX_PLAYLIST, 2);
    final SessionPlayer player = rig.queue.sessionPlayer();
    final List<Boolean> heard = new ArrayList<>();
    final Player.Listener listener =
        new Player.Listener() {
          @Override
          public void onAvailableCommandsChanged(Player.Commands commands) {
            assertEquals(player.getAvailableCommands(), commands);
            heard.add(commands.contains(Player.COMMAND_CHANGE_MEDIA_ITEMS));
          }
        };
    player.addListener(listener);
    assertTrue(canEdit(player));
    assertTrue(canEdit(rig.controller()));

    rig.queue.add(new long[] {100}, false);
    rig.settle();
    assertFalse(canEdit(player));
    assertFalse(canEdit(rig.controller()));
    assertEquals(List.of(false), heard);

    rig.queue.seekTo(0); // no previous song: ExoPlayer's own commands change
    rig.queue.seekTo(MAX_PLAYLIST);
    rig.settle();
    assertFalse(heard.contains(true));
    assertFalse(canEdit(rig.controller()));

    rig.queue.remove(new long[] {100});
    rig.settle();
    assertTrue(canEdit(player));
    assertTrue(canEdit(rig.controller()));
    assertTrue(heard.get(heard.size() - 1));

    rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0);
    rig.settle();
    assertFalse(canEdit(rig.controller()));
    assertFalse(heard.get(heard.size() - 1));
    rig.queue.open(new long[] {1, 2}, 0, 0);
    rig.settle();
    assertTrue(canEdit(rig.controller()));

    final int before = heard.size();
    player.removeListener(listener);
    rig.queue.open(LongStream.range(0, 20).toArray(), 10, 0);
    assertEquals(before, heard.size());
  }

  @Test
  public void aControllerEditsAShortQueue() {
    final int size = MAX_PLAYLIST - 2; // the edits add up to two songs
    for (Consumer<Player> edit : EDITS) {
      final Rig rig = longQueue(size, 1);
      final ExoPlayer plain = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory()).player;
      for (long id = 0; id < size; id++) {
        plain.addMediaItem(PlaybackQueue.mediaItemOf(id));
      }
      plain.seekTo(1, 0);

      edit.accept(rig.controller());
      edit.accept(plain);
      assertControllerAgrees(rig);

      assertEquals(plain.getMediaItemCount(), rig.queue.snapshot().size());
      for (int i = 0; i < plain.getMediaItemCount(); i++) {
        assertEquals(plain.getMediaItemAt(i).mediaId, rig.player.getMediaItemAt(i).mediaId);
      }
      assertTrue(canEdit(rig.controller()));
      tearDown();
    }
  }

  /** One song at a time; after that the queue is long, and a controller can't edit it. */
  @Test
  public void aQueueAControllerMakesLongIsWindowedAtOnce() {
    final Rig rig = longQueue(MAX_PLAYLIST, 2);
    rig.controller().addMediaItem(file("a.mp3"));
    assertControllerAgrees(rig);
    assertEquals(MAX_PLAYLIST + 1, rig.queue.snapshot().size());
    assertTrue(rig.player.getMediaItemCount() <= 2 * REACH + 1);
    assertFalse(canEdit(rig.controller()));

    rig.queue.remove(new long[] {0});
    assertControllerAgrees(rig);
    assertEquals(MAX_PLAYLIST, rig.player.getMediaItemCount());
    assertEquals("a.mp3", rig.player.getMediaItemAt(MAX_PLAYLIST - 1).mediaId);
    assertTrue(canEdit(rig.controller()));
  }

  @Test
  public void filesMediaStoreDoesNotKnowStayDifferentInALongQueue() {
    final Rig rig = longQueue(3, 0);
    rig.controller().setMediaItems(List.of(file("a.mp3"), file("b.mp3")));
    rig.settle();

    rig.queue.add(LongStream.range(0, 20).toArray(), false);
    rig.queue.seekTo(15);
    rig.settle();
    rig.queue.seekTo(1);
    rig.settle();

    assertEquals(22, rig.queue.snapshot().size());
    assertEquals("b.mp3", rig.player.getCurrentMediaItem().mediaId);
    assertEquals("a.mp3", rig.player.getMediaItemAt(0).mediaId);
    assertControllerAgrees(rig);
  }

  /** Another app's media ids can be numbers too, but not MediaStore's. */
  @Test
  public void aFileWithANumberAsItsMediaIdStaysThatFileInALongQueue() {
    final Rig rig = longQueue(3, 0);
    final MediaItem file = file("a.mp3").buildUpon().setMediaId("12345").build();
    rig.controller().setMediaItems(List.of(file, PlaybackQueue.mediaItemOf(7)));
    rig.settle();

    rig.queue.add(LongStream.range(0, 20).toArray(), false);
    rig.queue.seekTo(15);
    rig.settle();
    rig.queue.seekTo(0);
    rig.settle();

    assertEquals(22, rig.queue.snapshot().size());
    assertEquals(
        file.localConfiguration.uri, rig.player.getCurrentMediaItem().localConfiguration.uri);
    assertControllerAgrees(rig);
  }

  /** The queue the app opens has MediaStore's song 12345, not the file with that media id. */
  @Test
  public void openingAQueueNeverReusesAFileThatOnlySharesASongsNumber() {
    final MediaItem file = file("a.mp3").buildUpon().setMediaId("12345").build();
    final Uri song = PlaybackQueue.mediaItemOf(12345).localConfiguration.uri;
    final long[] ids = LongStream.range(12_340, 12_360).toArray();
    for (long[] opened : new long[][] {ids, {12345}}) {
      final Rig rig = longQueue(3, 0);
      rig.controller().setMediaItem(file);
      rig.settle();

      rig.queue.open(opened, opened.length == 1 ? 0 : 5, 0);
      rig.settle();

      assertEquals(12345, rig.queue.snapshot().audioId());
      assertEquals(song, rig.player.getCurrentMediaItem().localConfiguration.uri);
      tearDown();
    }
  }

  /** Files and MediaStore songs, as another app sends them; every third is a song. */
  private static List<MediaItem> mixed(int count) {
    final List<MediaItem> items = new ArrayList<>();
    for (int i = 0; i < count; i++) {
      items.add(i % 3 == 0 ? PlaybackQueue.mediaItemOf(1_000 + i) : file(i + ".mp3"));
    }
    return items;
  }

  /** Every way a controller can make the queue too long to be the playlist (GitHub #1705). */
  @Test
  public void aControllerCannotMakeThePlaylistTooLong() {
    final List<MediaItem> many = mixed(20);
    final Map<Consumer<Player>, Integer> edits = new LinkedHashMap<>(); // and the current song
    edits.put(p -> p.setMediaItems(many), 0);
    edits.put(p -> p.setMediaItems(many, false), 4);
    edits.put(p -> p.setMediaItems(many, 13, 2_000), 13);
    edits.put(p -> p.addMediaItems(many), 4);
    edits.put(p -> p.addMediaItems(2, many), 24);
    edits.put(p -> p.addMediaItems(5, many), 4);
    edits.put(p -> p.replaceMediaItems(0, 2, many), 22);
    edits.put(p -> p.replaceMediaItems(5, 8, many), 4);
    edits.put(p -> p.replaceMediaItems(4, 5, many), 4); // the current song too
    edits.put(p -> p.replaceMediaItems(2, 7, many), 2);
    edits.forEach(
        (edit, index) -> {
          final Rig rig = longQueue(MAX_PLAYLIST, 4);
          final ExoPlayer plain =
              newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory()).player;
          for (long id = 0; id < MAX_PLAYLIST; id++) {
            plain.addMediaItem(PlaybackQueue.mediaItemOf(id));
          }
          plain.seekTo(4, 0);

          edit.accept(rig.controller());
          edit.accept(plain);
          assertControllerAgrees(rig);

          assertTrue("up to " + rig.longestPlaylist, rig.longestPlaylist <= MAX_PLAYLIST);
          assertEquals(plain.getMediaItemCount(), rig.queue.snapshot().size());
          assertEquals((int) index, rig.queueIndex());
          assertEquals((int) index, plain.getCurrentMediaItemIndex());
          for (int i = 0; i < plain.getMediaItemCount(); i++) {
            rig.queue.seekTo(i);
            assertEquals(plain.getMediaItemAt(i), rig.player.getCurrentMediaItem());
          }
          tearDown();
        });
  }

  @Test
  public void aShuffledQueueAControllerMakesLongPlaysEverySongOnce() {
    final Rig rig = longQueue(MAX_PLAYLIST, 4);
    rig.queue.setShuffle(true);
    rig.settle();

    rig.controller().addMediaItems(0, mixed(20));
    rig.settle();

    assertEquals(24, rig.queueIndex());
    final Set<MediaItem> played = new HashSet<>();
    played.add(rig.player.getCurrentMediaItem());
    while (rig.player.hasPreviousMediaItem()) {
      rig.queue.sessionPlayer().seekToPreviousMediaItem();
    }
    played.add(rig.player.getCurrentMediaItem());
    while (rig.player.hasNextMediaItem()) {
      rig.queue.next();
      played.add(rig.player.getCurrentMediaItem());
    }
    assertEquals(MAX_PLAYLIST + 20, played.size());
    assertTrue(rig.longestPlaylist <= MAX_PLAYLIST);
  }

  /** What plays then is the song the queue says it is, and no song moved (GitHub #1705). */
  @Test
  public void aControllerReplacesTheCurrentSongOfAShuffledQueueWithMany() {
    for (int current = 0; current < MAX_PLAYLIST; current++) {
      final Rig rig = longQueue(MAX_PLAYLIST, current);
      rig.queue.setShuffle(true);
      rig.settle();
      final List<MediaItem> expected = new ArrayList<>(mixed(20));
      for (long id = 0; id < MAX_PLAYLIST; id++) {
        if (id != current) {
          expected.add((int) id + (id < current ? 0 : 19), PlaybackQueue.mediaItemOf(id));
        }
      }

      rig.controller().replaceMediaItems(current, current + 1, mixed(20));
      assertControllerAgrees(rig);

      assertEquals(expected.size(), rig.queue.snapshot().size());
      final int index = rig.queueIndex();
      assertEquals(expected.get(index), rig.player.getCurrentMediaItem());
      for (int i = 0; i < expected.size(); i++) {
        rig.queue.seekTo(i);
        assertEquals(expected.get(i), rig.player.getCurrentMediaItem());
      }
      tearDown();
    }
  }

  /** The seek is on its way with the new playlist, and means that one. */
  @Test
  public void aControllerSeeksInTheLongPlaylistItJustSent() {
    final Rig rig = longQueue(MAX_PLAYLIST, 4);

    rig.controller().setMediaItems(mixed(20));
    rig.controller().seekTo(16, 0);
    assertControllerAgrees(rig);

    assertTrue("only the songs around it", rig.longestPlaylist <= MAX_PLAYLIST);
    assertTrue(rig.queue.isWindowed());
    assertEquals(16, rig.queueIndex());
    assertEquals(mixed(20).get(16), rig.player.getCurrentMediaItem());
  }

  /** Another app's file, whose media id is the audio id of a MediaStore song. */
  private static MediaItem numberedFile(long number) {
    return file("a.mp3").buildUpon().setMediaId(Long.toString(number)).build();
  }

  @Test
  public void aRemovedFileDoesNotComeBackAsTheSongWithItsNumber() {
    final Rig rig = longQueue(3, 0);
    final List<MediaItem> items = new ArrayList<>(mixed(20));
    items.set(1, numberedFile(7));
    items.set(2, PlaybackQueue.mediaItemOf(7));
    rig.controller().setMediaItems(items);
    rig.settle();

    assertTrue(rig.queue.isWindowed());
    assertEquals("loaded with the current song", items.get(1), rig.player.getMediaItemAt(1));
    rig.queue.removeRange(1, 1);
    rig.settle();

    assertEquals(0, rig.queueIndex());
    assertEquals(PlaybackQueue.mediaItemOf(7), rig.player.getMediaItemAt(1));
    rig.queue.next();
    assertEquals(PlaybackQueue.mediaItemOf(7), rig.player.getCurrentMediaItem());
  }

  /** The saved queue has only audio ids, so the next start would play an unrelated song. */
  @Test
  public void aFileWithANumberAsItsMediaIdIsNotSavedAsTheSongWithThatNumber() {
    for (int added : new int[] {0, 20}) {
      final Rig rig = longQueue(3, 0);
      final MediaItem song = PlaybackQueue.mediaItemOf(2);
      rig.controller().setMediaItems(List.of(song, numberedFile(12_345), song), 1, 0);
      rig.settle();
      rig.queue.add(LongStream.range(0, added).toArray(), false);
      rig.settle();

      assertEquals(added > 0, rig.queue.isWindowed());
      assertEquals(-1, rig.queue.snapshot().audioId());
      assertArrayEquals(new long[] {2, -1, 2}, Arrays.copyOf(rig.queueIds(), 3));
      assertEquals("", MusicPlaybackService.encodeQueue(rig.queueIds()));
      assertEquals("another song", 0, rig.queue.remove(new long[] {12_345}));
      tearDown();
    }
  }

  /** -1 is no song's id; every file has it. */
  @Test
  public void removingSongsByIdNeverRemovesOtherFiles() {
    for (int added : new int[] {0, 20}) {
      final Rig rig = longQueue(3, 0);
      rig.controller().setMediaItems(List.of(file("a.mp3"), numberedFile(7)));
      rig.settle();
      rig.queue.add(LongStream.range(0, added).toArray(), false);

      assertEquals(0, rig.queue.remove(new long[] {-1}));
      assertEquals(0, rig.queue.snapshot().count(new long[] {-1}));
      assertEquals(2 + added, rig.queue.snapshot().size());
      tearDown();
    }
  }

  @Test
  public void oneFileAfterAnotherIsASongAndAQueueChange() {
    final Rig rig = longQueue(3, 0);
    rig.controller().setMediaItem(file("a.mp3"));
    rig.settle();
    rig.events.clear();

    rig.controller().setMediaItem(file("b.mp3"));
    rig.settle();
    assertEquals(List.of("queue [-1]", "song -1 at 0"), rig.events);

    rig.events.clear();
    rig.controller().setMediaItem(file("b.mp3"));
    rig.settle();
    assertEquals("the same file again", List.of(), rig.events);
  }

  /** Its own title and clipping aren't MediaStore's, so they can't be made again. */
  @Test
  public void aSongKeepsWhatAControllerPutInItInALongQueue() {
    final MediaItem own =
        PlaybackQueue.mediaItemOf(7)
            .buildUpon()
            .setMediaMetadata(new MediaMetadata.Builder().setTitle("Live, 1999").build())
            .setClippingConfiguration(
                new MediaItem.ClippingConfiguration.Builder().setStartPositionMs(2_000).build())
            .build();
    for (int sent : new int[] {3, 20}) {
      final Rig rig = longQueue(3, 0);
      final List<MediaItem> items = new ArrayList<>(mixed(sent));
      items.set(1, own);
      items.set(2, PlaybackQueue.mediaItemOf(7));
      rig.controller().setMediaItems(items);
      rig.settle();
      if (sent < MAX_PLAYLIST) {
        rig.queue.add(LongStream.range(0, 20).toArray(), false); // the app's songs, 7 as well
      }
      rig.settle();
      assertTrue(rig.queue.isWindowed());

      rig.queue.seekTo(15);
      rig.settle();
      rig.queue.seekTo(1);
      rig.settle();

      final MediaItem playing = rig.player.getCurrentMediaItem();
      assertEquals("Live, 1999", playing.mediaMetadata.title.toString());
      assertEquals(own.clippingConfiguration, playing.clippingConfiguration);
      assertEquals("still MediaStore's", 7, rig.queue.snapshot().audioId());
      rig.queue.next();
      assertEquals(PlaybackQueue.mediaItemOf(7), rig.player.getCurrentMediaItem());
      tearDown();
    }
  }

  /**
   * Guards the memory limit, not an old bug: the window always made these songs again. Kept, the
   * MediaItems of a queue the app opened would stay in memory with it (#1705).
   */
  @Test
  public void theAppsOwnSongsAreMadeAgainNotKept() {
    final Rig rig = newRig(MAX_PLAYLIST, REACH, 1, new FakeMediaSourceFactory());
    final AtomicReference<String> title = new AtomicReference<>("old");
    rig.queue.setMetadataLookup(
        ids -> {
          final Map<Long, MediaMetadata> found = new HashMap<>();
          for (long id : ids) {
            found.put(id, new MediaMetadata.Builder().setTitle(title.get()).build());
          }
          return found;
        });
    rig.queue.open(LongStream.range(0, MAX_PLAYLIST).toArray(), 0, 0);
    rig.queue.add(LongStream.range(100, 120).toArray(), false);
    rig.settle();
    assertTrue(rig.queue.isWindowed());

    title.set("new");
    rig.queue.seekTo(20);
    rig.queue.seekTo(1);

    assertEquals("new", rig.player.getCurrentMediaItem().mediaMetadata.title.toString());
  }

  @Test
  public void aHugeAdditionToFilesMediaStoreDoesNotKnowStaysOutOfThePlaylist() {
    final Rig rig = hugeRig();
    final MediaItem numbered = file("c.mp3").buildUpon().setMediaId("12345").build();
    final List<MediaItem> files = List.of(file("a.mp3"), file("b.mp3"), numbered);
    rig.queue.sessionPlayer().setMediaItems(files);

    rig.queue.add(LongStream.range(0, 30_000).toArray(), false);
    rig.settle();

    assertEquals(30_003, rig.queue.snapshot().size());
    assertTrue("up to " + rig.longestPlaylist, rig.longestPlaylist <= PlaybackQueue.MAX_PLAYLIST);
    rig.queue.move(1, 20_000);
    rig.queue.removeRange(0, 0);
    rig.queue.seekTo(19_999);
    assertEquals(files.get(1), rig.player.getCurrentMediaItem());
    rig.queue.seekTo(0);
    assertEquals(numbered, rig.player.getCurrentMediaItem());
    rig.queue.seekTo(12_346);
    assertEquals(PlaybackQueue.mediaItemOf(12_345), rig.player.getCurrentMediaItem());
  }

  /** Media3 makes -1 of some queue ids that legacy controllers send. */
  @Test
  public void aSeekToANegativeIndexDoesNothing() {
    for (int size : new int[] {MAX_PLAYLIST, 20}) {
      final Rig rig = longQueue(size, 5);
      rig.events.clear();

      rig.queue.sessionPlayer().seekTo(C.INDEX_UNSET, 0);
      rig.queue.sessionPlayer().seekToDefaultPosition(C.INDEX_UNSET);
      assertControllerAgrees(rig);

      assertEquals(5, rig.queueIndex());
      assertEquals(List.of(), rig.events);
      tearDown();
    }
  }

  @Test
  public void aShorterReplacementThatKeepsThePositionStartsAtItsFirstSong() {
    final Rig rig = longQueue(MAX_PLAYLIST, 5);

    rig.controller().setMediaItem(file("a.mp3"), false);
    assertControllerAgrees(rig);

    assertEquals("a.mp3", rig.player.getCurrentMediaItem().mediaId);
    assertEquals(0, rig.queueIndex());
    assertEquals(Player.STATE_READY, rig.player.getPlaybackState());
  }

  @Test
  public void aModeChangeCountsForTheNextCommandAlready() {
    final Rig rig = longQueue(20, 19);
    rig.queue.setRepeatMode(ALL);
    rig.settle();
    rig.controller().setRepeatMode(Player.REPEAT_MODE_OFF);
    rig.controller().seekToNextMediaItem();
    rig.settle();
    assertEquals("the queue ends here", 19, rig.queueIndex());

    rig.queue.setShuffle(true);
    rig.queue.seekTo(5);
    rig.settle();
    rig.controller().setShuffleModeEnabled(false);
    rig.controller().seekToNextMediaItem();
    rig.settle();
    assertEquals(6, rig.queueIndex());
    rig.controller().setRepeatMode(Player.REPEAT_MODE_ALL);
    rig.controller().seekToNextMediaItem();
    assertControllerAgrees(rig);
    assertEquals(7, rig.queueIndex());
  }

  /** The playlist changes with the first command; the second one means what the controller saw. */
  @Test
  public void aSeekMeansTheSongTheControllerSaw() {
    final Rig rig = longQueue(20, 10); // it sees 7 to 13

    rig.controller().seekTo(6, 0); // 13
    rig.controller().seekTo(0, 0); // 7
    rig.settle();
    assertEquals(7, rig.queueIndex());

    rig.queue.setShuffle(true);
    rig.settle();
    final long second = rig.upNext(2).get(1);
    rig.controller().setShuffleModeEnabled(false);
    rig.controller().seekTo(rig.controller().getCurrentMediaItemIndex() + 2, 0);
    assertControllerAgrees(rig);
    assertEquals(second, rig.queue.snapshot().audioId());
  }

  /** The mode was set already, so ExoPlayer tells nobody; the app then changes the queue. */
  @Test
  public void aSeekMeansTheQueueAsItIsNow() {
    final Rig rig = longQueue(20, 10); // it sees 7 to 13
    rig.controller().setRepeatMode(Player.REPEAT_MODE_OFF);
    rig.settle();
    rig.queue.remove(new long[] {0});
    rig.settle();

    rig.controller().seekTo(0, 0);
    assertControllerAgrees(rig);
    assertEquals(7, rig.queue.snapshot().audioId());

    rig.queue.seekTo(18); // 19, the last song
    rig.settle();
    rig.controller().setRepeatMode(Player.REPEAT_MODE_OFF);
    rig.settle();
    rig.queue.remove(new long[] {1});
    rig.settle();
    rig.controller().seekTo(rig.controller().getMediaItemCount() - 1, 0);
    assertControllerAgrees(rig);
    assertEquals(19, rig.queue.snapshot().audioId());
  }

  /**
   * Commands of a controller, up to three before the session gets to any of them, on a whole and a
   * windowed queue.
   */
  @Test
  public void aControllerCannotTellAWindowedQueueFromAWholeOne() {
    for (int seed = 0; seed < 60; seed++) {
      steps.clear();
      steps.add("seed " + seed);
      final Random random = new Random(seed);
      whole = newRig(Integer.MAX_VALUE, 6, seed, new FakeMediaSourceFactory());
      windowed = newRig(16, 6, seed, new FakeMediaSourceFactory());
      final long[] ids = songs(random, 14 + random.nextInt(20));
      both("open", r -> r.queue.open(ids, ids.length / 2, 0));
      for (int i = 0; i < 25; i++) {
        controllerBatch(random);
        if (random.nextInt(4) == 0) {
          final long[] some = songs(random, 1 + random.nextInt(2));
          both("remove " + Arrays.toString(some), r -> r.queue.remove(some));
          final long[] more = songs(random, 1 + random.nextInt(4));
          both("add " + Arrays.toString(more), r -> r.queue.add(more, false));
        }
        if (random.nextInt(4) == 0) {
          final boolean shuffle = random.nextBoolean();
          both("shuffle " + shuffle, r -> r.queue.setShuffle(shuffle));
        }
        if (random.nextInt(4) == 0) {
          final int place = random.nextInt(whole.queueIds().length);
          both("seek to " + place, r -> r.queue.seekTo(place));
        }
      }
      tearDown();
    }
  }

  private void controllerBatch(Random random) {
    final List<Consumer<Rig>> batch = new ArrayList<>();
    final StringBuilder names = new StringBuilder("controller:");
    boolean seesOrder = true; // it can tell which song is next, as the session would
    for (int i = random.nextInt(3); i >= 0; i--) {
      final int offset = random.nextInt(3) - 1;
      final int command = random.nextInt(seesOrder ? 9 : 7);
      names.append(' ').append(command).append('/').append(offset);
      switch (command) {
        case 0 -> batch.add(r -> r.controller().seekToNextMediaItem());
        case 1 -> batch.add(r -> r.controller().seekToPreviousMediaItem());
        case 2 -> batch.add(r -> r.controller().seekToNext());
        case 3 -> batch.add(r -> r.controller().seekToPrevious());
        case 4, 5 -> {
          final int mode = random.nextInt(3);
          names.append(" mode ").append(mode);
          batch.add(r -> r.controller().setRepeatMode(mode));
          seesOrder = false;
        }
        case 6 -> {
          batch.add(r -> r.controller().setShuffleModeEnabled(false));
          seesOrder = false;
        }
        default -> batch.add(r -> r.controller().seekTo(r.controllersIndex(offset), 3_000));
      }
    }
    both(names.toString(), r -> batch.forEach(command -> command.accept(r)));
    assertControllerAgrees(windowed);
  }

  /** The MediaSession throws when its playlist and position stop matching. */
  @Test
  public void aMediaSessionFollowsThePlaylist() {
    final Rig rig = longQueue(20, 10);
    final MediaController controller = rig.controller();
    final Random random = new Random(5);
    for (int i = 0; i < 200; i++) {
      switch (random.nextInt(6)) {
        case 0 -> controller.seekToPreviousMediaItem();
        case 1 -> controller.setShuffleModeEnabled(random.nextBoolean());
        case 2 -> controller.setRepeatMode(random.nextInt(3));
        case 3 -> rig.playSongThrough();
        case 4 -> rig.queue.move(random.nextInt(20), random.nextInt(20));
        default -> controller.seekToNextMediaItem();
      }
      assertControllerAgrees(rig);
    }
  }
}
