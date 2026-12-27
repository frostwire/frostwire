/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import static com.andrew.apollo.FakeMediaStore.cursor;
import static com.andrew.apollo.FakeMediaStore.row;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import androidx.media3.common.C;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaController;
import androidx.media3.session.MediaSession;
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * The MediaSession sends the whole queue to Bluetooth and the system each time its player reports a
 * timeline change, which filled the memory of Android's Bluetooth process (GitHub #1705). A song
 * change is no reason to.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class MusicPlaybackServiceQueueSendsTest {

  private static final Pattern NUMBER = Pattern.compile("\\d+");

  private ApolloServiceFixture fixture;
  private MusicPlaybackService service;
  private ExoPlayer player;
  private MediaSession session;
  private final List<String> sends = new ArrayList<>();
  private final Player.Listener sendCounter =
      new Player.Listener() {
        @Override
        public void onTimelineChanged(Timeline timeline, int reason) {
          sends.add(reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED ? "list" : "source");
        }
      };

  @Before
  public void setUp() throws Exception {
    fixture = ApolloServiceFixture.start();
    FakeMediaStore.install();
    FakeMediaStore.onQuery = (uri, columns, where, args, order) -> library(uri, columns, where);
    FakeConfig.install();
    service = fixture.service;
    player = fixture.player;
    service.handleCommandIntent(new Intent());
    idle();
    // A session on the player with fake media, instead of the one the service made for files.
    service.getSessions().get(0).release();
    final Field field = MusicPlaybackService.class.getDeclaredField("mMediaSession");
    field.setAccessible(true);
    field.set(service, null);
    service.attachPlayer(player);
    session = service.onGetSession(null);
    session.getPlayer().addListener(sendCounter);
  }

  @After
  public void tearDown() throws Exception {
    session.release();
    fixture.stop();
    FakeConfig.uninstall();
  }

  /** Every song exists; ten of them make an album. */
  private static Cursor library(Uri uri, String[] columns, String where) {
    final Set<Long> ids = new LinkedHashSet<>();
    final Matcher numbers = NUMBER.matcher(where == null ? "" : where);
    while (numbers.find()) {
      ids.add(Long.parseLong(numbers.group()));
    }
    final List<Map<String, Object>> rows = new ArrayList<>();
    for (long id : ids) {
      rows.add(
          uri.getPath().contains("/albums")
              ? row("_id", id, "album", "LP " + id, "artist", "Band " + id)
              : row(
                  "_id",
                  id,
                  "title",
                  "Song " + id,
                  "artist",
                  "Singer " + id,
                  "album",
                  "LP " + (1 + id / 10),
                  "album_id",
                  1 + id / 10,
                  "artist_id",
                  id,
                  "_data",
                  "/storage/emulated/0/Music/" + id + ".mp3",
                  "duration",
                  10_000));
    }
    return cursor(columns, rows);
  }

  private static void idle() {
    shadowOf(Looper.getMainLooper()).idle();
  }

  private void settle() throws Exception {
    player.pause();
    idle();
    player.pause();
    TestPlayerRunHelper.runUntilPendingCommandsAreFullyHandled(player);
    if (player.getPlaybackState() == Player.STATE_BUFFERING) {
      TestPlayerRunHelper.advance(player).untilState(Player.STATE_READY);
    }
    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2)); // the service's coalescer
    TestPlayerRunHelper.runUntilPendingCommandsAreFullyHandled(player);
  }

  private Player open(int size, int start) throws Exception {
    service.open(LongStream.rangeClosed(1, size).toArray(), start);
    settle();
    sends.clear();
    return session.getPlayer();
  }

  private void assertMetadata(Player controlled, long id) {
    final MediaMetadata metadata = controlled.getMediaMetadata();
    assertEquals("Song " + id, metadata.title);
    assertEquals("Singer " + id, metadata.artist);
    assertEquals("LP " + (1 + id / 10), metadata.albumTitle);
    assertEquals("Band " + (1 + id / 10), metadata.albumArtist);
    assertEquals(
        Uri.parse("content://media/external/audio/albumart/" + (1 + id / 10)), metadata.artworkUri);
  }

  private void playSongThrough() throws Exception {
    player.seekTo(9_900); // fake songs are 10 s long
    player.play();
    TestPlayerRunHelper.advance(player)
        .untilPositionDiscontinuityWithReason(Player.DISCONTINUITY_REASON_AUTO_TRANSITION);
    settle();
  }

  @Test
  public void songsThatEndDoNotSendTheQueueAgain() throws Exception {
    assertNoSendsWhenSongsEnd(100);
  }

  @Test
  public void songsThatEndDoNotSendTheWindowOfALongQueueAgain() throws Exception {
    assertNoSendsWhenSongsEnd(3_000);
  }

  private void assertNoSendsWhenSongsEnd(int size) throws Exception {
    final Player controlled = open(size, 20);
    for (int i = 1; i <= 8; i++) {
      playSongThrough();
      assertEquals(20 + i, service.getQueuePosition());
      assertMetadata(controlled, 21 + i);
      assertTrue(controlled.getDuration() != C.TIME_UNSET);
    }
    assertEquals(List.of(), sends);
  }

  @Test
  public void goingToTheNextSongDoesNotSendTheQueueAgain() throws Exception {
    assertNoSendsWhenGoingToTheNextSong(100);
  }

  @Test
  public void goingToTheNextSongDoesNotSendTheWindowOfALongQueueAgain() throws Exception {
    assertNoSendsWhenGoingToTheNextSong(3_000);
  }

  private void assertNoSendsWhenGoingToTheNextSong(int size) throws Exception {
    final Player controlled = open(size, 20);
    for (int i = 1; i <= 8; i++) {
      controlled.seekToNextMediaItem();
      settle();
      assertMetadata(controlled, 21 + i);
      assertTrue(controlled.getDuration() != C.TIME_UNSET);
    }
    assertEquals(List.of(), sends);
  }

  /** GitHub #1753: Android's own title and cover replaced them when the song started. */
  @Test
  public void aSongAnotherAppQueuedKeepsItsTitleAndCoverAndGetsTheRest() throws Exception {
    final MediaMetadata theirs =
        new MediaMetadata.Builder()
            .setTitle("Live, 1999")
            .setArtworkData(new byte[] {1, 2, 3}, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build();
    session
        .getPlayer()
        .setMediaItem(
            PlaybackQueue.mediaItemOf(5).buildUpon().setTag(null).setMediaMetadata(theirs).build());
    session.getPlayer().prepare();
    settle();

    final MediaMetadata shown = session.getPlayer().getMediaMetadata();
    assertEquals("Singer 5", shown.artist);
    assertEquals("LP 1", shown.albumTitle);
    assertEquals("Live, 1999", shown.title);
    assertArrayEquals(theirs.artworkData, shown.artworkData);
    assertNull("Android's cover", shown.artworkUri);
  }

  @Test
  public void aSongAnotherAppQueuedWithoutATitleOrCoverGetsAndroids() throws Exception {
    session.getPlayer().setMediaItem(PlaybackQueue.mediaItemOf(5).buildUpon().setTag(null).build());
    session.getPlayer().prepare();
    settle();

    assertMetadata(session.getPlayer(), 5);
  }

  /** The queue isn't sent, but controllers must still learn that they can seek, and how far. */
  @Test
  public void controllersLearnTheDurationOfASongThatWasNotLoadedAhead() throws Exception {
    final ListenableFuture<MediaController> connecting =
        new MediaController.Builder(service, session.getToken()).buildAsync();
    while (!connecting.isDone()) {
      idle();
    }
    final MediaController controller = Futures.getUnchecked(connecting);
    final Player controlled = open(100, 20);
    final List<Long> durations = new ArrayList<>();
    controlled.addListener(
        new Player.Listener() {
          @Override
          public void onMediaMetadataChanged(MediaMetadata metadata) {
            durations.add(controlled.getDuration());
          }
        });

    service.setQueuePosition(70, service.getQueue()[70]);
    settle();

    assertEquals(List.of(), sends);
    assertMetadata(controlled, 71);
    // The session's metadata for the lock screen is read when it hears of a change.
    assertEquals(player.getDuration(), (long) durations.get(durations.size() - 1));
    assertEquals(player.getDuration(), controller.getDuration());
    assertTrue(controller.isCurrentMediaItemSeekable());
    assertTrue(controller.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM));
    assertMetadata(controller, 71);
    controller.release();
  }
}
