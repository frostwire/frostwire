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

package com.andrew.apollo.ui.fragments.profile;

import android.os.Bundle;
import android.view.ContextMenu;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import androidx.annotation.NonNull;
import androidx.loader.content.Loader;
import com.andrew.apollo.Config;
import com.andrew.apollo.adapters.ProfileSongAdapter;
import com.andrew.apollo.dragdrop.DragSortListView;
import com.andrew.apollo.dragdrop.DragSortListView.DragScrollProfile;
import com.andrew.apollo.dragdrop.DragSortListView.DropListener;
import com.andrew.apollo.dragdrop.DragSortListView.RemoveListener;
import com.andrew.apollo.loaders.PlaylistSongLoader;
import com.andrew.apollo.menu.FragmentMenuItems;
import com.andrew.apollo.model.Song;
import com.andrew.apollo.ui.fragments.Fragments;
import com.andrew.apollo.utils.MusicUtils;
import com.andrew.apollo.utils.PreferenceUtils;
import com.frostwire.android.R;
import com.frostwire.android.core.Constants;
import com.frostwire.android.gui.util.UIUtils;
import java.util.List;

/**
 * This class is used to display all of the songs from a particular playlist.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 * @author Angel Leon (@gubatron)
 * @author Alden Torres (@aldenml)
 * @author Jose Molina (@votaguz)
 */
@SuppressWarnings("deprecation")
public final class PlaylistSongFragment extends ApolloFragment<ProfileSongAdapter, Song>
    implements DropListener, RemoveListener, DragScrollProfile {

  /**
   * Creates the fragment listing the songs of a playlist; the framework requires a public
   * no-argument constructor.
   */
  public PlaylistSongFragment() {
    super(
        Fragments.PLAYLIST_SONG_PROFILE_FRAGMENT_GROUP_ID,
        Fragments.PLAYLIST_SONG_PROFILE_FRAGMENT_LOADER_ID,
        R.string.empty_playlist);
  }

  @Override
  public void onCreateContextMenu(
      final ContextMenu menu, final View v, final ContextMenuInfo menuInfo) {
    super.onCreateContextMenu(menu, v, menuInfo);

    // Remove the song from playlist
    menu.add(
            Fragments.PLAYLIST_SONG_PROFILE_FRAGMENT_GROUP_ID,
            FragmentMenuItems.REMOVE_FROM_PLAYLIST,
            Menu.NONE,
            getString(R.string.context_menu_remove_from_playlist))
        .setIcon(R.drawable.contextmenu_icon_remove_transfer);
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
    // fix scrollbar todo figure out why was it disabled in ApolloFragment
    dsListView.setVerticalScrollBarEnabled(true);
    dsListView.setFastScrollEnabled(true);
    mEmptyTextView.setOnClickListener(
        v ->
            UIUtils.openURL(
                v.getContext(), Constants.FROSTWIRE_ANDROID_FAQ_HOW_TO_ADD_SONGS_TO_PLAYLIST_URL));
    return mRootView;
  }

  @Override
  protected ProfileSongAdapter createAdapter() {
    return new ProfileSongAdapter(
        getActivity(), R.layout.edit_track_list_item, ProfileSongAdapter.DISPLAY_PLAYLIST_SETTING);
  }

  @Override
  public void onItemClick(
      final AdapterView<?> parent, final View view, final int position, final long id) {
    onSongItemClick(position);
  }

  @NonNull
  @Override
  public Loader<List<Song>> onCreateLoader(final int id, final Bundle args) {
    mPlaylistId = playlistIdFrom(args, getArguments());
    return new PlaylistSongLoader(getActivity(), mPlaylistId);
  }

  /**
   * The playlist to show: from the loader's arguments, else the fragment's. The id used to be set
   * in onActivityCreated, after ApolloFragment had already created the loader in onViewCreated, so
   * the loader asked for playlist 0 and the screen said the playlist was empty (GitHub #1447).
   */
  static long playlistIdFrom(Bundle loaderArgs, Bundle fragmentArgs) {
    if (loaderArgs != null && loaderArgs.containsKey(Config.ID)) {
      return loaderArgs.getLong(Config.ID);
    }
    return fragmentArgs != null ? fragmentArgs.getLong(Config.ID) : 0;
  }

  @Override
  public float getSpeed(final float w, final long t) {
    if (w > 0.8f) {
      return mAdapter.getCount() / 0.001f;
    } else {
      return 10.0f * w;
    }
  }

  @Override
  public void remove(final int which) {
    final Song song = mAdapter.getItem(which - 1);
    if (song == null) {
      return;
    }
    mItem = song;
    mAdapter.remove(song);
    mListView.invalidate();
    mAdapter.notifyDataSetChanged();
    MusicUtils.removePlaylistMember(getStableAppContext(), mPlaylistId, song.mPlaylistMemberId);
  }

  @Override
  public void drop(final int from, final int to) {
    if (from == 0 || to == 0 || from == to) {
      mAdapter.notifyDataSetChanged();
      return;
    }
    final int realFrom = from - 1;
    final int realTo = Math.min(to - 1, mAdapter.getCount() - 1);
    final Song moved = mAdapter.getItem(realFrom);
    final Song target = mAdapter.getItem(realTo);
    if (moved == null || target == null || realFrom == realTo) {
      mAdapter.notifyDataSetChanged();
      return;
    }
    mItem = moved;
    mAdapter.remove(moved);
    mAdapter.insert(moved, realTo);
    mAdapter.notifyDataSetChanged();
    // The screen hides some members, so MediaStore's positions come from the members' own ids.
    MusicUtils.movePlaylistMember(
        getStableAppContext(), mPlaylistId, moved.mPlaylistMemberId, target.mPlaylistMemberId);
  }

  @Override
  protected String getLayoutTypeName() {
    return PreferenceUtils.SIMPLE_LAYOUT;
  }
}
