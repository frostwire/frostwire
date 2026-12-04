package com.frostwire.mp3;

/**
 * Convenience facade over an ID3v1 and an ID3v2 tag of one file. Getters prefer ID3v2 (richer, not
 * limited to 30 characters) and fall back to ID3v1; setters write to both when present. Either tag
 * may be {@code null}. Not thread-safe.
 */
public class ID3Wrapper {
  private ID3v1 id3v1Tag;
  private ID3v2 id3v2Tag;

  /**
   * Wraps the tags of a file.
   *
   * @param id3v1Tag the ID3v1 tag; may be null
   * @param id3v2Tag the ID3v2 tag; may be null
   */
  public ID3Wrapper(ID3v1 id3v1Tag, ID3v2 id3v2Tag) {
    this.id3v1Tag = id3v1Tag;
    this.id3v2Tag = id3v2Tag;
  }

  /** Returns the wrapped ID3v1 tag, or {@code null} when there is none. */
  public ID3v1 getId3v1Tag() {
    return id3v1Tag;
  }

  /** Returns the wrapped ID3v2 tag, or {@code null} when there is none. */
  public ID3v2 getId3v2Tag() {
    return id3v2Tag;
  }

  /**
   * Returns the track number: the ID3v2 value when that tag has a non-empty one, else the ID3v1
   * value, else {@code null}.
   */
  public String getTrack() {
    if (id3v2Tag != null && id3v2Tag.getTrack() != null && id3v2Tag.getTrack().length() > 0) {
      return id3v2Tag.getTrack();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getTrack();
    } else {
      return null;
    }
  }

  /**
   * Sets the track number on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param track the new track number
   */
  public void setTrack(String track) {
    if (id3v2Tag != null) {
      id3v2Tag.setTrack(track);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setTrack(track);
    }
  }

  /**
   * Returns the artist: the ID3v2 value when that tag has a non-empty one, else the ID3v1 value,
   * else {@code null}.
   */
  public String getArtist() {
    if (id3v2Tag != null && id3v2Tag.getArtist() != null && id3v2Tag.getArtist().length() > 0) {
      return id3v2Tag.getArtist();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getArtist();
    } else {
      return null;
    }
  }

  /**
   * Sets the artist on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param artist the new artist
   */
  public void setArtist(String artist) {
    if (id3v2Tag != null) {
      id3v2Tag.setArtist(artist);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setArtist(artist);
    }
  }

  /**
   * Returns the title: the ID3v2 value when that tag has a non-empty one, else the ID3v1 value,
   * else {@code null}.
   */
  public String getTitle() {
    if (id3v2Tag != null && id3v2Tag.getTitle() != null && id3v2Tag.getTitle().length() > 0) {
      return id3v2Tag.getTitle();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getTitle();
    } else {
      return null;
    }
  }

  /**
   * Sets the title on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param title the new title
   */
  public void setTitle(String title) {
    if (id3v2Tag != null) {
      id3v2Tag.setTitle(title);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setTitle(title);
    }
  }

  /**
   * Returns the album: the ID3v2 value when that tag has a non-empty one, else the ID3v1 value,
   * else {@code null}.
   */
  public String getAlbum() {
    if (id3v2Tag != null && id3v2Tag.getAlbum() != null && id3v2Tag.getAlbum().length() > 0) {
      return id3v2Tag.getAlbum();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getAlbum();
    } else {
      return null;
    }
  }

  /**
   * Sets the album on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param album the new album
   */
  public void setAlbum(String album) {
    if (id3v2Tag != null) {
      id3v2Tag.setAlbum(album);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setAlbum(album);
    }
  }

  /**
   * Returns the year: the ID3v2 value when that tag has a non-empty one, else the ID3v1 value, else
   * {@code null}.
   */
  public String getYear() {
    if (id3v2Tag != null && id3v2Tag.getYear() != null && id3v2Tag.getYear().length() > 0) {
      return id3v2Tag.getYear();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getYear();
    } else {
      return null;
    }
  }

  /**
   * Sets the year on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param year the new year
   */
  public void setYear(String year) {
    if (id3v2Tag != null) {
      id3v2Tag.setYear(year);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setYear(year);
    }
  }

  /**
   * Returns the genre index: the ID3v1 value when that tag has one (not {@code -1}), else the ID3v2
   * value, else {@code -1}. The order is the reverse of the text getters.
   */
  public int getGenre() {
    if (id3v1Tag != null && id3v1Tag.getGenre() != -1) {
      return id3v1Tag.getGenre();
    } else if (id3v2Tag != null) {
      return id3v2Tag.getGenre();
    } else {
      return -1;
    }
  }

  /**
   * Sets the genre on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param genre index into {@link ID3v1Genres#GENRES}
   */
  public void setGenre(int genre) {
    if (id3v2Tag != null) {
      id3v2Tag.setGenre(genre);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setGenre(genre);
    }
  }

  /**
   * Returns the genre name from the ID3v1 tag when there is one, else from the ID3v2 tag, else
   * {@code null}. ID3v1 answers {@code "Unknown"} for an unset genre, so it wins over ID3v2 even
   * then.
   */
  public String getGenreDescription() {
    if (id3v1Tag != null) {
      return id3v1Tag.getGenreDescription();
    } else if (id3v2Tag != null) {
      return id3v2Tag.getGenreDescription();
    } else {
      return null;
    }
  }

  /**
   * Returns the comment: the ID3v2 value when that tag has a non-empty one, else the ID3v1 value,
   * else {@code null}.
   */
  public String getComment() {
    if (id3v2Tag != null && id3v2Tag.getComment() != null && id3v2Tag.getComment().length() > 0) {
      return id3v2Tag.getComment();
    } else if (id3v1Tag != null) {
      return id3v1Tag.getComment();
    } else {
      return null;
    }
  }

  /**
   * Sets the comment on the ID3v2 tag and on the ID3v1 tag, whichever are present.
   *
   * @param comment the new comment
   */
  public void setComment(String comment) {
    if (id3v2Tag != null) {
      id3v2Tag.setComment(comment);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setComment(comment);
    }
  }

  /**
   * Returns the composer from the ID3v2 tag, or {@code null} when there is no ID3v2 tag or it has
   * none. ID3v1 has no such field.
   */
  public String getComposer() {
    if (id3v2Tag != null) {
      return id3v2Tag.getComposer();
    } else {
      return null;
    }
  }

  /**
   * Sets the composer on the ID3v2 tag; does nothing when there is no ID3v2 tag. ID3v1 has no such
   * field.
   *
   * @param composer the new composer
   */
  public void setComposer(String composer) {
    if (id3v2Tag != null) {
      id3v2Tag.setComposer(composer);
    }
  }

  /**
   * Returns the original artist from the ID3v2 tag, or {@code null} when there is no ID3v2 tag or
   * it has none. ID3v1 has no such field.
   */
  public String getOriginalArtist() {
    if (id3v2Tag != null) {
      return id3v2Tag.getOriginalArtist();
    } else {
      return null;
    }
  }

  /**
   * Sets the original artist on the ID3v2 tag; does nothing when there is no ID3v2 tag. ID3v1 has
   * no such field.
   *
   * @param originalArtist the new original artist
   */
  public void setOriginalArtist(String originalArtist) {
    if (id3v2Tag != null) {
      id3v2Tag.setOriginalArtist(originalArtist);
    }
  }

  /**
   * Returns the copyright message from the ID3v2 tag, or {@code null} when there is no ID3v2 tag or
   * it has none. ID3v1 has no such field.
   */
  public String getCopyright() {
    if (id3v2Tag != null) {
      return id3v2Tag.getCopyright();
    } else {
      return null;
    }
  }

  /**
   * Sets the copyright message on the ID3v2 tag; does nothing when there is no ID3v2 tag. ID3v1 has
   * no such field.
   *
   * @param copyright the new copyright message
   */
  public void setCopyright(String copyright) {
    if (id3v2Tag != null) {
      id3v2Tag.setCopyright(copyright);
    }
  }

  /**
   * Returns the user-defined URL from the ID3v2 tag, or {@code null} when there is no ID3v2 tag or
   * it has none. ID3v1 has no such field.
   */
  public String getUrl() {
    if (id3v2Tag != null) {
      return id3v2Tag.getUrl();
    } else {
      return null;
    }
  }

  /**
   * Sets the user-defined URL on the ID3v2 tag; does nothing when there is no ID3v2 tag. ID3v1 has
   * no such field.
   *
   * @param url the new user-defined URL
   */
  public void setUrl(String url) {
    if (id3v2Tag != null) {
      id3v2Tag.setUrl(url);
    }
  }

  /**
   * Returns the encoder name from the ID3v2 tag, or {@code null} when there is no ID3v2 tag or it
   * has none. ID3v1 has no such field.
   */
  public String getEncoder() {
    if (id3v2Tag != null) {
      return id3v2Tag.getEncoder();
    } else {
      return null;
    }
  }

  /**
   * Sets the encoder name on the ID3v2 tag; does nothing when there is no ID3v2 tag. ID3v1 has no
   * such field.
   *
   * @param encoder the new encoder name
   */
  public void setEncoder(String encoder) {
    if (id3v2Tag != null) {
      id3v2Tag.setEncoder(encoder);
    }
  }

  /**
   * Returns the embedded album picture bytes from the ID3v2 tag, or {@code null} when there is no
   * ID3v2 tag or picture.
   */
  public byte[] getAlbumImage() {
    if (id3v2Tag != null) {
      return id3v2Tag.getAlbumImage();
    } else {
      return null;
    }
  }

  /**
   * Sets the album picture on the ID3v2 tag; does nothing when there is no ID3v2 tag.
   *
   * @param albumImage the image file bytes
   * @param mimeType the image MIME type, such as {@code image/jpeg}
   */
  public void setAlbumImage(byte[] albumImage, String mimeType) {
    if (id3v2Tag != null) {
      id3v2Tag.setAlbumImage(albumImage, mimeType);
    }
  }

  /** Returns the MIME type of the embedded album picture, or {@code null} when there is none. */
  public String getAlbumImageMimeType() {
    if (id3v2Tag != null) {
      return id3v2Tag.getAlbumImageMimeType();
    } else {
      return null;
    }
  }

  /**
   * Removes the comment frames from the ID3v2 tag and blanks the ID3v1 comment, whichever tags are
   * present.
   */
  public void clearComment() {
    if (id3v2Tag != null) {
      id3v2Tag.clearFrameSet(AbstractID3v2Tag.ID_COMMENT);
    }
    if (id3v1Tag != null) {
      id3v1Tag.setComment(null);
    }
  }

  /** Removes the copyright frame from the ID3v2 tag; ID3v1 has no copyright field. */
  public void clearCopyright() {
    if (id3v2Tag != null) {
      id3v2Tag.clearFrameSet(AbstractID3v2Tag.ID_COPYRIGHT);
    }
  }

  /** Removes the encoder frame from the ID3v2 tag; ID3v1 has no such field. */
  public void clearEncoder() {
    if (id3v2Tag != null) {
      id3v2Tag.clearFrameSet(AbstractID3v2Tag.ID_ENCODER);
    }
  }
}
