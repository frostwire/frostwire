package com.frostwire.mp3;

/** An ID3v2.4 frame: a 10-byte header with a synchsafe data size, followed by the payload. */
public class ID3v24Frame extends ID3v2Frame {
  /**
   * Parses a frame.
   *
   * @param buffer the tag bytes
   * @param offset index of the frame header
   * @throws InvalidDataException when the header or data run past the end of the buffer or the ID
   *     has invalid characters
   */
  public ID3v24Frame(byte[] buffer, int offset) throws InvalidDataException {
    super(buffer, offset);
  }

  /**
   * Creates a frame to be written.
   *
   * @param id four-character frame ID
   * @param data the payload
   */
  public ID3v24Frame(String id, byte[] data) {
    super(id, data);
  }

  /**
   * Reads the frame size as a synchsafe integer at byte 4 of the header.
   *
   * @param buffer the tag bytes
   * @param offset index of the frame header
   */
  protected void unpackDataLength(byte[] buffer, int offset) {
    dataLength =
        BufferTools.unpackSynchsafeInteger(
            buffer[offset + DATA_LENGTH_OFFSET],
            buffer[offset + DATA_LENGTH_OFFSET + 1],
            buffer[offset + DATA_LENGTH_OFFSET + 2],
            buffer[offset + DATA_LENGTH_OFFSET + 3]);
  }

  /** Returns the data size as a 4-byte synchsafe integer. */
  protected byte[] packDataLength() {
    return BufferTools.packSynchsafeInteger(dataLength);
  }

  /** Frames are equal when they are both v2.4 frames with equal contents. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v24Frame)) return false;
    return super.equals(obj);
  }
}
