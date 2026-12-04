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

package com.frostwire.gui.library.tags;

/**
 * The metadata of an audio or video file as read by {@link TagsReader}, after cleaning: fields the
 * file does not have are empty strings, never null, and the title falls back to the file name.
 *
 * @author aldenml
 * @author gubatron
 */
public class TagsData {
  private final int duration;
  private final String bitrate;
  private final String title;
  private final String artist;
  private final String album;
  private final String comment;
  private final String genre;
  private final String track;
  private final String year;
  private final String lyrics;

  TagsData(
      int duration,
      String bitrate,
      String title,
      String artist,
      String album,
      String comment,
      String genre,
      String track,
      String year,
      String lyrics) {
    this.duration = duration;
    this.bitrate = bitrate;
    this.title = title;
    this.artist = artist;
    this.album = album;
    this.comment = comment;
    this.genre = genre;
    this.track = track;
    this.year = year;
    this.lyrics = lyrics;
  }

  /** Returns the length of the media in seconds, 0 when unknown. */
  public int getDuration() {
    return duration;
  }

  /**
   * Returns the bitrate as the tag library formats it, or an empty string when unknown (MP4 files).
   */
  public String getBitrate() {
    return bitrate;
  }

  /** Returns the title, or the file's base name when the file has none. */
  public String getTitle() {
    return title;
  }

  /** Returns the artist, or an empty string. */
  public String getArtist() {
    return artist;
  }

  /** Returns the album, or an empty string. */
  public String getAlbum() {
    return album;
  }

  /** Returns the comment, or an empty string. */
  public String getComment() {
    return comment;
  }

  /** Returns the genre without any leading parenthesized ID3v1 code, or an empty string. */
  public String getGenre() {
    return genre;
  }

  /** Returns the track number as text, without the "/total" part, or an empty string. */
  public String getTrack() {
    return track;
  }

  /** Returns the year as text, or an empty string. */
  public String getYear() {
    return year;
  }

  /** Returns the lyrics, or an empty string; never null. */
  public String getLyrics() {
    return lyrics;
  }
}
