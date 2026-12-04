package com.frostwire.mp3;

/**
 * Base class of the data (the payload after the 10-byte frame header) of one ID3v2 frame, such as a
 * text, URL, picture or comment frame. It knows how to apply and undo the frame-level
 * unsynchronisation scheme around the subclass-specific field layout (see {@link
 * BufferTools#unsynchroniseBuffer}). Not thread-safe.
 */
public abstract class AbstractID3v2FrameData {
  boolean unsynchronisation;

  /**
   * Creates frame data.
   *
   * @param unsynchronisation {@code true} when the frame bytes are, or must be written,
   *     unsynchronised: every 0xFF followed by a byte with its top three bits set, or by 0x00, gets
   *     an extra 0x00 inserted
   */
  public AbstractID3v2FrameData(boolean unsynchronisation) {
    this.unsynchronisation = unsynchronisation;
  }

  /**
   * Undoes unsynchronisation if it applies and then parses the frame's fields with {@link
   * #unpackFrameData(byte[])}.
   *
   * @param bytes the frame payload exactly as it was read from the tag
   * @throws InvalidDataException when the fields run past the end of {@code bytes}, or a subclass
   *     rejects the data (for example a bad text encoding byte)
   */
  protected void synchroniseAndUnpackFrameData(byte[] bytes) throws InvalidDataException {
    try {
      if (unsynchronisation && BufferTools.sizeSynchronisationWouldSubtract(bytes) > 0) {
        byte[] synchronisedBytes = BufferTools.synchroniseBuffer(bytes);
        unpackFrameData(synchronisedBytes);
      } else {
        unpackFrameData(bytes);
      }
    } catch (ArrayIndexOutOfBoundsException e) {
      // The frame's fields (encoding byte, MIME type, picture type, terminators) come from the
      // file and ran past the end of its data, like a truncated tag in unpackTag.
      throw new InvalidDataException("Frame data is shorter than its fields", e);
    }
  }

  /**
   * Serialises the fields with {@link #packFrameData()} and, if this data is unsynchronised,
   * inserts the extra zero bytes the scheme requires.
   *
   * @return the bytes to store as the frame payload; the same array {@link #packFrameData()}
   *     returned when nothing needed inserting
   */
  protected byte[] packAndUnsynchroniseFrameData() {
    byte[] bytes = packFrameData();
    if (unsynchronisation && BufferTools.sizeUnsynchronisationWouldAdd(bytes) > 0) {
      return BufferTools.unsynchroniseBuffer(bytes);
    }
    return bytes;
  }

  /**
   * Returns the frame payload ready to be written into a frame, the same as {@link
   * #packAndUnsynchroniseFrameData()}.
   *
   * @return the payload bytes, including any unsynchronisation padding
   */
  protected byte[] toBytes() {
    return packAndUnsynchroniseFrameData();
  }

  /**
   * Two frame data objects are equal when they are of a compatible type and share the same
   * unsynchronisation flag; subclasses add their own fields.
   */
  public boolean equals(Object obj) {
    if (!(obj instanceof AbstractID3v2FrameData)) return false;
    AbstractID3v2FrameData other = (AbstractID3v2FrameData) obj;
    return unsynchronisation == other.unsynchronisation;
  }

  @Override
  public int hashCode() {
    return Boolean.hashCode(unsynchronisation);
  }

  /**
   * Parses the fields of this frame type out of already synchronised payload bytes and stores them
   * in the subclass's fields.
   *
   * @param bytes the payload with unsynchronisation already undone
   * @throws InvalidDataException when the bytes are malformed, such as a missing terminator or an
   *     unknown text encoding byte
   */
  protected abstract void unpackFrameData(byte[] bytes) throws InvalidDataException;

  /**
   * Serialises this frame type's fields into payload bytes, before unsynchronisation is applied.
   *
   * @return a new array of exactly {@link #getLength()} bytes
   */
  protected abstract byte[] packFrameData();

  /**
   * Returns the size in bytes of the payload {@link #packFrameData()} produces.
   *
   * @return the payload length, before any unsynchronisation padding
   */
  protected abstract int getLength();
}
