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

import android.provider.MediaStore;

/**
 * Holds all of the sort orders for each list type.
 *
 * @author Andrew Neal (andrewdneal@gmail.com)
 */
public final class SortOrder {

  /** This class is never instantiated */
  public SortOrder() {}

  /** Artist sort order entries. */
  public interface ArtistSortOrder {
    /** Artists by name, A to Z (the MediaStore default sort order for artists). */
    String ARTIST_A_Z = MediaStore.Audio.Artists.DEFAULT_SORT_ORDER;

    /** Artists by name, Z to A. */
    String ARTIST_Z_A = ARTIST_A_Z + " DESC";

    /** Artists with the most tracks first. */
    String ARTIST_NUMBER_OF_SONGS = MediaStore.Audio.Artists.NUMBER_OF_TRACKS + " DESC";

    /** Artists with the most albums first. */
    String ARTIST_NUMBER_OF_ALBUMS = MediaStore.Audio.Artists.NUMBER_OF_ALBUMS + " DESC";
  }

  /** Album sort order entries. */
  public interface AlbumSortOrder {
    /** Albums by name, A to Z (the MediaStore default sort order for albums). */
    String ALBUM_A_Z = MediaStore.Audio.Albums.DEFAULT_SORT_ORDER;

    /** Albums by name, Z to A. */
    String ALBUM_Z_A = ALBUM_A_Z + " DESC";

    /** Albums with the most songs first. */
    String ALBUM_NUMBER_OF_SONGS = MediaStore.Audio.Albums.NUMBER_OF_SONGS + " DESC";

    /** Albums by artist name, A to Z. */
    String ALBUM_ARTIST = MediaStore.Audio.Albums.ARTIST;

    /** Albums by the year of their first song, newest first. */
    String ALBUM_YEAR = MediaStore.Audio.Albums.FIRST_YEAR + " DESC";
  }

  /** Song sort order entries. */
  public interface SongSortOrder {
    /** Songs by title, A to Z (the MediaStore default sort order for audio). */
    String SONG_A_Z = MediaStore.Audio.Media.DEFAULT_SORT_ORDER;

    /** Songs by title, Z to A. */
    String SONG_Z_A = SONG_A_Z + " DESC";

    /** Songs by artist name, A to Z. */
    String SONG_ARTIST = MediaStore.Audio.Media.ARTIST;

    /** Songs by album name, A to Z. */
    String SONG_ALBUM = MediaStore.Audio.Media.ALBUM;

    /** Songs by year, newest first. */
    String SONG_YEAR = MediaStore.Audio.Media.YEAR + " DESC";

    /** Songs by duration, longest first. */
    String SONG_DURATION = MediaStore.Audio.Media.DURATION + " DESC";

    /** Songs by the date they were added to the device, newest first. */
    String SONG_DATE = MediaStore.Audio.Media.DATE_ADDED + " DESC";

    /** Songs by file path, A to Z. */
    String SONG_FILENAME = MediaStore.Audio.Media.DATA;
  }

  /** Album song sort order entries. */
  public interface AlbumSongSortOrder {
    /** Songs of an album by title, A to Z. */
    String SONG_A_Z = MediaStore.Audio.Media.DEFAULT_SORT_ORDER;

    /** Songs of an album by title, Z to A. */
    String SONG_Z_A = SONG_A_Z + " DESC";

    /** Songs of an album in track-number order, ties broken by title. */
    String SONG_TRACK_LIST =
        MediaStore.Audio.Media.TRACK + ", " + MediaStore.Audio.Media.DEFAULT_SORT_ORDER;

    /** Songs of an album by duration, longest first. */
    String SONG_DURATION = SongSortOrder.SONG_DURATION;

    /** Songs of an album by file path, A to Z. */
    String SONG_FILENAME = SongSortOrder.SONG_FILENAME;
  }

  /** Artist song sort order entries. */
  public interface ArtistSongSortOrder {
    /** Songs of an artist by title, A to Z. */
    String SONG_A_Z = MediaStore.Audio.Media.DEFAULT_SORT_ORDER;

    /** Songs of an artist by title, Z to A. */
    String SONG_Z_A = SONG_A_Z + " DESC";

    /** Songs of an artist by album name, A to Z. */
    String SONG_ALBUM = MediaStore.Audio.Media.ALBUM;

    /** Songs of an artist by year, newest first. */
    String SONG_YEAR = MediaStore.Audio.Media.YEAR + " DESC";

    /** Songs of an artist by duration, longest first. */
    String SONG_DURATION = MediaStore.Audio.Media.DURATION + " DESC";

    /** Songs of an artist by the date they were added, newest first. */
    String SONG_DATE = MediaStore.Audio.Media.DATE_ADDED + " DESC";

    /** Songs of an artist by file path, A to Z. */
    String SONG_FILENAME = SongSortOrder.SONG_FILENAME;
  }

  /** Artist album sort order entries. */
  public interface ArtistAlbumSortOrder {
    /** Albums of an artist by name, A to Z. */
    String ALBUM_A_Z = MediaStore.Audio.Albums.DEFAULT_SORT_ORDER;

    /** Albums of an artist by name, Z to A. */
    String ALBUM_Z_A = ALBUM_A_Z + " DESC";

    /** Albums of an artist with the most songs first. */
    String ALBUM_NUMBER_OF_SONGS = MediaStore.Audio.Artists.Albums.NUMBER_OF_SONGS + " DESC";

    /** Albums of an artist by the year of their first song, newest first. */
    String ALBUM_YEAR = MediaStore.Audio.Artists.Albums.FIRST_YEAR + " DESC";
  }
}
