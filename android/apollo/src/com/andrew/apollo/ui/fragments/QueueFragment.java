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

package com.andrew.apollo.ui.fragments;

import android.app.Activity;
import android.os.Bundle;
import android.view.ContextMenu;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import androidx.annotation.NonNull;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.FragmentManager;
import androidx.loader.content.Loader;
import com.andrew.apollo.PlaybackQueue;
import com.andrew.apollo.adapters.SongAdapter;
import com.andrew.apollo.dragdrop.DragSortListView;
import com.andrew.apollo.dragdrop.DragSortListView.DragScrollProfile;
import com.andrew.apollo.dragdrop.DragSortListView.DropListener;
import com.andrew.apollo.dragdrop.DragSortListView.RemoveListener;
import com.andrew.apollo.loaders.NowPlayingCursor;
import com.andrew.apollo.loaders.QueueLoader;
import com.andrew.apollo.model.Song;
import com.andrew.apollo.ui.fragments.profile.ApolloFragment;
import com.andrew.apollo.utils.MusicUtils;
import com.andrew.apollo.utils.PreferenceUtils;
import com.frostwire.android.R;
import com.frostwire.android.gui.adapters.menu.CreateNewPlaylistMenuAction;
import com.frostwire.android.gui.util.UIUtils;
import com.frostwire.android.util.SystemUtils;
import java.util.List;

/**
 * This class is used to display all of the songs in the queue.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 * @author Angel Leon (@gubatron)
 * @author Alden Torres (@aldenml)
 */
public final class QueueFragment extends ApolloFragment<SongAdapter, Song>
    implements DropListener, RemoveListener, DragScrollProfile {

  /** Creates the play queue fragment; the framework requires a public no-argument constructor. */
  public QueueFragment() {
    super(Fragments.QUEUE_FRAGMENT_GROUP_ID, Fragments.QUEUE_FRAGMENT_LOADER_ID);
  }

  @Override
  public View onCreateView(
      final LayoutInflater inflater, final ViewGroup container, final Bundle savedInstanceState) {
    super.onCreateView(inflater, container, savedInstanceState);
    DragSortListView dsListView = (DragSortListView) mListView;
    dsListView.setDropListener(this);
    // Set the swipe to remove listener
    dsListView.setRemoveListener(this);
    // Quick scroll while dragging
    dsListView.setDragScrollProfile(this);
    return mRootView;
  }

  @Override
  public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
    super.onViewCreated(view, savedInstanceState);
    requireActivity()
        .addMenuProvider(
            new MenuProvider() {
              @Override
              public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menuInflater.inflate(R.menu.player_queue, menu);
              }

              @Override
              public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                int itemId = menuItem.getItemId();
                if (itemId == R.id.menu_player_save_queue) {
                  // Now: it can change before the other thread gets to it.
                  final PlaybackQueue.Snapshot queue = MusicUtils.getQueueSnapshot();
                  if (SystemUtils.isUIThread()) {
                    SystemUtils.postToHandler(
                        SystemUtils.HandlerThreadName.MISC,
                        () -> {
                          long[] songList = songsForPlaylist(queue);
                          SystemUtils.postToUIThread(() -> showCreatePlaylistDialog(songList));
                        });
                  } else {
                    showCreatePlaylistDialog(songsForPlaylist(queue));
                  }
                  return true;
                } else if (itemId == R.id.menu_player_clear_queue) {
                  MusicUtils.clearQueue();
                  refreshQueue();
                  return true;
                }
                return false;
              }
            },
            getViewLifecycleOwner());
  }

  /** The songs of {@code queue} a playlist can have. Null when MediaStore did not answer. */
  private long[] songsForPlaylist(PlaybackQueue.Snapshot queue) {
    final Activity activity = getActivity();
    if (activity == null || activity.isFinishing()) {
      return MusicUtils.getSongListForCursor(null);
    }
    NowPlayingCursor songs = null;
    try {
      songs = QueueLoader.makeQueueCursor(activity, queue);
      return songs.idsInMediaStore();
    } finally {
      if (songs != null) {
        songs.close();
      }
    }
  }

  private void showCreatePlaylistDialog(long[] songList) {
    if (!isAdded()) {
      return;
    }
    if (songList == null) {
      UIUtils.showLongMessage(
          getActivity(),
          getString(R.string.menu_save_queue)
              + ": "
              + getString(R.string.azureus_manager_item_error));
      return;
    }
    FragmentManager fragmentManager = getParentFragmentManager();
    if (fragmentManager.isStateSaved()) {
      return;
    }
    CreateNewPlaylistMenuAction.CreateNewPlaylistDialog.newInstance(songList).show(fragmentManager);
  }

  @Override
  protected SongAdapter createAdapter() {
    return new SongAdapter(getActivity(), R.layout.edit_track_list_item) {
      @Override
      protected boolean isShown(Song song) {
        return true; // a row's position is its position in the queue
      }

      /**
       * A song can be in the queue twice, and all files MediaStore doesn't have share the id -1.
       */
      @Override
      protected boolean isPlaying(Song song, int position) {
        return super.isPlaying(song, position) && position == MusicUtils.getQueuePosition();
      }
    };
  }

  @Override
  protected String getLayoutTypeName() {
    return PreferenceUtils.SIMPLE_LAYOUT;
  }

  @Override
  protected boolean isSimpleLayout() {
    return true;
  }

  /** None for a song MediaStore doesn't have: what the menu does needs its id there. */
  @Override
  public void onCreateContextMenu(
      final ContextMenu menu, final View v, final ContextMenu.ContextMenuInfo menuInfo) {
    final Song song = mAdapter.getItem(((AdapterView.AdapterContextMenuInfo) menuInfo).position);
    if (song == null || song.mInMediaStore) {
      super.onCreateContextMenu(menu, v, menuInfo);
    }
  }

  @Override
  public void onItemClick(
      final AdapterView<?> parent, final View view, final int position, final long id) {
    // When selecting a track from the queue, just jump there instead of
    // reloading the queue. This is both faster, and prevents accidentally
    // dropping out of party shuffle.
    MusicUtils.setQueuePosition(position, id);
    notifyAdapterDataSetChanged();
  }

  /**
   * Tells the list to redraw its rows, for example after the playing song changed. Does nothing
   * before the adapter exists.
   */
  public void notifyAdapterDataSetChanged() {
    if (mAdapter != null) {
      mAdapter.notifyDataSetChanged();
    }
  }

  @Override
  public Loader<List<Song>> onCreateLoader(final int id, final Bundle args) {
    return new QueueLoader(getActivity());
  }

  /**
   * Removes a song from the queue after the user swiped or flung it away, in the adapter and in the
   * playing queue.
   *
   * @param which row of the removed song, 0-based
   */
  public void remove(final int which) {
    if (mAdapter != null) {
      mItem = mAdapter.removeAt(which);
      if (mItem != null) {
        MusicUtils.removeQueueItem(which, mItem.mSongId);
      }
      mAdapter.notifyDataSetChanged();
    }
  }

  /**
   * Moves a song of the queue after the user dropped it in a new place: moves it in the adapter and
   * in the playing queue. A drop on the same row, or on a row with no song, only refreshes the
   * list; a position past the end is moved to the last row.
   *
   * @param from row the song was lifted from, 0-based
   * @param to row it was dropped on, 0-based
   */
  public void drop(final int from, final int to) {
    if (from == to) {
      mAdapter.notifyDataSetChanged();
      return;
    }

    try {
      mItem = mAdapter.getItem(from);
      if (mItem == null) {
        // nothing at that row (a stale drag): don't move a null song in the playing queue
        mAdapter.notifyDataSetChanged();
        return;
      }
      int count = mAdapter.getCount();
      mAdapter.removeAt(from);
      int adjustedTo = (to >= count) ? count - 1 : to;
      mAdapter.insert(mItem, adjustedTo);
      mAdapter.notifyDataSetChanged();
      MusicUtils.moveQueueItem(from, adjustedTo, mItem.mSongId);
    } catch (Throwable ignored) {
    }
  }

  /** Called to restart the loader callbacks */
  public void refreshQueue() {
    if (isAdded()) {
      androidx.loader.app.LoaderManager.getInstance(this)
          .restartLoader(Fragments.QUEUE_FRAGMENT_LOADER_ID, null, this);
    }
  }

  @Override
  public float getSpeed(final float w, final long t) {
    if (w > 0.8f) {
      return mAdapter.getCount() / 0.001f;
    } else {
      return 10.0f * w;
    }
  }
}
