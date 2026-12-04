package com.frostwire.mp3;

/**
 * Picture data of an ID3v2.2 {@code PIC} frame. It differs from {@code APIC} in having a
 * 3-character image format ({@code JPG}, {@code PNG}) instead of a MIME type.
 */
public class ID3v2ObseletePictureFrameData extends ID3v2PictureFrameData {
  /**
   * Creates empty picture data.
   *
   * @param unsynchronisation whether the frame is unsynchronised
   */
  public ID3v2ObseletePictureFrameData(boolean unsynchronisation) {
    super(unsynchronisation);
  }

  /**
   * Creates picture data from values.
   *
   * @param unsynchronisation whether the frame is unsynchronised
   * @param mimeType MIME type of the image
   * @param pictureType picture type byte, 3 meaning front cover
   * @param description description text, may be null
   * @param imageData the image file bytes
   */
  public ID3v2ObseletePictureFrameData(
      boolean unsynchronisation,
      String mimeType,
      byte pictureType,
      EncodedText description,
      byte[] imageData) {
    super(unsynchronisation, mimeType, pictureType, description, imageData);
  }

  /**
   * Parses picture data.
   *
   * @param unsynchronisation whether the frame is unsynchronised
   * @param bytes the frame payload
   * @throws InvalidDataException when the payload is malformed
   */
  public ID3v2ObseletePictureFrameData(boolean unsynchronisation, byte[] bytes)
      throws InvalidDataException {
    super(unsynchronisation, bytes);
  }

  @Override
  protected void unpackFrameData(byte[] bytes) throws InvalidDataException {
    mimeType = "image/" + BufferTools.byteBufferToString(bytes, 1, 3).toLowerCase();
    pictureType = bytes[4];
    byte encoding = EncodedText.checkTextEncoding(bytes[0]);
    int marker = BufferTools.indexOfRequiredTerminator(bytes, 5, encoding);
    description = new EncodedText(encoding, BufferTools.copyBuffer(bytes, 5, marker - 5));
    int imageStart = marker + BufferTools.terminatorLength(encoding);
    imageData = BufferTools.copyBuffer(bytes, imageStart, bytes.length - imageStart);
  }
}
