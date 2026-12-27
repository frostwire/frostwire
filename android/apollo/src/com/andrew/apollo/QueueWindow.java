/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.andrew.apollo;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.ShuffleOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A play queue too long to be ExoPlayer's playlist: a MediaItem takes about 3 KB, so tens of
 * thousands of them would fill a phone's heap (GitHub #1705). The whole queue is kept here as audio
 * ids, and ExoPlayer's playlist holds only the songs that play right before and after the current
 * one.
 *
 * <p>The playlist is in <em>playback</em> order, so with shuffle on it holds the next songs to
 * play, and ExoPlayer gets a shuffle order that changes nothing: controllers still see shuffle on.
 * With repeat-all the songs after the last one are the first ones again, so ExoPlayer never wraps
 * by itself; without it the playlist ends where the queue does.
 *
 * <p>The methods that change the queue leave ExoPlayer's playlist behind; {@link #sync()} then
 * brings it up to date without touching the current song. Player thread only, and {@code sync()}
 * never from a {@link Player.Listener} callback other than {@code onEvents}: the MediaSession gets
 * the events of a nested change with a playlist that no longer matches the player's position, and
 * throws.
 */
final class QueueWindow {

  private final ExoPlayer player;
  private final Function<long[], List<MediaItem>> newItems;
  private final Random random;
  private final int limit;
  private final int reach;

  /**
   * The queue: songs by their audio id, and those in {@link #files} by their number there. Never
   * changed in place, since snapshots share it.
   */
  private long[] ids;

  /** The queue as {@link #ids()} shows it, made from {@link #shownFrom}. */
  private long[] shown;

  /** The files at their queue positions, made with {@link #shown}; null without any. */
  @Nullable private MediaItem[] shownFiles;

  @Nullable private long[] shownFrom;

  /** The {@link PlayOrder} with shuffle on, else null: songs play in queue order. */
  @Nullable private int[] order;

  /** The place in playback order of the playlist's first song, and the playlist's length. */
  private int first;

  private int count;

  /** ExoPlayer's playlist is this window's, not what played before. */
  private boolean started;

  /** The queue changed, so the playlist may hold the wrong songs. */
  private boolean changed;

  /**
   * The songs whose MediaItems the window can't make again from an audio id: files MediaStore
   * doesn't know, and what another app sent with its own title or clipping. It keeps them, each
   * under a number no audio id has.
   */
  private final Map<Long, MediaItem> files = new HashMap<>();

  /** The number of each file in {@link #files}. */
  private final Map<MediaItem, Long> numbers = new HashMap<>();

  private long nextNumber = PlaybackQueue.CANNOT_REMAKE + 1;

  /**
   * Follow it with {@link #start} or {@link #takeOverPlaylist()}.
   *
   * @param ids the queue
   * @param order its order with shuffle on, else null
   * @param newItems makes the MediaItems of audio ids
   * @param limit up to how many songs ExoPlayer's playlist can hold the whole queue; at least
   *     {@code 2 * reach}
   * @param reach at most how many songs the playlist holds before the current one, and after it
   */
  QueueWindow(
      ExoPlayer player,
      long[] ids,
      @Nullable int[] order,
      Function<long[], List<MediaItem>> newItems,
      Random random,
      int limit,
      int reach) {
    this.player = player;
    this.ids = ids;
    this.order = order;
    this.newItems = newItems;
    this.random = random;
    this.limit = limit;
    this.reach = reach;
    player.setShuffleOrder(new ShuffleOrder.UnshuffledShuffleOrder(player.getMediaItemCount()));
  }

  /** The whole queue, as {@link PlaybackQueue#audioIdOf} has it. Not a copy: for reading only. */
  long[] ids() {
    show();
    return shown;
  }

  /**
   * The kept MediaItems at their queue positions, null where one is made from its audio id; null
   * when all are. Not a copy: for reading only.
   */
  @Nullable
  MediaItem[] items() {
    show();
    return shownFiles;
  }

  private void show() {
    if (shownFrom != ids) {
      shown = files.isEmpty() ? ids : Arrays.stream(ids).map(this::shownId).toArray();
      shownFiles =
          files.isEmpty()
              ? null
              : Arrays.stream(ids).mapToObj(files::get).toArray(MediaItem[]::new);
      shownFrom = ids;
    }
  }

  /** The order the songs play in with shuffle on, else null. Not a copy: for reading only. */
  @Nullable
  int[] order() {
    return order;
  }

  private long shownId(long id) {
    final MediaItem file = files.get(id);
    return file != null ? PlaybackQueue.audioIdOf(file) : id;
  }

  /** The kept MediaItem at queue position {@code index}, or null for one made from its audio id. */
  @Nullable
  MediaItem fileAt(int index) {
    return files.get(ids[index]);
  }

  int size() {
    return ids.length;
  }

  /** Makes {@code items} the queue; follow it with {@link #start}. */
  void hold(List<MediaItem> items) {
    ids = idsOf(items);
  }

  /** What stands for each of {@code items} in this queue. */
  private long[] idsOf(List<MediaItem> items) {
    final long[] result = new long[items.size()];
    for (int i = 0; i < result.length; i++) {
      final MediaItem item = items.get(i);
      result[i] = PlaybackQueue.remadeFrom(item);
      if (result[i] != PlaybackQueue.CANNOT_REMAKE) {
        continue;
      }
      Long number = numbers.get(item);
      if (number == null) {
        number = nextNumber++;
        numbers.put(item, number);
        files.put(number, item);
      }
      result[i] = number;
    }
    return result;
  }

  /** The current song's position in the queue, or -1 when the queue is empty. */
  int index() {
    return ids.length == 0 ? C.INDEX_UNSET : positionAt(currentPlace());
  }

  /** The queue position of the song that plays first. */
  int firstToPlay() {
    return positionAt(0);
  }

  /** The queue is what ExoPlayer's playlist holds, in queue order; its current song stays. */
  void takeOverPlaylist() {
    final List<MediaItem> playlist = new ArrayList<>();
    for (int i = 0; i < player.getMediaItemCount(); i++) {
      playlist.add(player.getMediaItemAt(i));
    }
    hold(playlist);
    started = true;
    currentIs(player.getCurrentMediaItemIndex());
  }

  /** Replaces the playlist with the songs around queue position {@code index}, current now. */
  void start(int index, long positionMs) {
    final int place = placeOf(index);
    final int after = songsAfter(place, reach);
    final int before = songsBefore(place, reach);
    final long[] songs = idsAt(place - before, before + 1 + after);
    player.setMediaItems(itemsOf(songs), before, positionMs);
    started = true;
    first = place - before;
    count = songs.length;
    changed = false;
  }

  /**
   * Makes the song at queue position {@code index} current.
   *
   * @return true if the playlist was replaced, so ExoPlayer doesn't report it as a seek
   */
  boolean seekTo(int index, long positionMs) {
    final int offset = offsetOf(placeOf(index));
    if (offset != C.INDEX_UNSET) {
      player.seekTo(offset, positionMs);
      return false;
    }
    start(index, positionMs);
    return true;
  }

  /** Plays the songs in a new random order that starts with the current one. */
  void shuffleFromCurrent() {
    final int index = index();
    order = PlayOrder.shuffledFrom(index, ids.length, random);
    currentIs(index);
  }

  /** Inserts {@code items} at {@code at}, to play after the current song with shuffle on. */
  void add(int at, List<MediaItem> items) {
    add(at, idsOf(items), false);
  }

  /** Inserts {@code added} at {@code at}; see {@link PlayOrder}. */
  void add(int at, long[] added, boolean next) {
    final int index = index();
    if (order != null) {
      order = PlayOrder.withAdded(order, index, at, added.length, next, random);
    }
    final long[] longer = Arrays.copyOf(ids, ids.length + added.length);
    System.arraycopy(added, 0, longer, at, added.length);
    System.arraycopy(ids, at, longer, at + added.length, ids.length - at);
    ids = longer;
    currentIs(index < at ? index : index + added.length);
  }

  /**
   * Moves a song. As in ExoPlayer's playlist, the shuffled order stays an order of queue positions,
   * so the moved song plays when the song that was at {@code to} would have.
   */
  void move(int from, int to) {
    int index = index();
    if (index == from) {
      index = to;
    } else if (from < index && index <= to) {
      index--;
    } else if (to <= index && index < from) {
      index++;
    }
    final long[] moved = ids.clone();
    if (from < to) {
      System.arraycopy(ids, from + 1, moved, from, to - from);
    } else {
      System.arraycopy(ids, to, moved, to + 1, from - to);
    }
    moved[to] = ids[from];
    ids = moved;
    currentIs(index);
  }

  /**
   * Removes the songs at the queue positions {@code doomed}, but not all songs. If the current one
   * goes, the first one after it that stays, in playback order, becomes current.
   *
   * @return true if that replaced the playlist, so ExoPlayer doesn't report it as a seek
   */
  boolean remove(BitSet doomed) {
    int place = currentPlace();
    while (doomed.get(positionAt(place))) {
      place++;
    }
    final int offset = offsetOf(place);
    final int index = positionAt(place);
    final int indexAfter = index - doomed.get(0, index).cardinality();
    final boolean replaced = offset == C.INDEX_UNSET;
    if (!replaced && offset != player.getCurrentMediaItemIndex()) {
      player.seekToDefaultPosition(offset);
    }
    drop(doomed);
    if (replaced) {
      start(indexAfter, C.TIME_UNSET);
    }
    currentIs(indexAfter);
    return replaced;
  }

  /** The queue positions of the songs in ExoPlayer's playlist. */
  int[] playlistPositions() {
    final int[] positions = new int[count];
    for (int i = 0; i < count; i++) {
      positions[i] = positionAt(first + i);
    }
    return positions;
  }

  /**
   * Brings ExoPlayer's playlist up to date after the queue, the current song, or the shuffle or
   * repeat mode changed. The current song keeps playing, and the one after it stays loaded unless
   * another song is next now.
   *
   * @return false if the queue got short enough to be ExoPlayer's playlist, and now is: this object
   *     is of no more use
   */
  boolean sync() {
    if (ids.length > 0 && player.getShuffleModeEnabled() != (order != null)) {
      if (order == null) {
        shuffleFromCurrent();
      } else {
        final int index = index();
        order = null;
        currentIs(index);
      }
    }
    if (ids.length <= limit) {
      becomePlaylist();
      return false;
    }
    final int place = currentPlace();
    final int before = player.getCurrentMediaItemIndex();
    final int after = count - 1 - before;
    // Half the reach left, so the playlist changes once in many songs, not with every one.
    final int enough = (reach + 1) / 2;
    if (changed
        || before < songsBefore(place, enough)
        || after < songsAfter(place, enough)
        || before > songsBefore(place, before)
        || after > songsAfter(place, after)) {
      final int newBefore = songsBefore(place, reach);
      final int newAfter = songsAfter(place, reach);
      surroundCurrent(idsAt(place - newBefore, newBefore), idsAt(place + 1, newAfter));
      first = place - newBefore;
      count = newBefore + 1 + newAfter;
      changed = false;
    }
    return true;
  }

  private void becomePlaylist() {
    final int size = ids.length;
    if (size > 0) {
      final int index = index();
      surroundCurrent(Arrays.copyOfRange(ids, 0, index), Arrays.copyOfRange(ids, index + 1, size));
    }
    player.setShuffleOrder(
        order != null
            ? new ShuffleOrder.DefaultShuffleOrder(order, random.nextLong())
            : new ShuffleOrder.DefaultShuffleOrder(size));
  }

  /**
   * Makes {@code before}, the current song and {@code after} the playlist. The songs next to the
   * current one that are right already stay, so ExoPlayer keeps what it loaded of them.
   */
  private void surroundCurrent(long[] before, long[] after) {
    final int current = player.getCurrentMediaItemIndex();
    final int size = player.getMediaItemCount();
    int keepAfter = 0;
    while (keepAfter < Math.min(after.length, size - current - 1)
        && idInPlaylist(current + 1 + keepAfter) == after[keepAfter]) {
      keepAfter++;
    }
    int keepBefore = 0;
    while (keepBefore < Math.min(before.length, current)
        && idInPlaylist(current - 1 - keepBefore) == before[before.length - 1 - keepBefore]) {
      keepBefore++;
    }
    final int newBefore = before.length - keepBefore;
    final int newAfter = after.length - keepAfter;
    final long[] missing = Arrays.copyOf(before, newBefore + newAfter);
    System.arraycopy(after, keepAfter, missing, newBefore, newAfter);
    final List<MediaItem> items = itemsOf(missing);
    // Removing first, so the playlist is never longer than it will be.
    if (current + 1 + keepAfter < size) {
      player.removeMediaItems(current + 1 + keepAfter, size);
    }
    if (current > keepBefore) {
      player.removeMediaItems(0, current - keepBefore);
    }
    if (newAfter > 0) {
      player.addMediaItems(items.subList(newBefore, items.size()));
    }
    if (newBefore > 0) {
      player.addMediaItems(0, items.subList(0, newBefore));
    }
  }

  /** The MediaItems of {@code songs}: those the playlist has now, and new ones for the others. */
  private List<MediaItem> itemsOf(long[] songs) {
    final Map<Long, MediaItem> items = new HashMap<>();
    // What played before isn't this queue's: another app's title may be in it.
    if (started && songs.length > 0) {
      for (int i = 0; i < player.getMediaItemCount(); i++) {
        items.put(idInPlaylist(i), player.getMediaItemAt(i));
      }
    }
    final long[] unknown =
        Arrays.stream(songs)
            .filter(id -> !items.containsKey(id) && !files.containsKey(id))
            .toArray();
    if (unknown.length > 0) {
      for (MediaItem item : newItems.apply(unknown)) {
        items.put(PlaybackQueue.remadeFrom(item), item);
      }
    }
    final List<MediaItem> result = new ArrayList<>(songs.length);
    for (long id : songs) {
      final MediaItem file = files.get(id);
      result.add(file != null ? file : items.get(id));
    }
    return result;
  }

  /** Forgets the songs at the queue positions {@code doomed}. */
  private void drop(BitSet doomed) {
    if (order != null) {
      order = PlayOrder.without(order, doomed);
    }
    final long[] left = new long[ids.length - doomed.cardinality()];
    int size = 0;
    for (int i = 0; i < ids.length; i++) {
      if (!doomed.get(i)) {
        left[size++] = ids[i];
      }
    }
    ids = left;
    if (!files.isEmpty()) {
      final Set<Long> kept = Arrays.stream(left).boxed().collect(Collectors.toSet());
      files.keySet().retainAll(kept);
      numbers.values().retainAll(kept);
    }
  }

  /** ExoPlayer's current song is now at queue position {@code index}; the rest may differ. */
  private void currentIs(int index) {
    first = placeOf(index) - player.getCurrentMediaItemIndex();
    count = player.getMediaItemCount();
    changed = true;
  }

  /**
   * Where ExoPlayer's playlist has the song at {@code place}, or -1. After a change to the queue
   * only the current song is known to be where it was, until {@link #sync()}.
   */
  private int offsetOf(int place) {
    final int offset = Math.floorMod(place - first, ids.length);
    final boolean known = changed ? offset == player.getCurrentMediaItemIndex() : offset < count;
    return known ? offset : C.INDEX_UNSET;
  }

  /** The current song's place in playback order. */
  private int currentPlace() {
    return Math.floorMod(first + player.getCurrentMediaItemIndex(), ids.length);
  }

  /** How many songs play after {@code place} before the queue ends, at most {@code most}. */
  private int songsAfter(int place, int most) {
    return Math.min(most, repeats() ? ids.length - 1 : ids.length - 1 - place);
  }

  /** How many songs play before {@code place}, at most {@code most}; never one that is after it. */
  private int songsBefore(int place, int most) {
    return Math.min(most, repeats() ? ids.length - 1 - songsAfter(place, reach) : place);
  }

  private boolean repeats() {
    return player.getRepeatMode() == Player.REPEAT_MODE_ALL;
  }

  /** The queue position of the song at {@code place} in playback order, which wraps. */
  private int positionAt(int place) {
    final int wrapped = Math.floorMod(place, ids.length);
    return order != null ? order[wrapped] : wrapped;
  }

  /** The place in playback order of the song at queue position {@code index}. */
  private int placeOf(int index) {
    return order != null ? PlayOrder.placeOf(index, order) : index;
  }

  private long idAt(int place) {
    return ids[positionAt(place)];
  }

  private long[] idsAt(int place, int length) {
    final long[] songs = new long[length];
    for (int i = 0; i < length; i++) {
      songs[i] = idAt(place + i);
    }
    return songs;
  }

  /** What stands for that song in {@link #ids}, or CANNOT_REMAKE: one that left the queue. */
  private long idInPlaylist(int index) {
    final MediaItem item = player.getMediaItemAt(index);
    final Long number = files.isEmpty() ? null : numbers.get(item);
    return number != null ? number : PlaybackQueue.remadeFrom(item);
  }
}
