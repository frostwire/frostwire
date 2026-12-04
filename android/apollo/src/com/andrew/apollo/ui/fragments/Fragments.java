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

/**
 * Identifiers shared by the Apollo fragments: for each screen a context-menu group id, so a
 * fragment only reacts to its own menu items, and the loader id it registers with the {@code
 * LoaderManager}.
 *
 * @author gubatron
 * @author aldenml
 */
public class Fragments {

  // com.andrew.apollo.ui.fragments.profile.*

  /**
   * Context menu group id of the profile fragment that lists the songs of an album; it only handles
   * menu items of its own group.
   */
  public static final int ALBUM_SONG_PROFILE_FRAGMENT_GROUP_ID = 0;

  /** Loader id of the profile fragment that lists the songs of an album. */
  public static final int ALBUM_SONG_PROFILE_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the profile fragment that lists the favorite songs; it only handles
   * menu items of its own group.
   */
  public static final int FAVORITE_PROFILE_FRAGMENT_GROUP_ID = 1;

  /** Loader id of the profile fragment that lists the favorite songs. */
  public static final int FAVORITE_PROFILE_FRAGMENT_LOADER_ID = 1;

  /**
   * Context menu group id of the profile fragment that lists the songs of a genre; it only handles
   * menu items of its own group.
   */
  public static final int GENRE_SONG_PROFILE_FRAGMENT_GROUP_ID = 2;

  /** Loader id of the profile fragment that lists the songs of a genre. */
  public static final int GENRE_SONG_PROFILE_FRAGMENT_LOADER_ID = 2;

  /**
   * Context menu group id of the profile fragment that lists the albums of an artist; it only
   * handles menu items of its own group.
   */
  public static final int ARTIST_ALBUM_PROFILE_FRAGMENT_GROUP_ID = 3;

  /** Loader id of the profile fragment that lists the albums of an artist. */
  public static final int ARTIST_ALBUM_PROFILE_FRAGMENT_LOADER_ID = 3;

  /**
   * Context menu group id of the profile fragment that lists the songs of an artist; it only
   * handles menu items of its own group.
   */
  public static final int ARTIST_SONG_PROFILE_FRAGMENT_GROUP_ID = 4;

  /** Loader id of the profile fragment that lists the songs of an artist. */
  public static final int ARTIST_SONG_PROFILE_FRAGMENT_LOADER_ID = 4;

  /**
   * Context menu group id of the profile fragment that lists the recently added songs; it only
   * handles menu items of its own group.
   */
  public static final int LAST_ADDED_PROFILE_FRAGMENT_GROUP_ID = 5;

  /** Loader id of the profile fragment that lists the recently added songs. */
  public static final int LAST_ADDED_PROFILE_FRAGMENT_LOADER_ID = 5;

  /**
   * Context menu group id of the profile fragment that lists the songs of a playlist; it only
   * handles menu items of its own group.
   */
  public static final int PLAYLIST_SONG_PROFILE_FRAGMENT_GROUP_ID = 6;

  /** Loader id of the profile fragment that lists the songs of a playlist. */
  public static final int PLAYLIST_SONG_PROFILE_FRAGMENT_LOADER_ID = 6;

  // com.andrew.apollo.ui.fragments
  /**
   * Context menu group id of the last added tab, equal to its position in {@link TabFragmentOrder};
   * the fragment only handles menu items of its own group.
   */
  public static final int LAST_ADDED_FRAGMENT_GROUP_ID = TabFragmentOrder.LAST_ADDED_POSITION;

  /** Loader id of the last added tab fragment. */
  public static final int LAST_ADDED_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the playlists tab, equal to its position in {@link TabFragmentOrder};
   * the fragment only handles menu items of its own group.
   */
  public static final int PLAYLIST_FRAGMENT_GROUP_ID = TabFragmentOrder.PLAYLISTS_POSITION;

  /** Loader id of the playlists tab fragment. */
  public static final int PLAYLIST_FRAGMENT_LOADER_ID = 7;

  /**
   * Context menu group id of the recent tab, equal to its position in {@link TabFragmentOrder}; the
   * fragment only handles menu items of its own group.
   */
  public static final int RECENT_FRAGMENT_GROUP_ID = TabFragmentOrder.RECENT_POSITION;

  /** Loader id of the recent tab fragment. */
  public static final int RECENT_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the artists tab, equal to its position in {@link TabFragmentOrder};
   * the fragment only handles menu items of its own group.
   */
  public static final int ARTIST_FRAGMENT_GROUP_ID = TabFragmentOrder.ARTISTS_POSITION;

  /** Loader id of the artists tab fragment. */
  public static final int ARTIST_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the songs tab, equal to its position in {@link TabFragmentOrder}; the
   * fragment only handles menu items of its own group.
   */
  public static final int SONG_FRAGMENT_GROUP_ID = TabFragmentOrder.SONGS_POSITION;

  /** Loader id of the songs tab fragment. */
  public static final int SONG_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the albums tab, equal to its position in {@link TabFragmentOrder}; the
   * fragment only handles menu items of its own group.
   */
  public static final int ALBUM_FRAGMENT_GROUP_ID = TabFragmentOrder.ALBUMS_POSITION;

  /** Loader id of the albums tab fragment. */
  public static final int ALBUM_FRAGMENT_LOADER_ID = 0;

  /**
   * Context menu group id of the play queue fragment; it only handles menu items of its own group.
   */
  public static final int QUEUE_FRAGMENT_GROUP_ID = 13;

  /** Loader id of the play queue fragment. */
  public static final int QUEUE_FRAGMENT_LOADER_ID = 0;
}
