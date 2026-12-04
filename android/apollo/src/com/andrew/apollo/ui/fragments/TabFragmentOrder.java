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
 * Positions of the music browser's tabs, left to right; also used as the context menu group ids of
 * the tab fragments.
 */
public final class TabFragmentOrder {
  /** Position of the tab with the recently added songs. */
  public static final int LAST_ADDED_POSITION = 0;

  /** Position of the playlists tab. */
  public static final int PLAYLISTS_POSITION = 1;

  /** Position of the tab with the recently played songs. */
  public static final int RECENT_POSITION = 2;

  /** Position of the artists tab. */
  public static final int ARTISTS_POSITION = 3;

  /** Position of the songs tab. */
  public static final int SONGS_POSITION = 4;

  /** Position of the albums tab. */
  public static final int ALBUMS_POSITION = 5;
}
