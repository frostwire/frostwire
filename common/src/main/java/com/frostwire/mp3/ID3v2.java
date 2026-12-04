package com.frostwire.mp3;

import java.util.Map;

/**
 * An ID3v2 tag (versions 2.2, 2.3 and 2.4): the {@link ID3v1} fields plus the extra frames, header
 * options and raw frame access that ID3v2 offers. Setters of text fields ignore {@code null} and
 * empty values in the implementation.
 */
public interface ID3v2 extends ID3v1 {
  /** Returns whether {@link #getLength()} includes a block of zero padding after the frames. */
  boolean getPadding();

  /**
   * Turns the padding block on or off, which changes the tag size.
   *
   * @param padding {@code true} to reserve padding after the frames
   */
  void setPadding(boolean padding);

  /** Returns whether the tag ends with a 10-byte {@code 3DI} footer (ID3v2.4). */
  boolean hasFooter();

  /**
   * Adds or removes the footer, which changes the tag size.
   *
   * @param footer {@code true} to write a footer
   */
  void setFooter(boolean footer);

  /** Returns whether the tag-level unsynchronisation flag is set. */
  boolean hasUnsynchronisation();

  /**
   * Sets the unsynchronisation flag.
   *
   * @param unsynchronisation {@code true} to mark the tag as unsynchronised
   */
  void setUnsynchronisation(boolean unsynchronisation);

  /**
   * Returns the composer (frame {@code TCOM}, {@code TCM} in v2.2), or {@code null} when absent.
   */
  String getComposer();

  /**
   * Sets the composer.
   *
   * @param composer the composer name
   */
  void setComposer(String composer);

  /**
   * Returns the original artist (frame {@code TOPE}, {@code TOA} in v2.2), or {@code null} when
   * absent.
   */
  String getOriginalArtist();

  /**
   * Sets the original artist.
   *
   * @param originalArtist the original artist name
   */
  void setOriginalArtist(String originalArtist);

  /**
   * Returns the copyright message (frame {@code TCOP}, {@code TCR} in v2.2), or {@code null} when
   * absent.
   */
  String getCopyright();

  /**
   * Sets the copyright message.
   *
   * @param copyright the copyright text
   */
  void setCopyright(String copyright);

  /**
   * Returns the user-defined URL (frame {@code WXXX}, {@code WXX} in v2.2), or {@code null} when
   * absent.
   */
  String getUrl();

  /**
   * Sets the user-defined URL.
   *
   * @param url the URL text
   */
  void setUrl(String url);

  /**
   * Returns the encoding software (frame {@code TENC}, {@code TEN} in v2.2), or {@code null} when
   * absent.
   */
  String getEncoder();

  /**
   * Sets the encoding software.
   *
   * @param encoder the encoder name
   */
  void setEncoder(String encoder);

  /**
   * Returns the bytes of the embedded picture (frame {@code APIC}, {@code PIC} in v2.2), or {@code
   * null} when absent.
   */
  byte[] getAlbumImage();

  /**
   * Sets the embedded album picture, replacing the existing one.
   *
   * @param albumImage the picture file bytes
   * @param mimeType the picture's MIME type, such as {@code image/jpeg}
   */
  void setAlbumImage(byte[] albumImage, String mimeType);

  /** Returns the MIME type of the embedded picture, or {@code null} when there is none. */
  String getAlbumImageMimeType();

  /**
   * Returns the iTunes normalisation comment: the {@code COMM} frame whose description is {@code
   * iTunNORM}, or {@code null}.
   */
  String getItunesComment();

  /**
   * Sets the iTunes normalisation comment, replacing only that comment frame.
   *
   * @param itunesComment the comment text
   */
  void setItunesComment(String itunesComment);

  /**
   * Returns the tag size in bytes as stored in the header: frames, extended header and padding, but
   * not the 10-byte header or footer.
   */
  int getDataLength();

  /** Returns the full size in bytes the tag occupies in a file: data plus header plus footer. */
  int getLength();

  /**
   * Returns whether the tag uses the obsolete ID3v2.2 frame layout, with 3-character frame IDs and
   * 6-byte frame headers.
   */
  boolean getObseleteFormat();

  /** Returns the tag's frames grouped by frame ID, in ID order. The live map, not a copy. */
  Map<String, ID3v2FrameSet> getFrameSets();

  /**
   * Removes all frames with a given ID.
   *
   * @param id the frame ID, such as {@code APIC}
   */
  void clearFrameSet(String id);
}
