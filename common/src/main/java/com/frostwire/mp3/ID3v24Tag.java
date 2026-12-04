package com.frostwire.mp3;

/**
 * An ID3v2.4 tag. Flags: unsynchronisation, extended header, experimental and footer; frame sizes
 * are synchsafe (see {@link ID3v24Frame}). Frames are individually unsynchronised when the tag is.
 */
public class ID3v24Tag extends AbstractID3v2Tag {
  /** Version string of this tag, {@code "4.0"}. */
  public static final String VERSION = "4.0";

  /** Creates an empty ID3v2.4 tag. */
  public ID3v24Tag() {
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
  public ID3v24Tag(byte[] buffer)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    super(buffer);
  }

  /**
   * Reads the unsynchronisation (bit 7), extended header (6), experimental (5) and footer (4) bits
   * of the header flags byte.
   *
   * @param buffer the tag bytes
   */
  protected void unpackFlags(byte[] buffer) {
    unsynchronisation = BufferTools.checkBit(buffer[FLAGS_OFFSET], UNSYNCHRONISATION_BIT);
    extendedHeader = BufferTools.checkBit(buffer[FLAGS_OFFSET], EXTENDED_HEADER_BIT);
    experimental = BufferTools.checkBit(buffer[FLAGS_OFFSET], EXPERIMENTAL_BIT);
    footer = BufferTools.checkBit(buffer[FLAGS_OFFSET], FOOTER_BIT);
  }

  /**
   * Writes the same four flag bits that {@link #unpackFlags(byte[])} reads.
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
    bytes[offset + FLAGS_OFFSET] =
        BufferTools.setBit(bytes[offset + FLAGS_OFFSET], FOOTER_BIT, footer);
  }

  /** Returns the tag's unsynchronisation flag, which new frame data inherits. */
  protected boolean useFrameUnsynchronisation() {
    return unsynchronisation;
  }

  /**
   * Parses a frame in the v2.4 layout.
   *
   * @param buffer the tag bytes
   * @param currentOffset index where the frame header starts
   * @throws InvalidDataException when the frame is malformed
   */
  protected ID3v2Frame createFrame(byte[] buffer, int currentOffset) throws InvalidDataException {
    return new ID3v24Frame(buffer, currentOffset);
  }

  /**
   * Builds a v2.4 frame for writing.
   *
   * @param id four-character frame ID
   * @param data the frame payload
   */
  protected ID3v2Frame createFrame(String id, byte[] data) {
    return new ID3v24Frame(id, data);
  }
}
