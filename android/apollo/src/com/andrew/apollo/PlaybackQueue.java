/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import android.net.Uri;
import android.provider.MediaStore;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ShuffleOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The play queue, kept as ExoPlayer's playlist: one MediaItem per song, whose media id is the
 * song's MediaStore audio id. ExoPlayer walks it, shuffles it and repeats it, so the app,
 * Bluetooth, the lock screen, Android Auto and Wear all see the same queue and move through it the
 * same way (GitHub #1452). The playlist holds exactly the queue, so it never grows while songs
 * play.
 *
 * <p>A queue of more than {@link #MAX_PLAYLIST} songs would take too much memory that way (GitHub
 * #1705). Then a {@link QueueWindow} keeps it, and the playlist holds only the songs around the
 * current one. That changes nothing for callers: every position here is a position in the whole
 * queue, never one in ExoPlayer's playlist.
 *
 * <p>Threading: only the player's application thread may call the methods that change the queue, as
 * for ExoPlayer itself. After every change that thread publishes an immutable {@link Snapshot},
 * which {@link #snapshot()} returns to any thread without locking: one writer, immutable reads.
 */
final class PlaybackQueue {

  /** Told on the player thread, once per change, after the snapshot shows it. */
  interface Listener {
    /** Songs were added, removed or moved. */
    void onQueueChanged();

    /** Another song started or became current, or the queue emptied ({@code audioId} -1). */
    void onSongChanged(long audioId);
  }

  /** What the queue holds, as of the last change. Immutable, so any thread may read it. */
  static final class Snapshot {
    static final Snapshot EMPTY = new Snapshot(new long[0], null, C.INDEX_UNSET, null);

    private final long[] ids;
    @Nullable private final MediaItem[] items;
    private final int index;
    @Nullable private final int[] order;

    private Snapshot(long[] ids, @Nullable MediaItem[] items, int index, @Nullable int[] order) {
      this.ids = ids;
      this.items = items;
      this.index = index;
      this.order = order;
    }

    /** The queue's audio ids, in queue order (a copy). */
    long[] ids() {
      return ids.clone();
    }

    int size() {
      return ids.length;
    }

    /** The current song's position in the queue, or -1 when the queue is empty. */
    int index() {
      return index;
    }

    /**
     * The queue positions in the order they play in with shuffle on, else null. Not a copy: for
     * reading only.
     */
    @Nullable
    int[] order() {
      return order;
    }

    /** The current song's audio id, or -1. */
    long audioId() {
      return index >= 0 && index < ids.length ? ids[index] : -1;
    }

    /** The audio id at {@code position}, or -1. */
    long idAt(int position) {
      return position >= 0 && position < ids.length ? ids[position] : -1;
    }

    /**
     * The MediaItem at {@code position}. Null when there is none, or when the queue is windowed and
     * the song's audio id is all that is kept.
     */
    @Nullable
    MediaItem itemAt(int position) {
      return items != null && position >= 0 && position < items.length ? items[position] : null;
    }

    /**
     * True if both hold the same songs in the same order. Files MediaStore doesn't know all have
     * the id -1, so their URIs tell them apart (GitHub #1753).
     */
    private boolean hasSongsOf(Snapshot other) {
      if (!Arrays.equals(ids, other.ids)) {
        return false;
      }
      for (int i = 0; i < ids.length; i++) {
        if (ids[i] == -1 && !Objects.equals(uriOf(itemAt(i)), uriOf(other.itemAt(i)))) {
          return false;
        }
      }
      return true;
    }

    /** How many queue entries are one of {@code wanted}. */
    int count(long[] wanted) {
      return marked(ids, wanted).cardinality();
    }

    /** How many entries {@code first..last}, clamped to the queue, cover. */
    int countRange(int first, int last) {
      return Math.max(0, Math.min(last, ids.length - 1) - Math.max(first, 0) + 1);
    }
  }

  /** The longest queue that is ExoPlayer's playlist, about 6 MB of MediaItems. */
  static final int MAX_PLAYLIST = 2000;

  /** How many songs before the current one, and after it, the playlist of a longer queue holds. */
  static final int WINDOW_REACH = 250;

  private final ExoPlayer player;
  private final Listener listener;
  private final Random random;
  private final int maxPlaylist;
  private final int windowReach;
  private final SessionPlayer sessionPlayer;
  private volatile Snapshot snapshot = Snapshot.EMPTY;

  private volatile Function<long[], Map<Long, MediaMetadata>> metadataLookup;

  // Player thread only.
  private long currentSongId = -1;

  /** Tells the songs without an audio id apart. */
  @Nullable private Uri currentUri;

  private int changing;
  private boolean songChangedWhileChanging;

  /** Keeps the queue while it is too long to be ExoPlayer's playlist; null when it isn't. */
  @Nullable private QueueWindow window;

  PlaybackQueue(ExoPlayer player, Listener listener) {
    this(player, listener, new Random(), MAX_PLAYLIST, WINDOW_REACH);
  }

  /**
   * For tests, which choose the shuffled orders and work with short queues.
   *
   * @param maxPlaylist instead of {@link #MAX_PLAYLIST}; at least {@code 2 * windowReach}
   * @param windowReach instead of {@link #WINDOW_REACH}; at least 1
   */
  PlaybackQueue(
      ExoPlayer player, Listener listener, Random random, int maxPlaylist, int windowReach) {
    this.player = player;
    this.listener = listener;
    this.random = random;
    this.maxPlaylist = maxPlaylist;
    this.windowReach = windowReach;
    player.addListener(
        new Player.Listener() {
          @Override
          public void onTimelineChanged(@NonNull Timeline timeline, int reason) {
            final Snapshot before = snapshot;
            publish();
            if (changing == 0 && !snapshot.hasSongsOf(before)) {
              listener.onQueueChanged();
            }
          }

          @Override
          public void onMediaItemTransition(@Nullable MediaItem mediaItem, int reason) {
            publish();
            final long id = audioIdOf(mediaItem);
            final Uri uri = uriOf(mediaItem);
            final boolean newSong =
                reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO
                    || reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK
                    || (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED
                        && (id != currentSongId || (id == -1 && !Objects.equals(uri, currentUri))));
            currentSongId = id;
            currentUri = uri;
            if (!newSong) {
              return;
            }
            if (changing > 0) {
              songChangedWhileChanging = true;
            } else {
              listener.onSongChanged(id);
            }
          }

          @Override
          public void onShuffleModeEnabledChanged(boolean shuffleModeEnabled) {
            if (changing == 0) {
              publish(); // a controller changed it
            }
          }

          @Override
          public void onEvents(@NonNull Player exoPlayer, @NonNull Player.Events events) {
            // The next song started. The callbacks above are too early to change the playlist; see
            // QueueWindow.
            if (window != null) {
              change(() -> null);
            }
          }
        });
    sessionPlayer = new SessionPlayer(player, this);
    publish();
    currentSongId = snapshot.audioId();
    currentUri = uriOf(player.getCurrentMediaItem());
  }

  @Nullable
  private static Uri uriOf(@Nullable MediaItem item) {
    return item != null && item.localConfiguration != null ? item.localConfiguration.uri : null;
  }

  /** The URI of the current song, or null. */
  @Nullable
  Uri currentUri() {
    return currentUri;
  }

  /**
   * The MediaItem at queue position {@code index}. Null when there is none, or when the queue is
   * windowed and the song's audio id is all that is kept.
   */
  @Nullable
  MediaItem itemAt(int index) {
    if (index < 0 || index >= size()) {
      return null;
    }
    return window != null ? window.fileAt(index) : player.getMediaItemAt(index);
  }

  /** The player for the MediaSession: controllers move through the whole queue with it. */
  SessionPlayer sessionPlayer() {
    return sessionPlayer;
  }

  /** True while ExoPlayer's playlist holds only a part of the queue. */
  boolean isWindowed() {
    return window != null;
  }

  /** The queue positions of the songs in ExoPlayer's playlist, while the queue is windowed. */
  int[] playlistPositions() {
    return window.playlistPositions();
  }

  /** Runs a command on ExoPlayer; then the playlist is right for the next one. */
  void run(Runnable command) {
    change(
        () -> {
          command.run();
          return null;
        });
  }

  /** The queue as of the last change; any thread. */
  Snapshot snapshot() {
    return snapshot;
  }

  /**
   * Makes {@code ids} the queue and {@code start} the current song, at {@code positionMs}; with a
   * negative {@code start}, the first song in playback order. When {@code ids} already is the
   * queue, only moves to {@code start}.
   */
  void open(long[] ids, int start, long positionMs) {
    change(
        () -> {
          if (ids.length == 0) {
            clear();
            return null;
          }
          final int index = Math.min(start, ids.length - 1);
          if (Arrays.equals(ids, snapshot.ids)) {
            goTo(index >= 0 ? index : firstInPlaybackOrder(), positionMs);
            if (player.getShuffleModeEnabled()) {
              shuffleFromCurrent();
            }
          } else {
            replaceQueue(ids, index, positionMs);
          }
          prepareIfIdle();
          return null;
        });
  }

  /**
   * Makes {@code ids} the queue again, shuffled in the {@code order} its {@link Snapshot} had, with
   * the song at {@code start} current at {@code positionMs}. Turns shuffle on.
   */
  void restoreShuffled(long[] ids, int start, long positionMs, int[] order) {
    change(
        () -> {
          player.setShuffleModeEnabled(true);
          replaceQueue(ids, start, positionMs, order);
          prepareIfIdle();
          return null;
        });
  }

  /** Makes a file MediaStore doesn't know the whole queue; its audio id is -1. */
  void openUri(Uri uri) {
    change(
        () -> {
          player.setMediaItem(MediaItem.fromUri(uri));
          forgetWindow();
          prepareIfIdle();
          return null;
        });
  }

  /**
   * Adds {@code ids} right after the current song ({@code next}) or at the end. With shuffle on,
   * songs added next play next, and songs added at the end play after the current one, in random
   * order.
   *
   * @return the queue position of the first song added, or -1
   */
  int add(long[] ids, boolean next) {
    return change(
        () -> {
          if (ids.length == 0) {
            return -1;
          }
          final int size = size();
          if (size == 0) {
            replaceQueue(ids, -1, C.TIME_UNSET);
            prepareIfIdle();
            return 0;
          }
          final int at = next ? currentIndex() + 1 : size;
          final int[] order =
              window == null && player.getShuffleModeEnabled() ? playlistOrder() : null;
          if (isTooLong(size + ids.length) && window == null) {
            windowPlaylist(order);
          }
          if (window != null) {
            window.add(at, ids, next);
          } else {
            player.addMediaItems(at, mediaItemsOf(ids));
            if (order != null) {
              setPlaylistOrder(
                  PlayOrder.withAdded(
                      order, player.getCurrentMediaItemIndex(), at, ids.length, next, random));
            }
          }
          prepareIfIdle();
          return at;
        });
  }

  /** Moves the song at {@code from} to {@code to}; both are clamped to the queue. */
  void move(int from, int to) {
    change(
        () -> {
          final int last = size() - 1;
          final int source = Math.max(0, Math.min(from, last));
          final int target = Math.max(0, Math.min(to, last));
          if (last > 0 && source != target) {
            if (window != null) {
              window.move(source, target);
            } else {
              player.moveMediaItem(source, target);
            }
          }
          return null;
        });
  }

  /**
   * Removes every entry of {@code ids} at once. If the current song is one of them, playback moves
   * straight to the first song after it that stays, in playback order.
   *
   * @return how many entries were removed
   */
  int remove(long[] ids) {
    return change(() -> removeMarked(marked(snapshot.ids, ids)));
  }

  /** Removes the entries {@code first..last}, clamped to the queue, as {@link #remove}. */
  int removeRange(int first, int last) {
    return change(
        () -> {
          final BitSet doomed = new BitSet();
          final int end = Math.min(last, size() - 1);
          if (end >= Math.max(first, 0)) {
            doomed.set(Math.max(first, 0), end + 1);
          }
          return removeMarked(doomed);
        });
  }

  /**
   * Removes every entry but the current song.
   *
   * @return how many entries were removed
   */
  int removeAllButCurrent() {
    return change(
        () -> {
          final int size = size();
          if (size == 0) {
            return 0;
          }
          final BitSet doomed = new BitSet();
          doomed.set(0, size);
          doomed.clear(currentIndex());
          return removeMarked(doomed);
        });
  }

  /** Makes the song at {@code index} current, from its start. */
  void seekTo(int index) {
    seekTo(index, C.TIME_UNSET);
  }

  /** Makes the song at {@code index} current, at {@code positionMs}. */
  void seekTo(int index, long positionMs) {
    change(
        () -> {
          if (index >= 0 && index < size()) {
            goTo(index, positionMs);
          }
          return null;
        });
  }

  /** Goes to the next song, as a controller's "next" does; nothing at the end without repeat. */
  void next() {
    change(
        () -> {
          player.seekToNext();
          return null;
        });
  }

  /**
   * Goes to the previous song, as a controller's "previous" does: the current song restarts when it
   * played past ExoPlayer's max-seek-to-previous position.
   */
  void previous() {
    change(
        () -> {
          player.seekToPrevious();
          return null;
        });
  }

  /** The first song again, when the queue ended: what playing a finished queue starts with. */
  void restartIfEnded() {
    if (player.getPlaybackState() == Player.STATE_ENDED && player.getMediaItemCount() > 0) {
      change(
          () -> {
            goTo(firstInPlaybackOrder(), C.TIME_UNSET);
            return null;
          });
    }
  }

  /** Turning shuffle on keeps the current song and plays every other song after it. */
  void setShuffle(boolean on) {
    if (on == player.getShuffleModeEnabled()) {
      return;
    }
    change(
        () -> {
          // A window follows the player's mode by itself, since controllers set it too.
          if (on && window == null) {
            shuffleFromCurrent();
          }
          player.setShuffleModeEnabled(on);
          return null;
        });
  }

  void setRepeatMode(int apolloRepeatMode) {
    change(
        () -> {
          player.setRepeatMode(toPlayerRepeatMode(apolloRepeatMode));
          return null;
        });
  }

  static int toPlayerRepeatMode(int apolloRepeatMode) {
    switch (apolloRepeatMode) {
      case MusicPlaybackService.REPEAT_CURRENT:
        return Player.REPEAT_MODE_ONE;
      case MusicPlaybackService.REPEAT_ALL:
        return Player.REPEAT_MODE_ALL;
      default:
        return Player.REPEAT_MODE_OFF;
    }
  }

  static int toApolloRepeatMode(int playerRepeatMode) {
    switch (playerRepeatMode) {
      case Player.REPEAT_MODE_ONE:
        return MusicPlaybackService.REPEAT_CURRENT;
      case Player.REPEAT_MODE_ALL:
        return MusicPlaybackService.REPEAT_ALL;
      default:
        return MusicPlaybackService.REPEAT_NONE;
    }
  }

  /** Marks the MediaItems made here; it doesn't leave the process, so no other app's has it. */
  private static final Object OWN = new Object();

  /** What {@link #remadeFrom} returns for an item that has to be kept. */
  static final long CANNOT_REMAKE = Long.MIN_VALUE;

  /** The MediaItem for a MediaStore song: its audio id as media id, its content URI. */
  static MediaItem mediaItemOf(long audioId) {
    return new MediaItem.Builder()
        .setMediaId(Long.toString(audioId))
        .setUri(uriOf(audioId))
        .setTag(OWN)
        .build();
  }

  private static Uri uriOf(long audioId) {
    return MusicPlaybackService.MultiPlayer.resolveUri(
        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI + "/" + audioId);
  }

  /**
   * The audio id a MediaItem stands for, or -1 when it isn't a MediaStore song: another app can
   * give a file a media id that is a number too.
   */
  static long audioIdOf(@Nullable MediaItem mediaItem) {
    if (mediaItem == null || mediaItem.localConfiguration == null) {
      return -1;
    }
    final long id;
    try {
      id = Long.parseLong(mediaItem.mediaId);
    } catch (NumberFormatException e) {
      return -1;
    }
    return isOwn(mediaItem) || mediaItem.localConfiguration.uri.equals(uriOf(id)) ? id : -1;
  }

  /**
   * The audio id that {@code item} can be made from again with nothing lost, or {@link
   * #CANNOT_REMAKE}: it is a file, or a song in which another app put its own title or clipping.
   */
  static long remadeFrom(MediaItem item) {
    if (isOwn(item)) {
      return Long.parseLong(item.mediaId);
    }
    final long id = audioIdOf(item);
    return id != -1 && item.equals(mediaItemOf(id).buildUpon().setTag(null).build())
        ? id
        : CANNOT_REMAKE;
  }

  private static boolean isOwn(MediaItem item) {
    return item.localConfiguration != null && item.localConfiguration.tag == OWN;
  }

  /** Runs one queue operation; listeners hear of it once, after it, from the published snapshot. */
  private <T> T change(Supplier<T> operation) {
    final Snapshot before = snapshot;
    final boolean wasWindowed = isWindowed();
    final T result;
    changing++;
    try {
      result = operation.get();
      if (window != null && !window.sync()) {
        window = null;
      }
    } finally {
      changing--;
    }
    publish();
    if (changing == 0) {
      if (wasWindowed != isWindowed()) {
        sessionPlayer.availableCommandsChanged();
      }
      if (!snapshot.hasSongsOf(before)) {
        listener.onQueueChanged();
      }
      if (songChangedWhileChanging) {
        songChangedWhileChanging = false;
        listener.onSongChanged(currentSongId);
      }
    }
    return result;
  }

  private void publish() {
    if (window != null) {
      // Halfway a change the playlist and the queue don't match; change() publishes after it.
      if (changing == 0) {
        snapshot = new Snapshot(window.ids(), window.items(), window.index(), window.order());
      }
      return;
    }
    final int size = player.getMediaItemCount();
    final long[] ids = new long[size];
    final MediaItem[] items = new MediaItem[size];
    for (int i = 0; i < size; i++) {
      items[i] = player.getMediaItemAt(i);
      ids[i] = audioIdOf(items[i]);
    }
    snapshot =
        new Snapshot(
            ids,
            items,
            size == 0 ? C.INDEX_UNSET : player.getCurrentMediaItemIndex(),
            player.getShuffleModeEnabled() ? playlistOrder() : null);
  }

  private int size() {
    return window != null ? window.size() : player.getMediaItemCount();
  }

  private int currentIndex() {
    return window != null ? window.index() : player.getCurrentMediaItemIndex();
  }

  /** Makes {@code ids} the queue; with a negative {@code index}, at the first song to play. */
  private void replaceQueue(long[] ids, int index, long positionMs) {
    final boolean shuffle = player.getShuffleModeEnabled();
    int start = index;
    long startMs = positionMs;
    if (index < 0) {
      start = shuffle ? random.nextInt(ids.length) : 0;
      startMs = C.TIME_UNSET;
    }
    replaceQueue(
        ids, start, startMs, shuffle ? PlayOrder.shuffledFrom(start, ids.length, random) : null);
  }

  /** Makes {@code ids} the queue; it plays in {@code order}, not null with shuffle on. */
  private void replaceQueue(long[] ids, int start, long startMs, @Nullable int[] order) {
    if (isTooLong(ids.length)) {
      window = newWindow(ids.clone(), order);
      window.start(start, startMs);
      return;
    }
    player.setMediaItems(mediaItemsOf(ids), start, startMs);
    forgetWindow();
    if (order != null && order.length > 1) {
      setPlaylistOrder(order);
    }
  }

  private void clear() {
    player.clearMediaItems();
    forgetWindow();
  }

  /** The playlist is the whole queue again, and ExoPlayer shuffles it. */
  private void forgetWindow() {
    if (window != null) {
      window = null;
      player.setShuffleOrder(new ShuffleOrder.DefaultShuffleOrder(player.getMediaItemCount()));
    }
  }

  /** ExoPlayer's playlist can't hold a queue of {@code size} songs. */
  boolean isTooLong(int size) {
    return size > maxPlaylist;
  }

  /** The queue is about to get too long for the playlist it is now. */
  private void windowPlaylist(@Nullable int[] order) {
    window = newWindow(snapshot.ids, order);
    window.takeOverPlaylist();
  }

  /**
   * Makes {@code items}, too many for ExoPlayer's playlist, the queue, for a controller; with a
   * negative {@code index}, at the first song to play. Doesn't prepare the player, as ExoPlayer.
   */
  void openItems(List<MediaItem> items, int index, long positionMs) {
    change(
        () -> {
          final int size = items.size();
          final boolean shuffle = player.getShuffleModeEnabled();
          int start = Math.min(index, size - 1);
          if (index < 0) {
            start = shuffle ? random.nextInt(size) : 0;
          }
          window =
              newWindow(new long[0], shuffle ? PlayOrder.shuffledFrom(start, size, random) : null);
          window.hold(items);
          window.start(start, index < 0 ? C.TIME_UNSET : positionMs);
          return null;
        });
  }

  /**
   * Replaces the songs {@code from} to {@code to}, exclusive, with {@code items}, for a controller,
   * when that makes the queue too long for ExoPlayer's playlist. Positions past the end are the
   * end.
   */
  void replaceItems(int from, int to, List<MediaItem> items) {
    final int size = size();
    if (size == 0) {
      openItems(items, -1, C.TIME_UNSET);
      return;
    }
    change(
        () -> {
          final int end = Math.min(to, size);
          windowPlaylist(player.getShuffleModeEnabled() ? playlistOrder() : null);
          window.add(end, items);
          removeRange(from, end - 1);
          return null;
        });
  }

  private QueueWindow newWindow(long[] ids, @Nullable int[] order) {
    return new QueueWindow(
        player, ids, order, this::mediaItemsOf, random, maxPlaylist, windowReach);
  }

  private void goTo(int index, long positionMs) {
    if (window == null) {
      player.seekTo(index, positionMs);
    } else if (window.seekTo(index, positionMs)) {
      songChangedWhileChanging = true;
    }
  }

  private int removeMarked(BitSet doomed) {
    final int removed = doomed.cardinality();
    if (removed == 0) {
      return 0;
    }
    if (removed >= size()) {
      clear();
      return removed;
    }
    if (window != null) {
      if (window.remove(doomed)) {
        songChangedWhileChanging = true;
      }
      return removed;
    }
    final int current = player.getCurrentMediaItemIndex();
    if (doomed.get(current)) {
      player.seekToDefaultPosition(nextSurvivor(current, doomed));
    }
    // Highest range first, so the ranges below keep their positions.
    int end = doomed.length() - 1;
    while (end >= 0) {
      final int start = doomed.previousClearBit(end) + 1;
      player.removeMediaItems(start, end + 1);
      end = doomed.previousSetBit(start - 1);
    }
    return removed;
  }

  /** The first song after {@code index} in playback order, wrapping, that isn't doomed. */
  private int nextSurvivor(int index, BitSet doomed) {
    final Timeline timeline = player.getCurrentTimeline();
    final boolean shuffle = player.getShuffleModeEnabled();
    int i = index;
    do {
      i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_ALL, shuffle);
    } while (doomed.get(i));
    return i;
  }

  private int firstInPlaybackOrder() {
    if (window != null) {
      return window.firstToPlay();
    }
    return player.getCurrentTimeline().getFirstWindowIndex(player.getShuffleModeEnabled());
  }

  private void prepareIfIdle() {
    if (player.getPlaybackState() == Player.STATE_IDLE && player.getMediaItemCount() > 0) {
      player.prepare();
    }
  }

  /** A new shuffle order that starts with the current song, so every other song plays after it. */
  private void shuffleFromCurrent() {
    if (window != null) {
      window.shuffleFromCurrent();
      return;
    }
    final int size = player.getMediaItemCount();
    if (size >= 2) {
      setPlaylistOrder(PlayOrder.shuffledFrom(player.getCurrentMediaItemIndex(), size, random));
    }
  }

  private void setPlaylistOrder(int[] order) {
    player.setShuffleOrder(new ShuffleOrder.DefaultShuffleOrder(order, random.nextLong()));
  }

  /** The order ExoPlayer plays its playlist in with shuffle on. */
  private int[] playlistOrder() {
    final Timeline timeline = player.getCurrentTimeline();
    final int[] order = new int[timeline.getWindowCount()];
    int size = 0;
    for (int i = timeline.getFirstWindowIndex(true);
        i != C.INDEX_UNSET;
        i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)) {
      order[size++] = i;
    }
    return order;
  }

  /**
   * Sets where queued songs get their title, artist, album and artwork, so controllers that show
   * the whole queue (Android Auto, Wear, car screens) can name every song, not only the one
   * playing. Called with the ids being queued, on the player thread; songs it leaves out are queued
   * without metadata.
   */
  void setMetadataLookup(Function<long[], Map<Long, MediaMetadata>> lookup) {
    metadataLookup = lookup;
  }

  private List<MediaItem> mediaItemsOf(long[] ids) {
    Map<Long, MediaMetadata> metadata = null;
    final Function<long[], Map<Long, MediaMetadata>> lookup = metadataLookup;
    if (lookup != null && ids.length > 0) {
      try {
        metadata = lookup.apply(ids);
      } catch (RuntimeException e) {
        // Queue the songs without metadata; the playing one gets it when it starts.
        metadata = null;
      }
    }
    final List<MediaItem> items = new ArrayList<>(ids.length);
    for (long id : ids) {
      final MediaItem item = mediaItemOf(id);
      final MediaMetadata songMetadata = metadata != null ? metadata.get(id) : null;
      items.add(
          songMetadata != null ? item.buildUpon().setMediaMetadata(songMetadata).build() : item);
    }
    return items;
  }

  /** The positions in {@code queue} holding one of {@code wanted}; -1 is no song's id. */
  private static BitSet marked(long[] queue, long[] wanted) {
    final BitSet positions = new BitSet();
    if (wanted == null || wanted.length == 0) {
      return positions;
    }
    final long[] sorted = wanted.clone();
    Arrays.sort(sorted);
    for (int i = 0; i < queue.length; i++) {
      if (queue[i] != -1 && Arrays.binarySearch(sorted, queue[i]) >= 0) {
        positions.set(i);
      }
    }
    return positions;
  }
}
