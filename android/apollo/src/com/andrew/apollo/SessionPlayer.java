/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.ForwardingPlayer;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.session.MediaSession;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import java.util.BitSet;
import java.util.List;

/**
 * The player controllers get through the MediaSession: Bluetooth, the lock screen, Android Auto,
 * Wear and other apps. While ExoPlayer's playlist is the whole queue it passes everything on to
 * ExoPlayer. When the playlist holds only a part of a longer queue (GitHub #1705), the commands
 * that depend on the rest go through {@link PlaybackQueue}, so the playlist is right again before
 * the next command.
 *
 * <p>A controller can send several commands at once, and their indices mean the playlist it saw
 * then. That is why this class remembers it until the controller can have seen the new one.
 *
 * <p>Songs can't be added to a long queue, which keeps only MediaStore audio ids, nor make a queue
 * long: that is refused, also by {@link #callback()}. Replacing the whole queue works. Player
 * thread only.
 */
final class SessionPlayer extends ForwardingPlayer {

  private final PlaybackQueue queue;

  /**
   * The queue positions of the songs in the playlist that controllers saw, while commands change
   * it; null when they see the current one.
   */
  @Nullable private int[] seen;

  private final MediaSession.Callback callback =
      new MediaSession.Callback() {
        @NonNull
        @Override
        public ListenableFuture<List<MediaItem>> onAddMediaItems(
            @NonNull MediaSession session,
            @NonNull MediaSession.ControllerInfo controller,
            @NonNull List<MediaItem> items) {
          // Also asked before a replacement, so only the player knows how long the queue gets.
          return seesWholeQueue() && queue.fitsPlaylist(items.size())
              ? MediaSession.Callback.super.onAddMediaItems(session, controller, items)
              : Futures.immediateFailedFuture(new UnsupportedOperationException());
        }

        @NonNull
        @Override
        public ListenableFuture<MediaSession.MediaItemsWithStartPosition> onSetMediaItems(
            @NonNull MediaSession session,
            @NonNull MediaSession.ControllerInfo controller,
            @NonNull List<MediaItem> items,
            int startIndex,
            long startPositionMs) {
          // As by default, but not through onAddMediaItems above: a long queue can be replaced.
          return Futures.transform(
              queue.fitsPlaylist(items.size())
                  ? MediaSession.Callback.super.onAddMediaItems(session, controller, items)
                  : Futures.immediateFailedFuture(new UnsupportedOperationException()),
              playable ->
                  new MediaSession.MediaItemsWithStartPosition(
                      playable, startIndex, startPositionMs),
              Runnable::run);
        }
      };

  SessionPlayer(ExoPlayer player, PlaybackQueue queue) {
    super(player);
    this.queue = queue;
    player.addListener(
        new Player.Listener() {
          @Override
          public void onEvents(@NonNull Player exoPlayer, @NonNull Player.Events events) {
            // Runs before the message with a controller's next commands.
            seen = null;
          }
        });
  }

  /** Refuses the songs that controllers can't add; for the session this player is for. */
  MediaSession.Callback callback() {
    return callback;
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
    if (seesWholeQueue()) {
      super.seekToDefaultPosition(mediaItemIndex);
    } else {
      seekTo(mediaItemIndex, C.TIME_UNSET);
    }
  }

  @Override
  public void seekTo(int mediaItemIndex, long positionMs) {
    if (seesWholeQueue()) {
      super.seekTo(mediaItemIndex, positionMs);
    } else if (mediaItemIndex < seen().length) {
      queue.seekTo(seen()[mediaItemIndex], positionMs);
    }
  }

  @Override
  public void removeMediaItem(int index) {
    removeMediaItems(index, index + 1);
  }

  @Override
  public void removeMediaItems(int fromIndex, int toIndex) {
    if (seesWholeQueue()) {
      super.removeMediaItems(fromIndex, toIndex);
      return;
    }
    final int[] before = seen();
    final int end = Math.min(toIndex, before.length);
    if (fromIndex >= end) {
      return;
    }
    final BitSet doomed = new BitSet();
    for (int i = fromIndex; i < end; i++) {
      doomed.set(before[i]);
    }
    queue.removeAsPlayer(doomed);
    final int[] left = new int[before.length - (end - fromIndex)];
    for (int i = 0; i < left.length; i++) {
      final int position = before[i < fromIndex ? i : i + end - fromIndex];
      left[i] = position - doomed.get(0, position).cardinality();
    }
    seen = left;
  }

  @Override
  public void clearMediaItems() {
    if (seesWholeQueue()) {
      super.clearMediaItems();
    } else {
      replaceQueue(super::clearMediaItems);
    }
  }

  @Override
  public void moveMediaItem(int currentIndex, int newIndex) {
    moveMediaItems(currentIndex, currentIndex + 1, newIndex);
  }

  @Override
  public void moveMediaItems(int fromIndex, int toIndex, int newIndex) {
    if (seesWholeQueue()) {
      super.moveMediaItems(fromIndex, toIndex, newIndex);
      return;
    }
    final int size = seen().length;
    final int count = Math.min(toIndex, size) - fromIndex;
    if (count <= 0) {
      return;
    }
    final int target = Math.min(newIndex, size - count);
    queue.run(
        () -> {
          // One by one, in the order that keeps the others of them where they are.
          for (int i = 0; i < count; i++) {
            final int k = target > fromIndex ? count - 1 - i : i;
            moveOne(fromIndex + k, target + k);
          }
        });
  }

  /** Moves the song seen at {@code from} next to the one at {@code to}, away from its old place. */
  private void moveOne(int from, int to) {
    if (from == to) {
      return;
    }
    final int[] after = seen();
    final int position = after[from];
    final int newPosition = queue.moveNextTo(position, after[to], from < to);
    if (from < to) {
      System.arraycopy(after, from + 1, after, from, to - from);
    } else {
      System.arraycopy(after, to, after, to + 1, from - to);
    }
    after[to] = position;
    for (int i = 0; i < after.length; i++) {
      after[i] = PlayOrder.positionAfterMove(after[i], position, newPosition);
    }
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem) {
    replaceQueue(() -> super.setMediaItem(mediaItem));
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem, long startPositionMs) {
    replaceQueue(() -> super.setMediaItem(mediaItem, startPositionMs));
  }

  @Override
  public void setMediaItem(@NonNull MediaItem mediaItem, boolean resetPosition) {
    replaceQueue(() -> super.setMediaItem(mediaItem, resetPosition));
  }

  @Override
  public void setMediaItems(@NonNull List<MediaItem> mediaItems) {
    replaceQueue(() -> super.setMediaItems(mediaItems));
  }

  @Override
  public void setMediaItems(@NonNull List<MediaItem> mediaItems, boolean resetPosition) {
    replaceQueue(() -> super.setMediaItems(mediaItems, resetPosition));
  }

  @Override
  public void setMediaItems(
      @NonNull List<MediaItem> mediaItems, int startIndex, long startPositionMs) {
    replaceQueue(() -> super.setMediaItems(mediaItems, startIndex, startPositionMs));
  }

  // Nothing happens when the queue would get too long.

  @Override
  public void addMediaItem(@NonNull MediaItem mediaItem) {
    if (canAdd(1)) {
      super.addMediaItem(mediaItem);
    }
  }

  @Override
  public void addMediaItem(int index, @NonNull MediaItem mediaItem) {
    if (canAdd(1)) {
      super.addMediaItem(index, mediaItem);
    }
  }

  @Override
  public void addMediaItems(@NonNull List<MediaItem> mediaItems) {
    if (canAdd(mediaItems.size())) {
      super.addMediaItems(mediaItems);
    }
  }

  @Override
  public void addMediaItems(int index, @NonNull List<MediaItem> mediaItems) {
    if (canAdd(mediaItems.size())) {
      super.addMediaItems(index, mediaItems);
    }
  }

  @Override
  public void replaceMediaItem(int index, @NonNull MediaItem mediaItem) {
    if (canReplace(index, index + 1, 1)) {
      super.replaceMediaItem(index, mediaItem);
    }
  }

  @Override
  public void replaceMediaItems(int fromIndex, int toIndex, @NonNull List<MediaItem> mediaItems) {
    if (canReplace(fromIndex, toIndex, mediaItems.size())) {
      super.replaceMediaItems(fromIndex, toIndex, mediaItems);
    }
  }

  private boolean canAdd(int count) {
    return canReplace(0, 0, count);
  }

  private boolean canReplace(int fromIndex, int toIndex, int count) {
    final int size = getMediaItemCount();
    final int replaced = Math.max(0, Math.min(toIndex, size) - fromIndex);
    return seesWholeQueue() && queue.fitsPlaylist(size - replaced + count);
  }

  private boolean seesWholeQueue() {
    return seen == null && !queue.isWindowed();
  }

  /** The queue positions of the songs controllers saw, to be kept up to date by each command. */
  private int[] seen() {
    if (seen == null) {
      seen = queue.playlistPositions();
    }
    return seen;
  }

  private void run(Runnable command) {
    if (seesWholeQueue()) {
      command.run();
    } else {
      seen(); // before the command changes the playlist
      queue.run(command);
    }
  }

  private void replaceQueue(Runnable command) {
    if (queue.isWindowed()) {
      queue.replaceAsPlayer(command);
    } else {
      command.run();
    }
    seen = null;
  }
}
