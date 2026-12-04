package com.frostwire.mp3;

/**
 * An ID3v2.2 tag, whose frames have 3-character IDs and 6-byte headers. Flags: unsynchronisation
 * and compression. Some files use a different 6-byte frame layout flagged as obsolete; see {@link
 * ID3v2TagFactory}.
 */
public class ID3v22Tag extends AbstractID3v2Tag {
  /** Version string of this tag, {@code "2.0"}. */
  public static final String VERSION = "2.0";

  /** Creates an empty ID3v2.2 tag. */
  public ID3v22Tag() {
    super();
    version = VERSION;
  }

  /**
   * Parses a tag.
   *
   * @param buffer the tag bytes, starting with the 10-byte {@code ID3} header
   * @throws NoSuchTagException when the buffer is too short or has no {@code ID3} marker
   * @throws UnsupportedTagException when the version is not supported by this class's family
   * @throws InvalidDataException when the tag is truncated or malformed
   */
  public ID3v22Tag(byte[] buffer)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    super(buffer);
  }

  /**
   * Parses a tag, choosing between the regular and the obsolete frame layout.
   *
   * @param buffer the tag bytes, starting with the 10-byte {@code ID3} header
   * @param obseleteFormat {@code true} to parse frames with 3-character IDs and 6-byte headers
   * @throws NoSuchTagException when the buffer is too short or has no {@code ID3} marker
   * @throws UnsupportedTagException when the version is not supported
   * @throws InvalidDataException when the tag is truncated or malformed
   */
  public ID3v22Tag(byte[] buffer, boolean obseleteFormat)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    super(buffer, obseleteFormat);
  }

  /**
   * Reads the unsynchronisation (bit 7) and compression (bit 6) bits of the header flags byte.
   *
   * @param bytes the tag bytes
   */
  protected void unpackFlags(byte[] bytes) {
    unsynchronisation = BufferTools.checkBit(bytes[FLAGS_OFFSET], UNSYNCHRONISATION_BIT);
    compression = BufferTools.checkBit(bytes[FLAGS_OFFSET], COMPRESSION_BIT);
  }

  /**
   * Writes the same two flag bits that {@link #unpackFlags(byte[])} reads.
   *
   * @param bytes destination holding the tag
   * @param offset index where the tag header starts
   */
  protected void packFlags(byte[] bytes, int offset) {
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], UNSYNCHRONISATION_BIT, unsynchronisation);
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], COMPRESSION_BIT, compression);
  }
}
