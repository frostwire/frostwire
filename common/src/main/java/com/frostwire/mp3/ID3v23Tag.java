package com.frostwire.mp3;

/**
 * An ID3v2.3 tag. Flags: unsynchronisation, extended header and experimental; frame sizes are plain
 * big-endian integers.
 */
public class ID3v23Tag extends AbstractID3v2Tag {
  /** Version string of this tag, {@code "3.0"}. */
  public static final String VERSION = "3.0";

  /** Creates an empty ID3v2.3 tag. */
  public ID3v23Tag() {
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
  public ID3v23Tag(byte[] buffer)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    super(buffer);
  }

  /**
   * Reads the unsynchronisation (bit 7), extended header (6) and experimental (5) bits of the
   * header flags byte.
   *
   * @param buffer the tag bytes
   */
  protected void unpackFlags(byte[] buffer) {
    unsynchronisation = BufferTools.checkBit(buffer[FLAGS_OFFSET], UNSYNCHRONISATION_BIT);
    extendedHeader = BufferTools.checkBit(buffer[FLAGS_OFFSET], EXTENDED_HEADER_BIT);
    experimental = BufferTools.checkBit(buffer[FLAGS_OFFSET], EXPERIMENTAL_BIT);
  }

  /**
   * Writes the same three flag bits that {@link #unpackFlags(byte[])} reads.
   *
   * @param bytes destination holding the tag
   * @param offset index where the tag header starts
   */
  protected void packFlags(byte[] bytes, int offset) {
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], UNSYNCHRONISATION_BIT, unsynchronisation);
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], EXTENDED_HEADER_BIT, extendedHeader);
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], EXPERIMENTAL_BIT, experimental);
  }
}
