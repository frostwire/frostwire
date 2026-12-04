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

package com.andrew.apollo.utils;

import com.andrew.apollo.ui.fragments.phone.MusicBrowserPhoneFragment;
import com.frostwire.android.core.ConfigurationManager;

/**
 * A collection of helpers designed to get and set various preferences across Apollo.
 *
 * <p>These helpers are now a wrapper of more optimized FrostWire ConfigurationManager
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 * @author Angel Leon (gubatron)
 * @author Alden Torres (aldenml)
 */
public final class PreferenceUtils {

  /** Page index of the music browser used when no page was saved yet. */
  public static final int DEFAULT_PAGE = 0;

  /** Preference key under which the last page of the music browser pager is saved. */
  public static final String START_PAGE = "start_page";

  // Sort order for the artist list
  /** Preference key of the sort order of the artist list. */
  public static final String ARTIST_SORT_ORDER = "artist_sort_order";

  // Sort order for the artist song list
  /** Preference key of the sort order of an artist's song list. */
  public static final String ARTIST_SONG_SORT_ORDER = "artist_song_sort_order";

  // Sort order for the artist album list
  /** Preference key of the sort order of an artist's album list. */
  public static final String ARTIST_ALBUM_SORT_ORDER = "artist_album_sort_order";

  // Sort order for the album list
  /** Preference key of the sort order of the album list. */
  public static final String ALBUM_SORT_ORDER = "album_sort_order";

  // Sort order for the album song list
  /** Preference key of the sort order of an album's song list. */
  public static final String ALBUM_SONG_SORT_ORDER = "album_song_sort_order";

  // Sort order for the song list
  /** Preference key of the sort order of the song list. */
  public static final String SONG_SORT_ORDER = "song_sort_order";

  // Sets the type of layout to use for the artist list
  /** Preference key of the layout type (list or grid) of the artist list. */
  public static final String ARTIST_LAYOUT = "artist_layout";

  // Sets the type of layout to use for the album list
  /** Preference key of the layout type (list or grid) of the album list. */
  public static final String ALBUM_LAYOUT = "album_layout";

  // Sets the type of layout to use for the recent list
  /** Preference key of the layout type (list or grid) of the recent list. */
  public static final String RECENT_LAYOUT = "recent_layout";

  /**
   * Layout type value (also a preference key name) for the plain list layout; the other values are
   * {@code grid}, the default, and {@code detailed}.
   */
  public static final String SIMPLE_LAYOUT = "simple";

  private static PreferenceUtils sInstance;
  private final ConfigurationManager cm;

  private PreferenceUtils() {
    cm = ConfigurationManager.instance();
  }

  /**
   * Returns the shared instance, creating it on first use. The creation is not synchronized; every
   * instance reads the same stored settings.
   *
   * @return the shared instance
   */
  public static PreferenceUtils getInstance() {
    if (sInstance == null) {
      sInstance = new PreferenceUtils();
    }
    return sInstance;
  }

  /**
   * Saves the current page the user is on when they close the app.
   *
   * @param value The last page the pager was on when the onDestroy is called in {@link
   *     MusicBrowserPhoneFragment}.
   */
  public void setStartPage(final int value) {
    cm.setInt(START_PAGE, value);
  }

  /**
   * Returns the last page the user was on when the app was exited.
   *
   * @return The page to start on when the app is opened.
   */
  public final int getStartPage() {
    return cm.getInt(START_PAGE, DEFAULT_PAGE);
  }

  /**
   * Sets the sort order for the artist list.
   *
   * @param value The new sort order
   */
  public void setArtistSortOrder(final String value) {
    setPreference(ARTIST_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of the artist list, a MediaStore {@code ORDER BY} fragment from
   * {@link SortOrder.ArtistSortOrder}; defaults to artist A to Z, and a stored file-name order,
   * which artists do not have, is replaced by that default.
   *
   * @return the sort order to pass to the query
   */
  public final String getArtistSortOrder() {
    // This is only to prevent return an invalid field name caused by bug BUGDUMP-21136
    final String defaultSortKey = SortOrder.ArtistSortOrder.ARTIST_A_Z;
    String key = cm.getString(ARTIST_SORT_ORDER, defaultSortKey);
    if (key.equals(SortOrder.ArtistSongSortOrder.SONG_FILENAME)) {
      key = defaultSortKey;
    }
    return key;
  }

  /**
   * Sets the sort order for the artist song list.
   *
   * @param value The new sort order
   */
  public void setArtistSongSortOrder(final String value) {
    setPreference(ARTIST_SONG_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of an artist's song list, a MediaStore {@code ORDER BY} fragment
   * from {@link SortOrder.ArtistSongSortOrder}; defaults to song A to Z.
   */
  public final String getArtistSongSortOrder() {
    return cm.getString(ARTIST_SONG_SORT_ORDER, SortOrder.ArtistSongSortOrder.SONG_A_Z);
  }

  /**
   * Sets the sort order for the artist album list.
   *
   * @param value The new sort order
   */
  public void setArtistAlbumSortOrder(final String value) {
    setPreference(ARTIST_ALBUM_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of an artist's album list, a MediaStore {@code ORDER BY} fragment
   * from {@link SortOrder.ArtistAlbumSortOrder}; defaults to album A to Z.
   */
  public final String getArtistAlbumSortOrder() {
    return cm.getString(ARTIST_ALBUM_SORT_ORDER, SortOrder.ArtistAlbumSortOrder.ALBUM_A_Z);
  }

  /**
   * Sets the sort order for the album list.
   *
   * @param value The new sort order
   */
  public void setAlbumSortOrder(final String value) {
    setPreference(ALBUM_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of the album list, a MediaStore {@code ORDER BY} fragment from
   * {@link SortOrder.AlbumSortOrder}; defaults to album A to Z.
   */
  public final String getAlbumSortOrder() {
    return cm.getString(ALBUM_SORT_ORDER, SortOrder.AlbumSortOrder.ALBUM_A_Z);
  }

  /**
   * Sets the sort order for the album song list.
   *
   * @param value The new sort order
   */
  public void setAlbumSongSortOrder(final String value) {
    setPreference(ALBUM_SONG_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of an album's song list, a MediaStore {@code ORDER BY} fragment
   * from {@link SortOrder.AlbumSongSortOrder}; defaults to track-list order.
   */
  public final String getAlbumSongSortOrder() {
    return cm.getString(ALBUM_SONG_SORT_ORDER, SortOrder.AlbumSongSortOrder.SONG_TRACK_LIST);
  }

  /**
   * Sets the sort order for the song list.
   *
   * @param value The new sort order
   */
  public void setSongSortOrder(final String value) {
    setPreference(SONG_SORT_ORDER, value);
  }

  /**
   * Returns the saved sort order of the song list, a MediaStore {@code ORDER BY} fragment from
   * {@link SortOrder.SongSortOrder}; defaults to song A to Z.
   */
  public final String getSongSortOrder() {
    return cm.getString(SONG_SORT_ORDER, SortOrder.SongSortOrder.SONG_A_Z);
  }

  /**
   * Saves the layout type for a list
   *
   * @param key Which layout to change
   * @param value The new layout type
   */
  private void setPreference(final String key, final String value) {
    cm.setString(key, value);
  }

  /**
   * Sets the layout type for the artist list
   *
   * @param value The new layout type
   */
  public void setArtistLayout(final String value) {
    setPreference(ARTIST_LAYOUT, value);
  }

  /**
   * Sets the layout type for the album list
   *
   * @param value The new layout type
   */
  public void setAlbumLayout(final String value) {
    setPreference(ALBUM_LAYOUT, value);
  }

  /**
   * Sets the layout type for the recent list
   *
   * @param value The new layout type
   */
  public void setRecentLayout(final String value) {
    setPreference(RECENT_LAYOUT, value);
  }

  /**
   * Returns whether the list stored under {@code which} uses the plain list layout; an unset
   * preference counts as the grid layout.
   *
   * @param which the layout preference key, such as {@link #ARTIST_LAYOUT}
   * @return true for the simple list layout, false otherwise
   */
  public boolean isSimpleLayout(final String which) {
    final String simple = "simple";
    final String defaultValue = "grid";
    return cm.getString(which, defaultValue).equals(simple);
  }

  /**
   * Returns whether the list stored under {@code which} uses the detailed layout; an unset
   * preference counts as the grid layout.
   *
   * @param which the layout preference key, such as {@link #ALBUM_LAYOUT}
   * @return true for the detailed layout, false otherwise
   */
  public boolean isDetailedLayout(final String which) {
    final String detailed = "detailed";
    final String defaultValue = "grid";
    return cm.getString(which, defaultValue).equals(detailed);
  }
}
