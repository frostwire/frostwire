package com.frostwire.mp3;

import java.util.Objects;

/**
 * Payload of an ID3v2 user-defined URL link frame ({@code WXXX}): an encoding byte, a description
 * in that encoding, its terminator, then the URL in ISO-8859-1.
 */
public class ID3v2UrlFrameData extends AbstractID3v2FrameData {
  /** The URL; {@code null} until set or parsed. */
  protected String url;

  /** Description of the link; {@code null} when absent. */
  protected EncodedText description;

  /**
   * Creates empty URL data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   */
  public ID3v2UrlFrameData(boolean unsynchronisation) {
    super(unsynchronisation);
  }

  /**
   * Creates URL data from values.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param description the link description; may be null
   * @param url the URL; may be null
   */
  public ID3v2UrlFrameData(boolean unsynchronisation, EncodedText description, String url) {
    super(unsynchronisation);
    this.description = description;
    this.url = url;
  }

  /**
   * Parses URL data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param bytes the frame payload
   * @throws InvalidDataException when the encoding byte is not 0 to 3 or the description has no
   *     terminator
   */
  public ID3v2UrlFrameData(boolean unsynchronisation, byte[] bytes) throws InvalidDataException {
    super(unsynchronisation);
    synchroniseAndUnpackFrameData(bytes);
  }

  /**
   * Reads the description, then the URL up to the next zero byte or the end of the payload.
   *
   * @param bytes the payload
   * @throws InvalidDataException when the encoding byte is invalid or the description is not
   *     terminated
   */
  protected void unpackFrameData(byte[] bytes) throws InvalidDataException {
    byte encoding = EncodedText.checkTextEncoding(bytes[0]);
    int marker = BufferTools.indexOfRequiredTerminator(bytes, 1, encoding);
    description = new EncodedText(encoding, BufferTools.copyBuffer(bytes, 1, marker - 1));
    // The URL itself is always ISO-8859-1, ended by a single zero byte or the frame's end.
    marker += BufferTools.terminatorLength(encoding) - 1;
    int length = 0;
    for (int i = marker + 1; i < bytes.length; i++) {
      if (bytes[i] == 0) break;
      length++;
    }
    url = BufferTools.byteBufferToString(bytes, marker + 1, length);
  }

  /** Writes encoding byte, description, terminator and URL. */
  protected byte[] packFrameData() {
    byte[] bytes = new byte[getLength()];
    if (description != null) bytes[0] = description.getTextEncoding();
    else bytes[0] = 0;
    int descriptionLength = 0;
    if (description != null && description.toBytes().length > 0) {
      descriptionLength = description.toBytes().length;
      BufferTools.copyIntoByteBuffer(description.toBytes(), 0, descriptionLength, bytes, 1);
    }
    // The terminator, one or two zero bytes, is already zero in the new array.
    int terminatorLength = BufferTools.terminatorLength(bytes[0]);
    if (url != null && url.length() > 0) {
      BufferTools.stringIntoByteBuffer(
          url, 0, url.length(), bytes, descriptionLength + 1 + terminatorLength);
    }
    return bytes;
  }

  /**
   * Returns the encoding byte, the description bytes, the terminator (one or two bytes by encoding)
   * and the URL length.
   */
  protected int getLength() {
    int length =
        1 + BufferTools.terminatorLength(description != null ? description.getTextEncoding() : 0);
    if (description != null) length += description.toBytes().length;
    if (url != null) length += url.length();
    return length;
  }

  /** Returns the link description, or {@code null} when none was set. */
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

  /** Returns the URL, or {@code null} when none was set. */
  public String getUrl() {
    return url;
  }

  /**
   * Replaces the URL.
   *
   * @param url the new URL; may be null
   */
  public void setUrl(String url) {
    this.url = url;
  }

  /** Equal when the base fields, URL and description are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2UrlFrameData)) return false;
    if (!super.equals(obj)) return false;
    ID3v2UrlFrameData other = (ID3v2UrlFrameData) obj;
    if (url == null) {
      if (other.url != null) return false;
    } else if (other.url == null) return false;
    else if (!url.equals(other.url)) return false;
    if (description == null) {
      if (other.description != null) return false;
    } else if (other.description == null) return false;
    else if (!description.equals(other.description)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    return 31 * super.hashCode() + Objects.hash(url, description);
  }
}
