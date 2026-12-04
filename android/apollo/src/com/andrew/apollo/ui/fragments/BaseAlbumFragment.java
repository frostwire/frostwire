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

import android.view.View;
import android.widget.AdapterView;
import com.andrew.apollo.adapters.AlbumAdapter;
import com.andrew.apollo.model.Album;
import com.andrew.apollo.ui.fragments.profile.ApolloFragment;
import com.andrew.apollo.utils.MusicUtils;
import com.andrew.apollo.utils.NavUtils;
import com.andrew.apollo.utils.PreferenceUtils;

/**
 * Base of the fragments that list albums: tapping an album opens its profile screen with the songs
 * of that album, which are looked up on a background thread.
 *
 * @author gubatron
 * @author aldenml
 */
public abstract class BaseAlbumFragment extends ApolloFragment<AlbumAdapter, Album> {

  /**
   * Creates the fragment.
   *
   * @param groupId context menu group id of the concrete fragment, see {@link Fragments}
   * @param loaderId loader id of the concrete fragment, see {@link Fragments}
   */
  public BaseAlbumFragment(int groupId, int loaderId) {
    super(groupId, loaderId);
  }

  @Override
  public void onItemClick(
      final AdapterView<?> parent, final View view, final int position, final long id) {
    mItem = mAdapter.getItem(position);
    com.frostwire.android.util.SystemUtils.postToHandler(
        com.frostwire.android.util.SystemUtils.HandlerThreadName.MISC,
        () ->
            NavUtils.openAlbumProfile(
                getActivity(),
                mItem.mAlbumName,
                mItem.mArtistName,
                mItem.mAlbumId,
                MusicUtils.getSongListForAlbum(getActivity(), mItem.mAlbumId)));
  }

  /**
   * Returns whether the albums are shown as a plain list, as stored in the preferences for this
   * fragment's layout type; otherwise a grid is used.
   */
  protected boolean isSimpleLayout() {
    return PreferenceUtils.getInstance().isSimpleLayout(getLayoutTypeName());
  }
}
