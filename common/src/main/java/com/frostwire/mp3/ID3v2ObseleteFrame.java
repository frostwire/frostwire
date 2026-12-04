package com.frostwire.mp3;

/**
 * A frame of the obsolete ID3v2.2 layout: 3-character ID, 3-byte big-endian data size, no flags
 * (6-byte header). It can be read but not written back.
 */
public class ID3v2ObseleteFrame extends ID3v2Frame {
  /** Index of the 3-byte data size within the 6-byte frame header. */
  protected static final int DATA_LENGTH_OFFSET = 3;

  private static final int HEADER_LENGTH = 6;
  private static final int ID_OFFSET = 0;
  private static final int ID_LENGTH = 3;

  /**
   * Parses a frame.
   *
   * @param buffer the tag bytes
   * @param offset index of the frame header
   * @throws InvalidDataException when the header or data run past the end of the buffer or the ID
   *     has invalid characters
   */
  public ID3v2ObseleteFrame(byte[] buffer, int offset) throws InvalidDataException {
    super(buffer, offset);
  }

  /**
   * Creates a frame object from a payload; it cannot be packed.
   *
   * @param id three-character frame ID
   * @param data the payload
   */
  public ID3v2ObseleteFrame(String id, byte[] data) {
    super(id, data);
  }

  /**
   * Reads the 3-character ID and the 3-byte size.
   *
   * @param buffer the tag bytes
   * @param offset index of the frame header
   * @return the index where the payload starts
   */
  protected int unpackHeader(byte[] buffer, int offset) {
    id = BufferTools.byteBufferToString(buffer, offset + ID_OFFSET, ID_LENGTH);
    unpackDataLength(buffer, offset);
    return offset + HEADER_LENGTH;
  }

  /**
   * Reads the size from three big-endian bytes at byte 3 of the header.
   *
   * @param buffer the tag bytes
   * @param offset index of the frame header
   */
  protected void unpackDataLength(byte[] buffer, int offset) {
    dataLength =
        BufferTools.unpackInteger(
            (byte) 0,
            buffer[offset + DATA_LENGTH_OFFSET],
            buffer[offset + DATA_LENGTH_OFFSET + 1],
            buffer[offset + DATA_LENGTH_OFFSET + 2]);
  }

  /**
   * Always fails, because writing this layout is not supported.
   *
   * @throws NotSupportedException always
   */
  public void packFrame(byte[] bytes, int offset) throws NotSupportedException {
    throw (new NotSupportedException("Packing Obselete frames is not supported"));
  }

  /** Returns the payload size plus the 6-byte header. */
  public int getLength() {
    return dataLength + HEADER_LENGTH;
  }

  @Override
  protected int getHeaderLength() {
    return HEADER_LENGTH;
  }
}
