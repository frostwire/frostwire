package com.frostwire.mp3;

import java.util.Arrays;
import java.util.Objects;

/**
 * An ID3v1 / v1.1 tag: the fixed 128-byte block at the very end of an MP3 file, laid out as {@code
 * "TAG"} (3 bytes), title (30), artist (30), album (30), year (4), comment (30, or 28 plus a zero
 * byte plus a track byte for v1.1) and a genre byte. Text is single-byte ISO-8859-1. Not
 * thread-safe.
 */
public class ID3v1Tag implements ID3v1 {
  /** Size in bytes of a complete ID3v1 tag, 128; the length a buffer must have to be parsed. */
  public static final int TAG_LENGTH = 128;

  private static final String VERSION_0 = "0";
  private static final String VERSION_1 = "1";
  private static final String TAG = "TAG";
  private static final int TITLE_OFFSET = 3;
  private static final int TITLE_LENGTH = 30;
  private static final int ARTIST_OFFSET = 33;
  private static final int ARTIST_LENGTH = 30;
  private static final int ALBUM_OFFSET = 63;
  private static final int ALBUM_LENGTH = 30;
  private static final int YEAR_OFFSET = 93;
  private static final int YEAR_LENGTH = 4;
  private static final int COMMENT_OFFSET = 97;
  private static final int COMMENT_LENGTH_V1_0 = 30;
  private static final int COMMENT_LENGTH_V1_1 = 28;
  private static final int TRACK_MARKER_OFFSET = 125;
  private static final int TRACK_OFFSET = 126;
  private static final int GENRE_OFFSET = 127;
  private String track = null;
  private String artist = null;
  private String title = null;
  private String album = null;
  private String year = null;
  private int genre = -1;
  private String comment = null;

  /**
   * Creates an empty tag: all text fields and the track are {@code null} and the genre is {@code
   * -1}.
   */
  public ID3v1Tag() {}

  /**
   * Parses a tag.
   *
   * @param bytes exactly {@link #TAG_LENGTH} bytes starting with {@code TAG}
   * @throws NoSuchTagException when the buffer is not 128 bytes long or does not start with {@code
   *     TAG}
   */
  public ID3v1Tag(byte[] bytes) throws NoSuchTagException {
    unpackTag(bytes);
  }

  private void unpackTag(byte[] bytes) throws NoSuchTagException {
    sanityCheckTag(bytes);
    title =
        BufferTools.trimStringRight(
            BufferTools.byteBufferToString(bytes, TITLE_OFFSET, TITLE_LENGTH));
    artist =
        BufferTools.trimStringRight(
            BufferTools.byteBufferToString(bytes, ARTIST_OFFSET, ARTIST_LENGTH));
    album =
        BufferTools.trimStringRight(
            BufferTools.byteBufferToString(bytes, ALBUM_OFFSET, ALBUM_LENGTH));
    year =
        BufferTools.trimStringRight(
            BufferTools.byteBufferToString(bytes, YEAR_OFFSET, YEAR_LENGTH));
    genre = bytes[GENRE_OFFSET] & 0xFF;
    if (genre == 0xFF) {
      genre = -1;
    }
    if (bytes[TRACK_MARKER_OFFSET] != 0) {
      comment =
          BufferTools.trimStringRight(
              BufferTools.byteBufferToString(bytes, COMMENT_OFFSET, COMMENT_LENGTH_V1_0));
      track = null;
    } else {
      comment =
          BufferTools.trimStringRight(
              BufferTools.byteBufferToString(bytes, COMMENT_OFFSET, COMMENT_LENGTH_V1_1));
      // An unsigned byte, like the genre. Read signed, tracks 128 to 255 came out negative.
      int trackInt = bytes[TRACK_OFFSET] & 0xFF;
      if (trackInt == 0) {
        track = "";
      } else {
        track = Integer.toString(trackInt);
      }
    }
  }

  private void sanityCheckTag(byte[] bytes) throws NoSuchTagException {
    if (bytes.length != TAG_LENGTH) {
      throw new NoSuchTagException("Buffer length wrong");
    }
    if (!TAG.equals(BufferTools.byteBufferToString(bytes, 0, TAG.length()))) {
      throw new NoSuchTagException();
    }
  }

  /**
   * Serialises the tag.
   *
   * @return a new {@link #TAG_LENGTH}-byte array, zero filled where fields are absent
   */
  public byte[] toBytes() {
    byte[] bytes = new byte[TAG_LENGTH];
    packTag(bytes);
    return bytes;
  }

  /**
   * Serialises the tag into a caller-supplied array.
   *
   * @param bytes destination of at least {@link #TAG_LENGTH} bytes; it is cleared first
   */
  public void toBytes(byte[] bytes) {
    packTag(bytes);
  }

  /**
   * Writes the tag into {@code bytes} after zero-filling it. Text longer than a field is cut to the
   * field size; the track is only written when it is non-null, and then the comment is limited to
   * 28 bytes (v1.1 layout); a non-numeric track writes no track byte.
   *
   * @param bytes destination of at least {@link #TAG_LENGTH} bytes
   */
  public void packTag(byte[] bytes) {
    Arrays.fill(bytes, (byte) 0);
    BufferTools.stringIntoByteBuffer(TAG, 0, 3, bytes, 0);
    packField(bytes, title, TITLE_LENGTH, TITLE_OFFSET);
    packField(bytes, artist, ARTIST_LENGTH, ARTIST_OFFSET);
    packField(bytes, album, ALBUM_LENGTH, ALBUM_OFFSET);
    packField(bytes, year, YEAR_LENGTH, YEAR_OFFSET);
    if (genre < 128) {
      bytes[GENRE_OFFSET] = (byte) genre;
    } else {
      bytes[GENRE_OFFSET] = (byte) (genre - 256);
    }
    if (track == null) {
      packField(bytes, comment, COMMENT_LENGTH_V1_0, COMMENT_OFFSET);
    } else {
      packField(bytes, comment, COMMENT_LENGTH_V1_1, COMMENT_OFFSET);
      String trackTemp = numericsOnly(track);
      if (trackTemp.length() > 0) {
        int trackInt = Integer.parseInt(trackTemp);
        if (trackInt < 128) {
          bytes[TRACK_OFFSET] = (byte) trackInt;
        } else {
          bytes[TRACK_OFFSET] = (byte) (trackInt - 256);
        }
      }
    }
  }

  private void packField(byte[] bytes, String value, int maxLength, int offset) {
    if (value != null) {
      BufferTools.stringIntoByteBuffer(
          value, 0, Math.min(value.length(), maxLength), bytes, offset);
    }
  }

  private String numericsOnly(String s) {
    StringBuilder stringBuffer = new StringBuilder();
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch >= '0' && ch <= '9') {
        stringBuffer.append(ch);
      } else {
        break;
      }
    }
    return stringBuffer.toString();
  }

  /**
   * Returns {@code "0"} when the tag has no track number (v1.0, 30-byte comment) and {@code "1"}
   * when it has one (v1.1).
   */
  public String getVersion() {
    if (track == null) {
      return VERSION_0;
    } else {
      return VERSION_1;
    }
  }

  /**
   * Returns the track number, an empty string when a v1.1 tag stores track 0, or {@code null} for a
   * v1.0 tag.
   */
  public String getTrack() {
    return track;
  }

  /**
   * Sets the track; a non-null value makes this a v1.1 tag.
   *
   * @param track digits of the track number (0 to 255 fit); only its leading digits are written,
   *     and {@code null} turns the tag back into v1.0
   */
  public void setTrack(String track) {
    this.track = track;
  }

  /**
   * Returns the artist with trailing spaces and control characters removed, or {@code null} if
   * never set.
   */
  public String getArtist() {
    return artist;
  }

  /**
   * Sets the artist.
   *
   * @param artist at most 30 characters are written
   */
  public void setArtist(String artist) {
    this.artist = artist;
  }

  /**
   * Returns the title with trailing spaces and control characters removed, or {@code null} if never
   * set.
   */
  public String getTitle() {
    return title;
  }

  /**
   * Sets the title.
   *
   * @param title at most 30 characters are written
   */
  public void setTitle(String title) {
    this.title = title;
  }

  /**
   * Returns the album with trailing spaces and control characters removed, or {@code null} if never
   * set.
   */
  public String getAlbum() {
    return album;
  }

  /**
   * Sets the album.
   *
   * @param album at most 30 characters are written
   */
  public void setAlbum(String album) {
    this.album = album;
  }

  /** Returns the 4-character year text, or {@code null} if never set. */
  public String getYear() {
    return year;
  }

  /**
   * Sets the year.
   *
   * @param year at most 4 characters are written
   */
  public void setYear(String year) {
    this.year = year;
  }

  /**
   * Returns the genre index into {@link ID3v1Genres#GENRES}, or {@code -1} when unset or when the
   * stored byte is 0xFF.
   */
  public int getGenre() {
    return genre;
  }

  /**
   * Sets the genre.
   *
   * @param genre index 0 to 255 written as one byte; use {@code -1} for none (stored as 0xFF)
   */
  public void setGenre(int genre) {
    this.genre = genre;
  }

  /**
   * Returns the name of the genre, or {@code "Unknown"} when the index is {@code -1} or past the
   * end of {@link ID3v1Genres#GENRES}.
   */
  public String getGenreDescription() {
    try {
      return ID3v1Genres.GENRES[genre];
    } catch (ArrayIndexOutOfBoundsException e) {
      return "Unknown";
    }
  }

  /**
   * Returns the comment (28 characters in a v1.1 tag, 30 in v1.0) without trailing spaces, or
   * {@code null} if never set.
   */
  public String getComment() {
    return comment;
  }

  /**
   * Sets the comment.
   *
   * @param comment at most 30 characters (28 when the tag has a track) are written
   */
  public void setComment(String comment) {
    this.comment = comment;
  }

  /**
   * Two tags are equal when their genre, track, artist, title, album, year and comment are equal.
   */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v1Tag)) return false;
    if (super.equals(obj)) return true;
    ID3v1Tag other = (ID3v1Tag) obj;
    if (genre != other.genre) return false;
    if (track == null) {
      if (other.track != null) return false;
    } else if (other.track == null) return false;
    else if (!track.equals(other.track)) return false;
    if (artist == null) {
      if (other.artist != null) return false;
    } else if (other.artist == null) return false;
    else if (!artist.equals(other.artist)) return false;
    if (title == null) {
      if (other.title != null) return false;
    } else if (other.title == null) return false;
    else if (!title.equals(other.title)) return false;
    if (album == null) {
      if (other.album != null) return false;
    } else if (other.album == null) return false;
    else if (!album.equals(other.album)) return false;
    if (year == null) {
      if (other.year != null) return false;
    } else if (other.year == null) return false;
    else if (!year.equals(other.year)) return false;
    if (comment == null) {
      if (other.comment != null) return false;
    } else if (other.comment == null) return false;
    else if (!comment.equals(other.comment)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    return Objects.hash(genre, track, artist, title, album, year, comment);
  }
}
