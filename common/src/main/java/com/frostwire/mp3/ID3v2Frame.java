package com.frostwire.mp3;

import java.util.Arrays;
import java.util.Objects;

/**
 * A frame of an ID3v2.3 tag (and the base of the v2.4 and obsolete layouts): a 10-byte header with
 * a 4-character ID, a 4-byte size and two flag bytes, then the payload. Flag bits are read at the
 * positions the ID3v2.4 specification gives them. The payload is kept as raw bytes; {@code
 * ID3v2*FrameData} classes interpret it. Not thread-safe.
 */
public class ID3v2Frame {
  /** Index of the 4-byte data size within the 10-byte frame header. */
  protected static final int DATA_LENGTH_OFFSET = 4;

  private static final int HEADER_LENGTH = 10;
  private static final int ID_OFFSET = 0;
  private static final int ID_LENGTH = 4;
  private static final int FLAGS1_OFFSET = 8;
  private static final int FLAGS2_OFFSET = 9;
  private static final int PRESERVE_TAG_BIT = 6;
  private static final int PRESERVE_FILE_BIT = 5;
  private static final int READ_ONLY_BIT = 4;
  private static final int GROUP_BIT = 6;
  private static final int COMPRESSION_BIT = 3;
  private static final int ENCRYPTION_BIT = 2;
  private static final int UNSYNCHRONISATION_BIT = 1;
  private static final int DATA_LENGTH_INDICATOR_BIT = 0;

  /** Frame ID, 4 characters of {@code A-Z} and {@code 0-9} (3 for the obsolete layout). */
  protected String id;

  /** Size in bytes of {@link #data}, as in the header. */
  protected int dataLength = 0;

  /** The frame payload, without header; {@code null} until set or parsed. */
  protected byte[] data = null;

  private boolean preserveTag = false;
  private boolean preserveFile = false;
  private boolean readOnly = false;
  private boolean group = false;
  private boolean compression = false;
  private boolean encryption = false;
  private boolean unsynchronisation = false;
  private boolean dataLengthIndicator = false;

  /**
   * Parses a frame from tag bytes.
   *
   * @param buffer the tag bytes
   * @param offset index where the frame header starts
   * @throws InvalidDataException when the header or the declared data length run past the end of
   *     the buffer, or the ID has characters other than {@code A-Z} and {@code 0-9}
   */
  public ID3v2Frame(byte[] buffer, int offset) throws InvalidDataException {
    unpackFrame(buffer, offset);
  }

  /**
   * Creates a frame to be written.
   *
   * @param id the frame ID
   * @param data the payload, kept as is (not copied); not {@code null}
   */
  public ID3v2Frame(String id, byte[] data) {
    this.id = id;
    this.data = data;
    dataLength = data.length;
  }

  /**
   * Reads header and payload, checking that the frame fits in the buffer.
   *
   * @param buffer the tag bytes
   * @param offset index where the frame header starts
   * @throws InvalidDataException when the frame does not fit or has an invalid ID
   */
  protected void unpackFrame(byte[] buffer, int offset) throws InvalidDataException {
    if (offset < 0 || offset > buffer.length - getHeaderLength()) {
      throw new InvalidDataException("Frame header runs past the end of the tag");
    }
    int dataOffset = unpackHeader(buffer, offset);
    sanityCheckUnpackedHeader();
    // The length comes from the frame header: it must fit in what is left of the tag.
    if (dataLength < 0 || dataLength > buffer.length - dataOffset) {
      throw new InvalidDataException(
          "Frame data of " + dataLength + " bytes runs past the end of the tag");
    }
    data = BufferTools.copyBuffer(buffer, dataOffset, dataLength);
  }

  /** Returns the frame header length, 10 bytes in this layout. */
  protected int getHeaderLength() {
    return HEADER_LENGTH;
  }

  /**
   * Reads ID, size and flags from the header.
   *
   * @param buffer the tag bytes
   * @param offset index where the frame header starts
   * @return the index where the payload starts
   */
  protected int unpackHeader(byte[] buffer, int offset) {
    id = BufferTools.byteBufferToString(buffer, offset + ID_OFFSET, ID_LENGTH);
    unpackDataLength(buffer, offset);
    unpackFlags(buffer, offset);
    return offset + HEADER_LENGTH;
  }

  /**
   * Reads the size as a plain big-endian integer.
   *
   * @param buffer the tag bytes
   * @param offset index where the frame header starts
   */
  protected void unpackDataLength(byte[] buffer, int offset) {
    dataLength =
        BufferTools.unpackInteger(
            buffer[offset + DATA_LENGTH_OFFSET],
            buffer[offset + DATA_LENGTH_OFFSET + 1],
            buffer[offset + DATA_LENGTH_OFFSET + 2],
            buffer[offset + DATA_LENGTH_OFFSET + 3]);
  }

  private void unpackFlags(byte[] buffer, int offset) {
    preserveTag = BufferTools.checkBit(buffer[offset + FLAGS1_OFFSET], PRESERVE_TAG_BIT);
    preserveFile = BufferTools.checkBit(buffer[offset + FLAGS1_OFFSET], PRESERVE_FILE_BIT);
    readOnly = BufferTools.checkBit(buffer[offset + FLAGS1_OFFSET], READ_ONLY_BIT);
    group = BufferTools.checkBit(buffer[offset + FLAGS2_OFFSET], GROUP_BIT);
    compression = BufferTools.checkBit(buffer[offset + FLAGS2_OFFSET], COMPRESSION_BIT);
    encryption = BufferTools.checkBit(buffer[offset + FLAGS2_OFFSET], ENCRYPTION_BIT);
    unsynchronisation = BufferTools.checkBit(buffer[offset + FLAGS2_OFFSET], UNSYNCHRONISATION_BIT);
    dataLengthIndicator =
        BufferTools.checkBit(buffer[offset + FLAGS2_OFFSET], DATA_LENGTH_INDICATOR_BIT);
  }

  /**
   * Checks the frame ID contains only {@code A-Z} and {@code 0-9}.
   *
   * @throws InvalidDataException when it contains anything else, which usually means the parser ran
   *     into padding or garbage
   */
  protected void sanityCheckUnpackedHeader() throws InvalidDataException {
    for (int i = 0; i < id.length(); i++) {
      if (!((id.charAt(i) >= 'A' && id.charAt(i) <= 'Z')
          || (id.charAt(i) >= '0' && id.charAt(i) <= '9'))) {
        throw new InvalidDataException("Not a valid frame - invalid tag " + id);
      }
    }
  }

  /**
   * Serialises the frame, header and payload.
   *
   * @return a new array of {@link #getLength()} bytes
   * @throws NotSupportedException when the layout cannot be written
   */
  public byte[] toBytes() throws NotSupportedException {
    byte[] bytes = new byte[getLength()];
    packFrame(bytes, 0);
    return bytes;
  }

  /**
   * Serialises the frame into an existing array.
   *
   * @param bytes destination
   * @param offset index where the frame is written
   * @throws NotSupportedException when the layout cannot be written
   */
  public void toBytes(byte[] bytes, int offset) throws NotSupportedException {
    packFrame(bytes, offset);
  }

  /**
   * Writes the header and payload at {@code offset}.
   *
   * @param bytes destination
   * @param offset index where the frame is written
   * @throws NotSupportedException when the layout cannot be written
   */
  public void packFrame(byte[] bytes, int offset) throws NotSupportedException {
    packHeader(bytes, offset);
    BufferTools.copyIntoByteBuffer(data, 0, data.length, bytes, offset + HEADER_LENGTH);
  }

  /** Writes the header at {@code offset}; it was written at 0 whatever the offset. */
  private void packHeader(byte[] bytes, int offset) {
    BufferTools.stringIntoByteBuffer(id, 0, id.length(), bytes, offset);
    BufferTools.copyIntoByteBuffer(packDataLength(), 0, 4, bytes, offset + DATA_LENGTH_OFFSET);
    BufferTools.copyIntoByteBuffer(packFlags(), 0, 2, bytes, offset + FLAGS1_OFFSET);
  }

  /** Returns the data size as 4 big-endian bytes for the header. */
  protected byte[] packDataLength() {
    return BufferTools.packInteger(dataLength);
  }

  private byte[] packFlags() {
    byte[] bytes = new byte[2];
    bytes[0] = BufferTools.setBit(bytes[0], PRESERVE_TAG_BIT, preserveTag);
    bytes[0] = BufferTools.setBit(bytes[0], PRESERVE_FILE_BIT, preserveFile);
    bytes[0] = BufferTools.setBit(bytes[0], READ_ONLY_BIT, readOnly);
    bytes[1] = BufferTools.setBit(bytes[1], GROUP_BIT, group);
    bytes[1] = BufferTools.setBit(bytes[1], COMPRESSION_BIT, compression);
    bytes[1] = BufferTools.setBit(bytes[1], ENCRYPTION_BIT, encryption);
    bytes[1] = BufferTools.setBit(bytes[1], UNSYNCHRONISATION_BIT, unsynchronisation);
    bytes[1] = BufferTools.setBit(bytes[1], DATA_LENGTH_INDICATOR_BIT, dataLengthIndicator);
    return bytes;
  }

  /** Returns the frame ID, such as {@code TIT2} (title) or {@code APIC} (picture). */
  public String getId() {
    return id;
  }

  /** Returns the payload size in bytes, without the header. */
  public int getDataLength() {
    return dataLength;
  }

  /** Returns the full size in the tag: payload plus the 10-byte header. */
  public int getLength() {
    return dataLength + HEADER_LENGTH;
  }

  /** Returns the raw payload, not a copy; {@code null} if unset. */
  public byte[] getData() {
    return data;
  }

  /**
   * Replaces the payload and the data length.
   *
   * @param data the new payload; {@code null} sets the length to 0
   */
  public void setData(byte[] data) {
    this.data = data;
    if (data == null) dataLength = 0;
    else dataLength = data.length;
  }

  /** Returns the data-length-indicator flag (bit 0 of the second flag byte). */
  public boolean hasDataLengthIndicator() {
    return dataLengthIndicator;
  }

  /** Returns the compression flag (bit 3 of the second flag byte). */
  public boolean hasCompression() {
    return compression;
  }

  /** Returns the encryption flag (bit 2 of the second flag byte). */
  public boolean hasEncryption() {
    return encryption;
  }

  /** Returns the grouping-identity flag (bit 6 of the second flag byte). */
  public boolean hasGroup() {
    return group;
  }

  /** Returns the file-alter-preservation flag (bit 5 of the first flag byte). */
  public boolean hasPreserveFile() {
    return preserveFile;
  }

  /** Returns the tag-alter-preservation flag (bit 6 of the first flag byte). */
  public boolean hasPreserveTag() {
    return preserveTag;
  }

  /** Returns the read-only flag (bit 4 of the first flag byte). */
  public boolean isReadOnly() {
    return readOnly;
  }

  /** Returns the frame-level unsynchronisation flag (bit 1 of the second flag byte). */
  public boolean hasUnsynchronisation() {
    return unsynchronisation;
  }

  /** Frames are equal when their ID, size, flags and payload bytes are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof ID3v2Frame)) return false;
    if (super.equals(obj)) return true;
    ID3v2Frame other = (ID3v2Frame) obj;
    if (dataLength != other.dataLength) return false;
    if (preserveTag != other.preserveTag) return false;
    if (preserveFile != other.preserveFile) return false;
    if (readOnly != other.readOnly) return false;
    if (group != other.group) return false;
    if (compression != other.compression) return false;
    if (encryption != other.encryption) return false;
    if (unsynchronisation != other.unsynchronisation) return false;
    if (dataLengthIndicator != other.dataLengthIndicator) return false;
    if (id == null) {
      if (other.id != null) return false;
    } else if (other.id == null) return false;
    else if (!id.equals(other.id)) return false;
    if (data == null) {
      if (other.data != null) return false;
    } else if (other.data == null) return false;
    else if (!Arrays.equals(data, other.data)) return false;
    return true;
  }

  @Override
  public int hashCode() {
    int result =
        Objects.hash(
            dataLength,
            preserveTag,
            preserveFile,
            readOnly,
            group,
            compression,
            encryption,
            unsynchronisation,
            dataLengthIndicator,
            id);
    return 31 * result + Arrays.hashCode(data);
  }
}
