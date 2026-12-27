/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import android.os.Handler;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.common.Timeline;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import com.google.common.util.concurrent.ListenableFuture;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

/**
 * The player controllers get through the MediaSession: Bluetooth, the lock screen, Android Auto,
 * Wear and other apps. While ExoPlayer's playlist is the whole queue it is ExoPlayer. When the
 * playlist holds only a part of a longer queue (GitHub #1705), next, previous, seeks and mode
 * changes go through {@link PlaybackQueue}, so the playlist is right again before the next command.
 *
 * <p>An edit that makes the queue too long goes through it as well, before ExoPlayer gets all those
 * songs. Controllers can't edit the playlist of a long queue: they see too little of the queue for
 * their positions to mean the same songs here. The commands are unavailable, and an edit that was
 * already on its way does nothing. So an app that adds songs in batches loses those it sends after
 * the queue got too long. Adding at the end would be safe, but Media3 has one command for all
 * edits: removing and moving would look available too, and do nothing (GitHub #1753). Player thread
 * only.
 */
final class SessionPlayer extends ForwardingPlayer {

  /** For the session this player is for. */
  static final MediaSession.Callback CALLBACK =
      new MediaSession.Callback() {
        @NonNull
        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
            @NonNull MediaSession session,
            @NonNull MediaSession.ControllerInfo controller,
            @NonNull List<MediaItem> items,
            int startIndex,
            long startPositionMs) {
          // A controller that keeps the position keeps the index too, which ExoPlayer can't take
          // when the new playlist is shorter.
          final boolean exists = startIndex < items.size();
          return MediaSession.Callback.super.onSetMediaItems(
              session,
              controller,
              items,
              exists ? startIndex : C.INDEX_UNSET,
              exists ? startPositionMs : C.TIME_UNSET);
        }
      };

  private final PlaybackQueue queue;
  private final Handler handler;

  /** The listeners, each with the one that ExoPlayer calls for it. */
  private final Map<Player.Listener, Player.Listener> listeners = new ConcurrentHashMap<>();

  /**
   * The queue positions of the playlist before the first of several commands sent at once: seeks
   * mean that playlist, though the commands before them changed it. Else null.
   */
  @Nullable private int[] seen;

  SessionPlayer(ExoPlayer player, PlaybackQueue queue) {
    super(player);
    this.queue = queue;
    handler = new Handler(player.getApplicationLooper());
  }

  @NonNull
  @Override
  public Player.Commands getAvailableCommands() {
    return withoutEdits(super.getAvailableCommands());
  }

  @Override
  public boolean isCommandAvailable(int command) {
    return getAvailableCommands().contains(command);
  }

  /** The queue got too long to be the playlist, or short enough again. */
  void availableCommandsChanged() {
    final Player.Commands commands = getAvailableCommands();
    listeners.keySet().forEach(listener -> listener.onAvailableCommandsChanged(commands));
  }

  private Player.Commands withoutEdits(Player.Commands commands) {
    return queue.isWindowed()
        ? commands
            .buildUpon()
            .removeAll(Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS)
            .build()
        : commands;
  }

  /**
   * A listener hears of the available commands without the edits, and of a song's duration, which
   * ExoPlayer learns once it opens the file, as a change of the metadata. As a timeline change it
   * would make the session send the whole queue to Bluetooth and the system at every song. The
   * session reads the timeline again for its own controllers, whatever it hears.
   *
   * <p>A proxy, since a class that passes on every callback would silently lose those that later
   * Media3 versions add. It knows the callbacks by type, whatever names R8 gives them.
   */
  @Override
  public void addListener(@NonNull Player.Listener listener) {
    super.addListener(listeners.computeIfAbsent(listener, this::filtered));
  }

  @Override
  public void removeListener(@NonNull Player.Listener listener) {
    final Player.Listener filtered = listeners.remove(listener);
    if (filtered != null) {
      super.removeListener(filtered);
    }
  }

  private Player.Listener filtered(Player.Listener listener) {
    return (Player.Listener)
        Proxy.newProxyInstance(
            Player.Listener.class.getClassLoader(),
            new Class<?>[] {Player.Listener.class},
            (proxy, method, args) -> {
              if (args != null
                  && args[0] instanceof Timeline
                  && args[1].equals(Player.TIMELINE_CHANGE_REASON_SOURCE_UPDATE)) {
                listener.onMediaMetadataChanged(getMediaMetadata());
                return null;
              }
              if (args != null && args[0] instanceof Player.Commands) {
                args[0] = withoutEdits((Player.Commands) args[0]);
              }
              try {
                return method.invoke(listener, args);
              } catch (InvocationTargetException e) {
                throw e.getCause();
              }
            });
  }

  @Override
  public void seekToNextMediaItem() {
    run(super::seekToNextMediaItem);
  }

  @Override
  public void seekToNext() {
    run(super::seekToNext);
  }

  @Override
  public void seekToPreviousMediaItem() {
    run(super::seekToPreviousMediaItem);
  }

  @Override
  public void seekToPrevious() {
    run(super::seekToPrevious);
  }

  @Override
  public void setRepeatMode(int repeatMode) {
    run(() -> super.setRepeatMode(repeatMode));
  }

  @Override
  public void setShuffleModeEnabled(boolean shuffleModeEnabled) {
    run(() -> super.setShuffleModeEnabled(shuffleModeEnabled));
  }

  @Override
  public void seekToDefaultPosition(int mediaItemIndex) {
    seekTo(mediaItemIndex, C.TIME_UNSET);
  }

  @Override
  public void seekTo(int mediaItemIndex, long positionMs) {
    if (!queue.isWindowed()) {
      super.seekTo(mediaItemIndex, positionMs);
      return;
    }
    // The command has only an index. If the playlist moved on after the controller last saw it,
    // that is another song, and nothing here can tell (GitHub #1753). seen() is right for commands
    // sent at once.
    final int[] playlist = seen();
    // Media3 makes -1 of some queue ids of legacy controllers; ExoPlayer ignores it too.
    if (mediaItemIndex >= 0 && mediaItemIndex < playlist.length) {
      queue.seekTo(playlist[mediaItemIndex], positionMs);
    }
  }

  private void run(Runnable command) {
    if (queue.isWindowed()) {
      seen(); // before the command changes the playlist
      queue.run(command);
    } else {
      command.run();
    }
  }

  private int[] seen() {
    if (seen == null) {
      seen = queue.playlistPositions();
      // Commands sent at once run in one message, so nothing of the app's comes before this.
      handler.postAtFrontOfQueue(() -> seen = null);
    }
    return seen;
  }

  private void edit(Runnable command) {
    if (!queue.isWindowed()) {
      command.run();
    }
  }

  /**
   * Replaces the songs {@code from} to {@code to}, exclusive.
   *
   * @param command does it when ExoPlayer's playlist can hold the result
   */
  private void replace(int from, int to, List<MediaItem> items, Runnable command) {
    edit(
        () -> {
          final int size = getMediaItemCount();
          final int end = Math.min(to, size);
          final int newSize = size - (end - from) + items.size();
          if (from < 0 || from > end || !queue.isTooLong(newSize)) {
            command.run();
            return;
          }
          queue.replaceItems(from, end, items);
          seeWholeQueue(newSize);
        });
  }

  private void replaceAll(List<MediaItem> items, int index, long positionMs, Runnable command) {
    edit(
        () -> {
          if (queue.isTooLong(items.size())) {
            queue.openItems(items, index, positionMs);
            seeWholeQueue(items.size());
          } else {
            command.run();
          }
        });
  }

  /** The controller sent all those songs, so a seek that came with them means one of them. */
  private void seeWholeQueue(int size) {
    seen(); // forgets it in time
    seen = IntStream.range(0, size).toArray();
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem) {
    edit(() -> super.setMediaItem(mediaItem));
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem, long startPositionMs) {
    edit(() -> super.setMediaItem(mediaItem, startPositionMs));
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem, boolean resetPosition) {
    edit(() -> super.setMediaItem(mediaItem, resetPosition));
  }

  @Override
  public void setMediaItems(@NonNull List<MediaItem> mediaItems) {
    replaceAll(mediaItems, -1, C.TIME_UNSET, () -> super.setMediaItems(mediaItems));
  }

  @Override
  public void setMediaItems(@NonNull List<MediaItem> mediaItems, boolean resetPosition) {
    replaceAll(
        mediaItems,
        resetPosition ? -1 : getCurrentMediaItemIndex(),
        resetPosition ? C.TIME_UNSET : getCurrentPosition(),
        () -> super.setMediaItems(mediaItems, resetPosition));
  }

  @Override
  public void setMediaItems(
      @NonNull List<MediaItem> mediaItems, int startIndex, long startPositionMs) {
    replaceAll(
        mediaItems,
        startIndex,
        startPositionMs,
        () -> super.setMediaItems(mediaItems, startIndex, startPositionMs));
  }

  @Override
  public void addMediaItem(@NonNull MediaItem mediaItem) {
    addMediaItems(List.of(mediaItem));
  }

  @Override
  public void addMediaItem(int index, @NonNull MediaItem mediaItem) {
    addMediaItems(index, List.of(mediaItem));
  }

  @Override
  public void addMediaItems(@NonNull List<MediaItem> mediaItems) {
    final int end = getMediaItemCount();
    replace(end, end, mediaItems, () -> super.addMediaItems(mediaItems));
  }

  @Override
  public void addMediaItems(int index, @NonNull List<MediaItem> mediaItems) {
    final int at = Math.min(index, getMediaItemCount());
    replace(at, at, mediaItems, () -> super.addMediaItems(index, mediaItems));
  }

  @Override
  public void moveMediaItem(int currentIndex, int newIndex) {
    edit(() -> super.moveMediaItem(currentIndex, newIndex));
  }

  @Override
  public void moveMediaItems(int fromIndex, int toIndex, int newIndex) {
    edit(() -> super.moveMediaItems(fromIndex, toIndex, newIndex));
  }

  @Override
  public void replaceMediaItem(int index, @NonNull MediaItem mediaItem) {
    edit(() -> super.replaceMediaItem(index, mediaItem));
  }

  @Override
  public void replaceMediaItems(int fromIndex, int toIndex, @NonNull List<MediaItem> mediaItems) {
    replace(
        fromIndex,
        toIndex,
        mediaItems,
        () -> super.replaceMediaItems(fromIndex, toIndex, mediaItems));
  }

  @Override
  public void removeMediaItem(int index) {
    edit(() -> super.removeMediaItem(index));
  }

  @Override
  public void removeMediaItems(int fromIndex, int toIndex) {
    edit(() -> super.removeMediaItems(fromIndex, toIndex));
  }

  @Override
  public void clearMediaItems() {
    edit(super::clearMediaItems);
  }
}
