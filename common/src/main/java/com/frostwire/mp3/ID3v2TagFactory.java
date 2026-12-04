package com.frostwire.mp3;

/**
 * Creates the right {@link AbstractID3v2Tag} subclass for a buffer by reading the major version in
 * its header.
 */
public class ID3v2TagFactory {
  /**
   * Parses a tag, choosing the class by its version (2, 3 or 4). A v2.2 tag that yields no frames
   * is parsed again with the obsolete frame layout.
   *
   * @param bytes the tag bytes starting with the {@code ID3} header
   * @return the parsed tag
   * @throws NoSuchTagException when the buffer is too short or has no {@code ID3} marker
   * @throws UnsupportedTagException when the major version is not 2, 3 or 4
   * @throws InvalidDataException when the tag is malformed
   */
  public static AbstractID3v2Tag createTag(byte[] bytes)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    sanityCheckTag(bytes);
    int majorVersion = bytes[AbstractID3v2Tag.MAJOR_VERSION_OFFSET];
    switch (majorVersion) {
      case 2:
        return createID3v22Tag(bytes);
      case 3:
        return new ID3v23Tag(bytes);
      case 4:
        return new ID3v24Tag(bytes);
    }
    throw new UnsupportedTagException("Tag version not supported");
  }

  private static AbstractID3v2Tag createID3v22Tag(byte[] bytes)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    ID3v22Tag tag = new ID3v22Tag(bytes);
    if (tag.getFrameSets().size() == 0) {
      tag = new ID3v22Tag(bytes, true);
    }
    return tag;
  }

  /**
   * Checks the 10-byte header basics: length, the {@code ID3} marker and the major version.
   *
   * @param bytes the tag bytes
   * @throws NoSuchTagException when the buffer is shorter than a header or has no {@code ID3}
   *     marker
   * @throws UnsupportedTagException when the major version is not 2, 3 or 4
   */
  public static void sanityCheckTag(byte[] bytes)
      throws NoSuchTagException, UnsupportedTagException {
    if (bytes.length < AbstractID3v2Tag.HEADER_LENGTH) {
      throw new NoSuchTagException("Buffer too short");
    }
    if (!AbstractID3v2Tag.TAG.equals(
        BufferTools.byteBufferToString(bytes, 0, AbstractID3v2Tag.TAG.length()))) {
      throw new NoSuchTagException();
    }
    int majorVersion = bytes[AbstractID3v2Tag.MAJOR_VERSION_OFFSET];
    if (majorVersion != 2 && majorVersion != 3 && majorVersion != 4) {
      int minorVersion = bytes[AbstractID3v2Tag.MINOR_VERSION_OFFSET];
      throw new UnsupportedTagException(
          "Unsupported version 2." + majorVersion + "." + minorVersion);
    }
  }
}
