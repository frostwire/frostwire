package com.frostwire.mp3;

import java.util.Objects;

/**
 * Payload of an ID3v2 comment frame ({@code COMM}): an encoding byte, a 3-letter language code, a
 * short description with its terminator, then the comment text.
 */
public class ID3v2CommentFrameData extends AbstractID3v2FrameData {
  private static final String DEFAULT_LANGUAGE = "eng";
  private String language;
  private EncodedText description;
  private EncodedText comment;

  /**
   * Creates empty comment data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   */
  public ID3v2CommentFrameData(boolean unsynchronisation) {
    super(unsynchronisation);
  }

  /**
   * Creates comment data from values.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param language 3-letter language code; null is written as {@code eng}
   * @param description short description; may be null
   * @param comment the comment text; may be null
   */
  public ID3v2CommentFrameData(
      boolean unsynchronisation, String language, EncodedText description, EncodedText comment) {
    super(unsynchronisation);
    this.language = language;
    this.description = description;
    this.comment = comment;
  }

  /**
   * Parses comment data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param bytes the frame payload
   * @throws InvalidDataException when the payload is truncated, the encoding byte is not 0 to 3 or
   *     the description has no terminator
   */
  public ID3v2CommentFrameData(boolean unsynchronisation, byte[] bytes)
      throws InvalidDataException {
    super(unsynchronisation);
    synchroniseAndUnpackFrameData(bytes);
  }

  /**
   * Reads language, description and comment, which ends at its terminator or the end of the
   * payload.
   *
   * @param bytes the payload
   * @throws InvalidDataException when the payload is truncated, the encoding is invalid or the
   *     description is not terminated
   */
  protected void unpackFrameData(byte[] bytes) throws InvalidDataException {
    byte encoding = EncodedText.checkTextEncoding(bytes[0]);
    language = BufferTools.byteBufferToString(bytes, 1, 3);
    int marker = BufferTools.indexOfRequiredTerminator(bytes, 4, encoding);
    description = new EncodedText(encoding, BufferTools.copyBuffer(bytes, 4, marker - 4));
    int start = marker + BufferTools.terminatorLength(encoding);
    int end = BufferTools.indexOfTerminator(bytes, start, encoding);
    comment = new EncodedText(encoding, BufferTools.copyBuffer(bytes, start, end - start));
  }

  /**
   * Writes the payload; a missing language is written as {@code eng}, a longer one is cut to 3
   * characters and a shorter one padded with spaces.
   */
  protected byte[] packFrameData() {
    byte[] bytes = new byte[getLength()];
    if (comment != null) bytes[0] = comment.getTextEncoding();
    else bytes[0] = 0;
    String langPadded;
    if (language == null) {
      langPadded = DEFAULT_LANGUAGE;
    } else if (language.length() > 3) {
      langPadded = language.substring(0, 3);
    } else {
      langPadded = BufferTools.padStringRight(language, 3, ' ');
    }
    BufferTools.stringIntoByteBuffer(langPadded, 0, 3, bytes, 1);
    int descriptionLength = 0;
    if (description != null && description.toBytes().length > 0) {
      descriptionLength = description.toBytes().length;
      BufferTools.copyIntoByteBuffer(description.toBytes(), 0, descriptionLength, bytes, 4);
    }
    // The terminator, one or two zero bytes, is already zero in the new array.
    int terminatorLength = BufferTools.terminatorLength(bytes[0]);
    if (comment != null && comment.toBytes().length > 0) {
      BufferTools.copyIntoByteBuffer(
          comment.toBytes(),
          0,
          comment.toBytes().length,
          bytes,
          descriptionLength + 4 + terminatorLength);
    }
    return bytes;
  }

  /** Returns the payload size: encoding byte, language, description, terminator and comment. */
  protected int getLength() {
    int length = 4 + BufferTools.terminatorLength(comment != null ? comment.getTextEncoding() : 0);
    if (description != null) length += description.toBytes().length;
    if (comment != null) length += comment.toBytes().length;
    return length;
  }

  /**
   * Returns the language code, normally 3 letters such as {@code eng}; {@code null} when not set.
   */
  public String getLanguage() {
    return language;
  }

  /**
   * Replaces the language.
   *
   * @param language ISO-639-2 code; written as {@code eng} when null
   */
  public void setLanguage(String language) {
    this.language = language;
  }

  /** Returns the comment text, or {@code null} when not set. */
  public EncodedText getComment() {
    return comment;
  }

  /**
   * Replaces the comment text.
   *
   * @param comment the new comment; may be null
   */
  public void setComment(EncodedText comment) {
    this.comment = comment;
  }

  /**
   * Returns the short description of the comment ({@code iTunNORM} for the iTunes normalisation
   * data), or {@code null} when not set.
   */
  public EncodedText getDescription() {
    return description;
  }

  /**
   * Replaces the description.
   *
   * @param description the new description; may be null
   */
  public void setDescription(EncodedText description) {
    this.description = description;
  }

  /** Equal when the base fields, language, description and comment are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2CommentFrameData)) return false;
    if (!super.equals(obj)) return false;
    ID3v2CommentFrameData other = (ID3v2CommentFrameData) obj;
    if (language == null) {
      if (other.language != null) return false;
    } else if (other.language == null) return false;
    else if (!language.equals(other.language)) return false;
    if (description == null) {
      if (other.description != null) return false;
    } else if (other.description == null) return false;
    else if (!description.equals(other.description)) return false;
    if (comment == null) {
      if (other.comment != null) return false;
    } else if (other.comment == null) return false;
    else if (!comment.equals(other.comment)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    return 31 * super.hashCode() + Objects.hash(language, description, comment);
  }
}
