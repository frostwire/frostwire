package com.frostwire.mp3;

import java.util.Arrays;
import java.util.Objects;

/**
 * Payload of an ID3v2 attached picture frame ({@code APIC}): an encoding byte, the MIME type
 * (ISO-8859-1, zero terminated), a picture type byte, a description in the frame's encoding with
 * its terminator, then the image bytes.
 */
public class ID3v2PictureFrameData extends AbstractID3v2FrameData {
  /** MIME type of the image, such as {@code image/jpeg}. */
  protected String mimeType;

  /** Picture type byte of the ID3v2 specification; 3 means front cover. */
  protected byte pictureType;

  /** Description of the picture; {@code null} when absent. */
  protected EncodedText description;

  /** The image file bytes. */
  protected byte[] imageData;

  /**
   * Creates empty picture data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   */
  public ID3v2PictureFrameData(boolean unsynchronisation) {
    super(unsynchronisation);
  }

  /**
   * Creates picture data from values.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param mimeType MIME type of the image, such as {@code image/jpeg}
   * @param pictureType picture type byte, 3 meaning front cover
   * @param description picture description; may be null
   * @param imageData the image file bytes
   */
  public ID3v2PictureFrameData(
      boolean unsynchronisation,
      String mimeType,
      byte pictureType,
      EncodedText description,
      byte[] imageData) {
    super(unsynchronisation);
    this.mimeType = mimeType;
    this.pictureType = pictureType;
    this.description = description;
    this.imageData = imageData;
  }

  /**
   * Parses picture data.
   *
   * @param unsynchronisation whether the frame bytes are unsynchronised
   * @param bytes the frame payload
   * @throws InvalidDataException when the payload is truncated, the encoding byte is not 0 to 3 or
   *     the description has no terminator
   */
  public ID3v2PictureFrameData(boolean unsynchronisation, byte[] bytes)
      throws InvalidDataException {
    super(unsynchronisation);
    synchroniseAndUnpackFrameData(bytes);
  }

  /**
   * Reads MIME type, picture type, description and image bytes.
   *
   * @param bytes the payload
   * @throws InvalidDataException when the payload is truncated or the encoding byte is invalid
   */
  protected void unpackFrameData(byte[] bytes) throws InvalidDataException {
    int marker;
    for (marker = 1; marker < bytes.length; marker++) {
      if (bytes[marker] == 0) break;
    }
    mimeType = BufferTools.byteBufferToString(bytes, 1, marker - 1);
    pictureType = bytes[marker + 1];
    marker += 2;
    byte encoding = EncodedText.checkTextEncoding(bytes[0]);
    int marker2 = BufferTools.indexOfRequiredTerminator(bytes, marker, encoding);
    description =
        new EncodedText(encoding, BufferTools.copyBuffer(bytes, marker, marker2 - marker));
    int imageStart = marker2 + BufferTools.terminatorLength(encoding);
    imageData = BufferTools.copyBuffer(bytes, imageStart, bytes.length - imageStart);
  }

  /** Writes the payload in the layout described for the class. */
  protected byte[] packFrameData() {
    byte[] bytes = new byte[getLength()];
    if (description != null) bytes[0] = description.getTextEncoding();
    else bytes[0] = 0;
    int mimeTypeLength = 0;
    if (mimeType != null && mimeType.length() > 0) {
      mimeTypeLength = mimeType.length();
      BufferTools.stringIntoByteBuffer(mimeType, 0, mimeTypeLength, bytes, 1);
    }
    bytes[mimeTypeLength + 1] = 0;
    bytes[mimeTypeLength + 2] = pictureType;
    int descriptionLength = 0;
    if (description != null && description.toBytes().length > 0) {
      descriptionLength = description.toBytes().length;
      BufferTools.copyIntoByteBuffer(
          description.toBytes(), 0, descriptionLength, bytes, mimeTypeLength + 3);
    }
    // The terminator, one or two zero bytes, is already zero in the new array.
    int terminatorLength = BufferTools.terminatorLength(bytes[0]);
    if (imageData != null && imageData.length > 0) {
      BufferTools.copyIntoByteBuffer(
          imageData,
          0,
          imageData.length,
          bytes,
          mimeTypeLength + descriptionLength + 3 + terminatorLength);
    }
    return bytes;
  }

  /**
   * Returns the payload size: the fixed bytes, the MIME type, description, terminator and image
   * lengths.
   */
  protected int getLength() {
    int length =
        3 + BufferTools.terminatorLength(description != null ? description.getTextEncoding() : 0);
    if (mimeType != null) length += mimeType.length();
    if (description != null) length += description.toBytes().length;
    if (imageData != null) length += imageData.length;
    return length;
  }

  /** Returns the image MIME type, or {@code null} when not set. */
  public String getMimeType() {
    return mimeType;
  }

  /**
   * Replaces the MIME type.
   *
   * @param mimeType for example {@code image/png}
   */
  public void setMimeType(String mimeType) {
    this.mimeType = mimeType;
  }

  /** Returns the picture type byte; 3 is front cover. */
  public byte getPictureType() {
    return pictureType;
  }

  /**
   * Replaces the picture type.
   *
   * @param pictureType picture type byte of the ID3v2 specification
   */
  public void setPictureType(byte pictureType) {
    this.pictureType = pictureType;
  }

  /** Returns the picture description, or {@code null} when none was set. */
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

  /** Returns the image bytes, not a copy; {@code null} when not set. */
  public byte[] getImageData() {
    return imageData;
  }

  /**
   * Replaces the image.
   *
   * @param imageData the image file bytes
   */
  public void setImageData(byte[] imageData) {
    this.imageData = imageData;
  }

  /** Equal when the base fields, picture type, MIME type, description and image bytes are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2PictureFrameData)) return false;
    if (!super.equals(obj)) return false;
    ID3v2PictureFrameData other = (ID3v2PictureFrameData) obj;
    if (pictureType != other.pictureType) return false;
    if (mimeType == null) {
      if (other.mimeType != null) return false;
    } else if (other.mimeType == null) return false;
    else if (!mimeType.equals(other.mimeType)) return false;
    if (description == null) {
      if (other.description != null) return false;
    } else if (other.description == null) return false;
    else if (!description.equals(other.description)) return false;
    if (imageData == null) {
      if (other.imageData != null) return false;
    } else if (other.imageData == null) return false;
    else if (!Arrays.equals(imageData, other.imageData)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    int result = Objects.hash(super.hashCode(), pictureType, mimeType, description);
    return 31 * result + Arrays.hashCode(imageData);
  }
}
