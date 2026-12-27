/*
 *     Created by Angel Leon (@gubatron), Alden Torres (aldenml)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.andrew.apollo.adapters;

import android.content.Context;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import com.andrew.apollo.model.Song;
import com.andrew.apollo.ui.MusicViewHolder;
import com.andrew.apollo.ui.fragments.QueueFragment;
import com.andrew.apollo.ui.fragments.SongFragment;
import com.andrew.apollo.utils.MusicUtils;
import com.frostwire.android.util.SystemUtils;
import com.frostwire.util.Ref;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * This {@link ArrayAdapter} is used to display all of the songs on a user's device for {@link
 * SongFragment}. It is also used to show the queue in {@link QueueFragment}, which can have tens of
 * thousands of songs: a row's text is made when the row is shown, never for all of them.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public class SongAdapter extends ApolloFragmentAdapter<Song> {

  /** Number of views (TextView) */
  private static final int VIEW_TYPE_COUNT = 1;

  private static final Long NO_ALBUM = -1L;

  private final Object mDataListLock = new Object();

  private final int itemsOffset;

  /** The album ids found so far, by song id, for the art of the rows shown. Main thread only. */
  final Map<Long, Long> mAlbumIds = new HashMap<>();

  /**
   * Creates an adapter for song rows with no header offset.
   *
   * @param context used for inflating rows and to get the image fetcher when it is an Activity
   * @param mLayoutId layout resource id of one row
   */
  public SongAdapter(Context context, int mLayoutId) {
    this(context, mLayoutId, 0);
  }

  /**
   * Creates an adapter for song rows that sit below {@code itemsOffset} extra rows (for example a
   * header) in the list view.
   *
   * @param context used for inflating rows and to get the image fetcher when it is an Activity
   * @param mLayoutId layout resource id of one row
   * @param itemsOffset number of non-song rows before the first song, returned by {@code
   *     getOffset()}
   */
  public SongAdapter(Context context, int mLayoutId, int itemsOffset) {
    super(context, mLayoutId, 0);
    this.itemsOffset = itemsOffset;
  }

  @NonNull
  @Override
  public View getView(final int position, View convertView, final ViewGroup parent) {
    convertView = prepareMusicViewHolder(mLayoutId, getContext(), convertView, parent);
    final MusicViewHolder musicViewHolder = (MusicViewHolder) convertView.getTag();
    final Song song = getItem(position);
    if (mImageFetcher == null) {
      Log.w("warning", "ArtistAdapter has null image fetcher");
    }
    if (musicViewHolder == null) {
      return convertView;
    }
    if (Ref.alive(musicViewHolder.mLineThree)) {
      musicViewHolder.mLineThree.get().setVisibility(View.GONE);
    }
    musicViewHolder.mShownItem = song;
    if (song == null) {
      return convertView;
    }
    loadAlbumImage(song, musicViewHolder);
    // Set each song name (line one)
    if (Ref.alive(musicViewHolder.mLineOne)) {
      musicViewHolder.mLineOne.get().setText(song.mSongName);
    }
    // Set the song duration (line one, right)
    if (Ref.alive(musicViewHolder.mLineOneRight)) {
      musicViewHolder
          .mLineOneRight
          .get()
          .setText(
              song.mSongId != -1 ? MusicUtils.makeTimeString(getContext(), song.mDuration) : "");
    }
    // Set the artist name (line two)
    if (Ref.alive(musicViewHolder.mLineTwo)) {
      musicViewHolder.mLineTwo.get().setText(song.mArtistName);
    }
    final int color =
        ContextCompat.getColor(
            getContext(),
            isPlaying(song, position)
                ? com.frostwire.android.R.color.app_text_highlight
                : com.frostwire.android.R.color.app_text_primary);
    musicViewHolder.mLineOne.get().setTextColor(color);
    musicViewHolder.mLineOneRight.get().setTextColor(color);
    musicViewHolder.mLineTwo.get().setTextColor(color);
    return convertView;
  }

  /** All files MediaStore doesn't have share the id -1; those are only in the queue. */
  private static boolean isPlaying(Song song, int position) {
    return MusicUtils.getCurrentAudioId() == song.mSongId
        && (song.mSongId != -1 || MusicUtils.getQueuePosition() == position);
  }

  /** Shows the song's album art; its album is looked up off the main thread the first time. */
  private void loadAlbumImage(Song song, MusicViewHolder holder) {
    if (mImageFetcher == null || !Ref.alive(holder.mImage)) {
      return;
    }
    final Long albumId = song.mSongId != -1 ? mAlbumIds.get(song.mSongId) : NO_ALBUM;
    mImageFetcher.loadAlbumImage(
        song.mArtistName, song.mSongName, albumId != null ? albumId : -1, holder.mImage.get());
    if (albumId != null) {
      return;
    }
    SystemUtils.postToHandler(
        SystemUtils.HandlerThreadName.MISC,
        () -> {
          final long found = MusicUtils.getAlbumIdForSong(getContext(), song.mSongId);
          if (found != -1) {
            SystemUtils.postToUIThread(
                () -> {
                  mAlbumIds.put(song.mSongId, found);
                  if (holder.mShownItem == song && Ref.alive(holder.mImage)) {
                    mImageFetcher.loadAlbumImage(
                        song.mArtistName, song.mSongName, found, holder.mImage.get());
                  }
                });
          }
        });
  }

  /** {@inheritDoc} */
  @Override
  public int getViewTypeCount() {
    return VIEW_TYPE_COUNT;
  }

  @Override
  public void unload() {
    super.unload();
    mAlbumIds.clear();
  }

  @Override
  public long getItemId(int position) {
    final Song song = getItem(position);
    if (song == null) {
      return -1;
    }
    return song.mSongId;
  }

  @Override
  public void insert(Song object, int index) {
    synchronized (mDataListLock) {
      // The lists can be shorter than the index (an empty adapter, a drop past the end): insert at
      // the end instead of throwing IndexOutOfBoundsException.
      final int at = Math.max(0, index);
      try {
        super.insert(object, at);
      } catch (IndexOutOfBoundsException shorterList) {
        super.add(object);
      }
      mDataList.add(Math.min(at, mDataList.size()), object);
    }
  }

  @Override
  public void remove(Song object) {
    synchronized (mDataListLock) {
      super.remove(object);
      mDataList.remove(object);
    }
  }

  /**
   * Removes the song at {@code position}, not another one equal to it.
   *
   * @param position 0-based index into the songs shown
   * @return the song, or null when there is none
   */
  public Song removeAt(int position) {
    synchronized (mDataListLock) {
      final Song song = getItem(position);
      if (song != null) {
        super.remove(song);
        mDataList.remove(position);
      }
      return song;
    }
  }

  /** Whether a song has a row; the library leaves out those without a duration. */
  protected boolean isShown(Song song) {
    return song.mDuration > 0;
  }

  /**
   * Replaces the model list with the songs of {@code data} that have a row (see {@link #isShown});
   * null entries are skipped. Unlike the base class, it does not copy the whole list and does not
   * notify the adapter.
   *
   * @param data the songs to show, may be null to empty the model list
   */
  public void setDataList(final List<Song> data) {
    mDataList.clear();
    if (data != null) {
      for (Song song : data) {
        if (song != null && isShown(song)) {
          mDataList.add(song);
        }
      }
    }
  }

  @Override
  public int getOffset() {
    return itemsOffset;
  }
}
