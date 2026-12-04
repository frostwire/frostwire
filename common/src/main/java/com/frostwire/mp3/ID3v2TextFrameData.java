package com.frostwire.mp3;

import java.util.Objects;

/**
 * Payload of an ID3v2 text information frame ({@code T***} such as {@code TIT2}, {@code TPE1},
 * {@code TALB}): one encoding byte followed by the text bytes.
 */
public class ID3v2TextFrameData extends AbstractID3v2FrameData {
  /** The text with its encoding; {@code null} until set or parsed. */
  protected EncodedText text;

  /**
   * Creates empty text data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   */
  public ID3v2TextFrameData(boolean unsynchronisation) {
    super(unsynchronisation);
  }

  /**
   * Creates text data from a value.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param text the text; may be null
   */
  public ID3v2TextFrameData(boolean unsynchronisation, EncodedText text) {
    super(unsynchronisation);
    this.text = text;
  }

  /**
   * Parses text data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param bytes the frame payload
   * @throws InvalidDataException when the payload is empty or truncated, or the encoding byte is
   *     not 0 to 3
   */
  public ID3v2TextFrameData(boolean unsynchronisation, byte[] bytes) throws InvalidDataException {
    super(unsynchronisation);
    synchroniseAndUnpackFrameData(bytes);
  }

  /**
   * Reads the encoding byte and takes the rest of the payload as the text bytes.
   *
   * @param bytes the payload
   * @throws InvalidDataException when the encoding byte is not 0 to 3
   */
  protected void unpackFrameData(byte[] bytes) throws InvalidDataException {
    text =
        new EncodedText(
            EncodedText.checkTextEncoding(bytes[0]),
            BufferTools.copyBuffer(bytes, 1, bytes.length - 1));
  }

  /** Writes the encoding byte (0 when there is no text) followed by the text bytes. */
  protected byte[] packFrameData() {
    byte[] bytes = new byte[getLength()];
    if (text != null) bytes[0] = text.getTextEncoding();
    else bytes[0] = 0;
    if (text != null && text.toBytes().length > 0) {
      BufferTools.copyIntoByteBuffer(text.toBytes(), 0, text.toBytes().length, bytes, 1);
    }
    return bytes;
  }

  /** Returns 1 for the encoding byte plus the length of the text bytes. */
  protected int getLength() {
    int length = 1;
    if (text != null) length += text.toBytes().length;
    return length;
  }

  /** Returns the text, or {@code null} when none was set or parsed. */
  public EncodedText getText() {
    return text;
  }

  /**
   * Replaces the text.
   *
   * @param text the new text; may be null
   */
  public void setText(EncodedText text) {
    this.text = text;
  }

  /** Equal when the base fields and the text are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2TextFrameData)) return false;
    if (!super.equals(obj)) return false;
    ID3v2TextFrameData other = (ID3v2TextFrameData) obj;
    if (text == null) {
      if (other.text != null) return false;
    } else if (other.text == null) return false;
    else if (!text.equals(other.text)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    return 31 * super.hashCode() + Objects.hashCode(text);
  }
}
