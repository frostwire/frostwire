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

package com.andrew.apollo.menu;

/**
 * Ids of the context menu entries that the Apollo fragments share, so each fragment builds and
 * handles its menus with the same constants.
 */
public class FragmentMenuItems {

  /** Menu id: remove an album from the Recent tab. */
  public static final int REMOVE_FROM_RECENT = 0;

  /** Menu id: play the selected artist, album, song, playlist or genre. */
  public static final int PLAY_SELECTION = 1;

  /** Menu id: add the selection to the end of the play queue. */
  public static final int ADD_TO_QUEUE = 2;

  /** Menu id: add the selection to a playlist; the playlists are listed in a submenu. */
  public static final int ADD_TO_PLAYLIST = 3;

  /** Menu id: add the selection to the favorites. */
  public static final int ADD_TO_FAVORITES = 4;

  /** Menu id: create a new playlist containing the selection. */
  public static final int NEW_PLAYLIST = 5;

  /** Menu id: rename a playlist. */
  public static final int RENAME_PLAYLIST = 6;

  /** Menu id: a playlist from the submenu was chosen as the target to add to. */
  public static final int PLAYLIST_SELECTED = 7;

  /** Menu id: open the artist of the selection to see more of their music. */
  public static final int MORE_BY_ARTIST = 8;

  /**
   * Menu id: delete the selection, either the track files from the device or, in the playlists tab,
   * the playlist itself (both after a confirmation dialog).
   */
  public static final int DELETE = 9;

  /** Menu id: remove a track from the favorites. */
  public static final int REMOVE_FROM_FAVORITES = 10;

  /** Menu id: remove a track from the playlist being shown. */
  public static final int REMOVE_FROM_PLAYLIST = 11;

  /** Menu id: queue the selection to play right after the current song. */
  public static final int PLAY_NEXT = 12;
}
