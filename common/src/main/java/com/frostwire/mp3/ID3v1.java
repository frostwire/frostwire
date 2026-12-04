package com.frostwire.mp3;

/**
 * Read and write view of the metadata common to ID3v1 and ID3v2 tags. Fields that are absent are
 * reported as {@code null} (strings) or {@code -1} (genre) where the implementation says so.
 */
public interface ID3v1 {
  /**
   * Returns the tag version string: {@code "0"} or {@code "1"} for ID3v1, and the {@code
   * major.minor} form such as {@code "3.0"} for ID3v2.
   */
  String getVersion();

  /**
   * Returns the track number as text, such as {@code "7"} or {@code "7/12"} for ID3v2, or {@code
   * null} when the tag has none.
   */
  String getTrack();

  /**
   * Sets the track number.
   *
   * @param track the track as text
   */
  void setTrack(String track);

  /** Returns the lead artist, or {@code null} when the tag has none. */
  String getArtist();

  /**
   * Sets the lead artist.
   *
   * @param artist the artist name
   */
  void setArtist(String artist);

  /** Returns the track title, or {@code null} when the tag has none. */
  String getTitle();

  /**
   * Sets the track title.
   *
   * @param title the title
   */
  void setTitle(String title);

  /** Returns the album name, or {@code null} when the tag has none. */
  String getAlbum();

  /**
   * Sets the album name.
   *
   * @param album the album name
   */
  void setAlbum(String album);

  /** Returns the recording year as text, or {@code null} when the tag has none. */
  String getYear();

  /**
   * Sets the recording year.
   *
   * @param year the year as text, for example {@code "1999"}
   */
  void setYear(String year);

  /**
   * Returns the genre as an index into {@link ID3v1Genres#GENRES}, or {@code -1} when the tag has
   * no usable genre.
   */
  int getGenre();

  /**
   * Sets the genre.
   *
   * @param genre index into {@link ID3v1Genres#GENRES}
   */
  void setGenre(int genre);

  /**
   * Returns the genre name matching {@link #getGenre()}, or a fallback when the index is unknown
   * (see the implementation).
   */
  String getGenreDescription();

  /** Returns the free-text comment, or {@code null} when the tag has none. */
  String getComment();

  /**
   * Sets the free-text comment.
   *
   * @param comment the comment text
   */
  void setComment(String comment);

  /**
   * Serialises the tag to the bytes stored in a file.
   *
   * @return the packed tag
   * @throws NotSupportedException when the tag cannot be written back, for example frames of an
   *     obsolete format
   */
  byte[] toBytes() throws NotSupportedException;
}
