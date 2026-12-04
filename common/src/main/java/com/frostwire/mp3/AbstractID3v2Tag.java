package com.frostwire.mp3;

import java.util.Map;
import java.util.TreeMap;

/**
 * Common implementation of the ID3v2.2, 2.3 and 2.4 tags: it parses and writes the 10-byte {@code
 * ID3} header, optional extended header, frames and optional footer, and exposes the common text
 * frames as properties. Subclasses supply the flag bits ({@link #unpackFlags(byte[])}, {@link
 * #packFlags(byte[], int)}) and the frame layout. Setters ignore null or empty values. Not
 * thread-safe.
 */
public abstract class AbstractID3v2Tag implements ID3v2 {
  /** Frame ID of the attached picture, {@code APIC}. */
  public static final String ID_IMAGE = "APIC";

  /** Frame ID of the encoding software, {@code TENC}. */
  public static final String ID_ENCODER = "TENC";

  /** Frame ID of the user-defined URL link, {@code WXXX}. */
  public static final String ID_URL = "WXXX";

  /** Frame ID of the copyright message, {@code TCOP}. */
  public static final String ID_COPYRIGHT = "TCOP";

  /** Frame ID of the original artist, {@code TOPE}. */
  public static final String ID_ORIGINAL_ARTIST = "TOPE";

  /** Frame ID of the composer, {@code TCOM}. */
  public static final String ID_COMPOSER = "TCOM";

  /** Frame ID of the comment, {@code COMM}. */
  public static final String ID_COMMENT = "COMM";

  /** Frame ID of the content type (genre), {@code TCON}. */
  public static final String ID_GENRE = "TCON";

  /**
   * Frame ID of the year, {@code TYER} (ID3v2.3; v2.4 replaced it with {@code TDRC}, which this
   * class does not read).
   */
  public static final String ID_YEAR = "TYER";

  /** Frame ID of the album, {@code TALB}. */
  public static final String ID_ALBUM = "TALB";

  /** Frame ID of the title, {@code TIT2}. */
  public static final String ID_TITLE = "TIT2";

  /** Frame ID of the lead artist, {@code TPE1}. */
  public static final String ID_ARTIST = "TPE1";

  /** Frame ID of the track number, {@code TRCK}. */
  public static final String ID_TRACK = "TRCK";

  /** ID3v2.2 frame ID of the attached picture, {@code PIC}. */
  public static final String ID_IMAGE_OBSELETE = "PIC";

  /** ID3v2.2 frame ID of the encoding software, {@code TEN}. */
  public static final String ID_ENCODER_OBSELETE = "TEN";

  /** ID3v2.2 frame ID of the user-defined URL link, {@code WXX}. */
  public static final String ID_URL_OBSELETE = "WXX";

  /** ID3v2.2 frame ID of the copyright message, {@code TCR}. */
  public static final String ID_COPYRIGHT_OBSELETE = "TCR";

  /** ID3v2.2 frame ID of the original artist, {@code TOA}. */
  public static final String ID_ORIGINAL_ARTIST_OBSELETE = "TOA";

  /** ID3v2.2 frame ID of the composer, {@code TCM}. */
  public static final String ID_COMPOSER_OBSELETE = "TCM";

  /** ID3v2.2 frame ID of the comment, {@code COM}. */
  public static final String ID_COMMENT_OBSELETE = "COM";

  /** ID3v2.2 frame ID of the content type (genre), {@code TCO}. */
  public static final String ID_GENRE_OBSELETE = "TCO";

  /** ID3v2.2 frame ID of the year, {@code TYE}. */
  public static final String ID_YEAR_OBSELETE = "TYE";

  /** ID3v2.2 frame ID of the album, {@code TAL}. */
  public static final String ID_ALBUM_OBSELETE = "TAL";

  /** ID3v2.2 frame ID of the title, {@code TT2}. */
  public static final String ID_TITLE_OBSELETE = "TT2";

  /** ID3v2.2 frame ID of the lead artist, {@code TP1}. */
  public static final String ID_ARTIST_OBSELETE = "TP1";

  /** ID3v2.2 frame ID of the track number, {@code TRK}. */
  public static final String ID_TRACK_OBSELETE = "TRK";

  /** Marker at the start of every ID3v2 tag header, {@code ID3}. */
  protected static final String TAG = "ID3";

  /** Marker at the start of an ID3v2.4 footer, {@code 3DI}. */
  protected static final String FOOTER_TAG = "3DI";

  /** Size in bytes of the tag header: marker (3), version (2), flags (1), size (4). */
  protected static final int HEADER_LENGTH = 10;

  /** Size in bytes of the footer, which repeats the header with the marker {@code 3DI}. */
  protected static final int FOOTER_LENGTH = 10;

  /** Index of the major version byte within the tag header. */
  protected static final int MAJOR_VERSION_OFFSET = 3;

  /** Index of the minor version (revision) byte within the tag header. */
  protected static final int MINOR_VERSION_OFFSET = 4;

  /** Index of the flags byte within the tag header. */
  protected static final int FLAGS_OFFSET = 5;

  /** Index of the 4-byte synchsafe tag size within the tag header. */
  protected static final int DATA_LENGTH_OFFSET = 6;

  /** Bit of the header flags byte that signals a footer (ID3v2.4), bit 4. */
  protected static final int FOOTER_BIT = 4;

  /** Bit of the header flags byte that marks the tag experimental (v2.3 and v2.4), bit 5. */
  protected static final int EXPERIMENTAL_BIT = 5;

  /** Bit of the header flags byte that signals an extended header (v2.3 and v2.4), bit 6. */
  protected static final int EXTENDED_HEADER_BIT = 6;

  /**
   * Bit of the header flags byte that signals compression in ID3v2.2, bit 6; the same bit position
   * as {@link #EXTENDED_HEADER_BIT}.
   */
  protected static final int COMPRESSION_BIT = 6;

  /** Bit of the header flags byte that signals unsynchronisation, bit 7. */
  protected static final int UNSYNCHRONISATION_BIT = 7;

  /** Size in bytes of the zero padding written when {@link #setPadding(boolean)} is on, 256. */
  protected static final int PADDING_LENGTH = 256;

  private static final String ITUNES_COMMENT_DESCRIPTION = "iTunNORM";
  private final Map<String, ID3v2FrameSet> frameSets;

  /** Whether the header flags mark the tag as unsynchronised. */
  protected boolean unsynchronisation = false;

  /** Whether the tag has an extended header. */
  protected boolean extendedHeader = false;

  /** Whether the header flags mark the tag as experimental. */
  protected boolean experimental = false;

  /** Whether the tag ends with a footer. */
  protected boolean footer = false;

  /** Whether the (ID3v2.2) header flags mark the tag as compressed. */
  protected boolean compression = false;

  /**
   * Whether {@link #PADDING_LENGTH} bytes of padding are counted in the tag size when it is
   * written.
   */
  protected boolean padding = false;

  /**
   * Tag version as {@code major.minor}, such as {@code "3.0"}; {@code null} for a tag created by a
   * subclass that did not set it.
   */
  protected String version = null;

  private int dataLength = 0;
  private int extendedHeaderLength;
  private byte[] extendedHeaderData;
  private boolean obseleteFormat = false;

  /** Creates an empty tag; subclasses set the {@link #version}. */
  public AbstractID3v2Tag() {
    frameSets = new TreeMap<>();
  }

  /**
   * Parses a tag, choosing the regular frame layout.
   *
   * @param bytes the tag bytes, starting with the 10-byte {@code ID3} header
   * @throws NoSuchTagException when the buffer is too short or has no {@code ID3} marker
   * @throws UnsupportedTagException when the version is not 2, 3 or 4 or the header has unknown
   *     flag bits
   * @throws InvalidDataException when the tag is truncated, has a zero size or a bad extended
   *     header or footer
   */
  public AbstractID3v2Tag(byte[] bytes)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    this(bytes, false);
  }

  /**
   * Parses a tag.
   *
   * @param bytes the tag bytes, starting with the 10-byte {@code ID3} header
   * @param obseleteFormat {@code true} to read frames with 3-character IDs and 6-byte headers
   * @throws NoSuchTagException when the buffer is too short or has no {@code ID3} marker
   * @throws UnsupportedTagException when the version is not 2, 3 or 4 or the header has unknown
   *     flag bits
   * @throws InvalidDataException when the tag is truncated, has a zero size or a bad extended
   *     header or footer
   */
  public AbstractID3v2Tag(byte[] bytes, boolean obseleteFormat)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    frameSets = new TreeMap<>();
    this.obseleteFormat = obseleteFormat;
    unpackTag(bytes);
  }

  private void unpackTag(byte[] bytes)
      throws NoSuchTagException, UnsupportedTagException, InvalidDataException {
    ID3v2TagFactory.sanityCheckTag(bytes);
    int offset = unpackHeader(bytes);
    try {
      if (extendedHeader) {
        offset = unpackExtendedHeader(bytes, offset);
      }
      // The size in the header doesn't count the footer, which follows the frames and padding.
      // Counting it rejected footers where the spec puts them as invalid.
      offset = unpackFrames(bytes, offset, dataLength);
      if (footer) {
        offset = unpackFooter(bytes, HEADER_LENGTH + dataLength);
      }
    } catch (ArrayIndexOutOfBoundsException e) {
      throw new InvalidDataException("Premature end of tag", e);
    }
  }

  private int unpackHeader(byte[] bytes) throws UnsupportedTagException, InvalidDataException {
    int majorVersion = bytes[MAJOR_VERSION_OFFSET];
    int minorVersion = bytes[MINOR_VERSION_OFFSET];
    version = majorVersion + "." + minorVersion;
    if (majorVersion != 2 && majorVersion != 3 && majorVersion != 4) {
      throw new UnsupportedTagException("Unsupported version " + version);
    }
    unpackFlags(bytes);
    if ((bytes[FLAGS_OFFSET] & 0x0F) != 0)
      throw new UnsupportedTagException("Unrecognised bits in header");
    dataLength =
        BufferTools.unpackSynchsafeInteger(
            bytes[DATA_LENGTH_OFFSET],
            bytes[DATA_LENGTH_OFFSET + 1],
            bytes[DATA_LENGTH_OFFSET + 2],
            bytes[DATA_LENGTH_OFFSET + 3]);
    if (dataLength < 1) throw new InvalidDataException("Zero size tag");
    return HEADER_LENGTH;
  }

  /**
   * Reads the version-specific flag bits from the header into the protected flag fields.
   *
   * @param bytes the tag bytes, starting at the header
   */
  protected abstract void unpackFlags(byte[] bytes);

  /**
   * Reads the extended header at {@code offset} and returns the offset just after it, where the
   * frames start. It used to return the header's length, so frames were parsed from the wrong place
   * (frostwire/frostwire#1409). The size field differs by version: v2.3 stores a plain integer that
   * excludes its own four bytes, v2.4 a synchsafe one that includes them.
   */
  private int unpackExtendedHeader(byte[] bytes, int offset) throws InvalidDataException {
    if (offset + 4 > bytes.length) {
      throw new InvalidDataException("Extended header runs past the end of the tag");
    }
    if (version.startsWith("4.")) {
      extendedHeaderLength =
          BufferTools.unpackSynchsafeInteger(
              bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3]);
    } else {
      extendedHeaderLength =
          BufferTools.unpackInteger(
                  bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3])
              + 4;
    }
    if (extendedHeaderLength < 4 || extendedHeaderLength > bytes.length - offset) {
      throw new InvalidDataException("Extended header runs past the end of the tag");
    }
    extendedHeaderData = BufferTools.copyBuffer(bytes, offset + 4, extendedHeaderLength - 4);
    return offset + extendedHeaderLength;
  }

  /**
   * Parses frames until the declared tag data ends or one is malformed (parsing then stops
   * silently, keeping the frames read so far).
   *
   * @param bytes the tag bytes
   * @param offset index of the first frame
   * @param framesLength the tag size from the header, not counting the 10-byte header
   * @return the index just after the last frame read
   */
  protected int unpackFrames(byte[] bytes, int offset, int framesLength) {
    int currentOffset = offset;
    // Frames fill the tag after its 10-byte header. This compared the offset, which counts that
    // header, with framesLength, which doesn't, and stopped ten bytes early: a short last frame
    // was skipped (frostwire/frostwire#1409). Read while a whole frame header still fits.
    int framesEnd = HEADER_LENGTH + framesLength;
    int frameHeaderLength = obseleteFormat ? 6 : 10;
    while (currentOffset + frameHeaderLength <= framesEnd) {
      ID3v2Frame frame;
      try {
        frame = createFrame(bytes, currentOffset);
        addFrame(frame, false);
        currentOffset += frame.getLength();
      } catch (InvalidDataException e) {
        break;
      }
    }
    return currentOffset;
  }

  private void addFrame(ID3v2Frame frame, boolean replace) {
    ID3v2FrameSet frameSet = frameSets.get(frame.getId());
    if (frameSet == null) {
      frameSet = new ID3v2FrameSet(frame.getId());
      frameSet.addFrame(frame);
      frameSets.put(frame.getId(), frameSet);
    } else if (replace) {
      frameSet.clear();
      frameSet.addFrame(frame);
    } else {
      frameSet.addFrame(frame);
    }
  }

  /**
   * Parses one frame in this tag's layout.
   *
   * @param bytes the tag bytes
   * @param currentOffset index where the frame header starts
   * @throws InvalidDataException when the frame is malformed or runs past the tag
   */
  protected ID3v2Frame createFrame(byte[] bytes, int currentOffset) throws InvalidDataException {
    if (obseleteFormat) return new ID3v2ObseleteFrame(bytes, currentOffset);
    return new ID3v2Frame(bytes, currentOffset);
  }

  /**
   * Builds a frame to be written in this tag's layout.
   *
   * @param id the frame ID
   * @param data the frame payload
   */
  protected ID3v2Frame createFrame(String id, byte[] data) {
    if (obseleteFormat) return new ID3v2ObseleteFrame(id, data);
    else return new ID3v2Frame(id, data);
  }

  private int unpackFooter(byte[] bytes, int offset) throws InvalidDataException {
    if (!FOOTER_TAG.equals(BufferTools.byteBufferToString(bytes, offset, FOOTER_TAG.length()))) {
      throw new InvalidDataException("Invalid footer");
    }
    return FOOTER_LENGTH;
  }

  /**
   * Serialises the whole tag: header, extended header, frames, padding and footer.
   *
   * @return a new array of {@link #getLength()} bytes
   * @throws NotSupportedException when a frame uses a layout that cannot be written
   */
  public byte[] toBytes() throws NotSupportedException {
    byte[] bytes = new byte[getLength()];
    packTag(bytes);
    return bytes;
  }

  /**
   * Writes the whole tag into an array.
   *
   * @param bytes destination of at least {@link #getLength()} bytes
   * @throws NotSupportedException when a frame uses a layout that cannot be written
   */
  public void packTag(byte[] bytes) throws NotSupportedException {
    int offset = packHeader(bytes, 0);
    if (extendedHeader) {
      offset = packExtendedHeader(bytes, offset);
    }
    offset = packFrames(bytes, offset);
    if (footer) {
      offset = packFooter(bytes, HEADER_LENGTH + getDataLength());
    }
  }

  private int packHeader(byte[] bytes, int offset) {
    BufferTools.stringIntoByteBuffer(TAG, 0, TAG.length(), bytes, offset);
    String[] s = version.split("\\.");
    if (s.length > 0) {
      byte majorVersion = Byte.parseByte(s[0]);
      bytes[offset + MAJOR_VERSION_OFFSET] = majorVersion;
    }
    if (s.length > 1) {
      byte minorVersion = Byte.parseByte(s[1]);
      bytes[offset + MINOR_VERSION_OFFSET] = minorVersion;
    }
    packFlags(bytes, offset);
    BufferTools.packSynchsafeInteger(getDataLength(), bytes, offset + DATA_LENGTH_OFFSET);
    return offset + HEADER_LENGTH;
  }

  /**
   * Writes the version-specific flag bits into the header flags byte.
   *
   * @param bytes destination holding the tag
   * @param i index where the tag header starts
   */
  protected abstract void packFlags(byte[] bytes, int i);

  private int packExtendedHeader(byte[] bytes, int offset) {
    // The size field as unpackExtendedHeader reads it: v2.4 synchsafe and counting itself, v2.3 a
    // plain integer that doesn't.
    if (version.startsWith("4.")) {
      BufferTools.packSynchsafeInteger(extendedHeaderLength, bytes, offset);
    } else {
      int n = extendedHeaderLength - 4;
      bytes[offset] = (byte) (n >>> 24);
      bytes[offset + 1] = (byte) (n >>> 16);
      bytes[offset + 2] = (byte) (n >>> 8);
      bytes[offset + 3] = (byte) n;
    }
    BufferTools.copyIntoByteBuffer(
        extendedHeaderData, 0, extendedHeaderData.length, bytes, offset + 4);
    return offset + 4 + extendedHeaderData.length;
  }

  /**
   * Writes all frames, the picture ({@code APIC}) frames last.
   *
   * @param bytes destination
   * @param offset index where the first frame is written
   * @return the index just after the last frame
   * @throws NotSupportedException when a frame uses a layout that cannot be written
   */
  public int packFrames(byte[] bytes, int offset) throws NotSupportedException {
    int newOffset = packSpecifiedFrames(bytes, offset, null, "APIC");
    newOffset = packSpecifiedFrames(bytes, newOffset, "APIC", null);
    return newOffset;
  }

  private int packSpecifiedFrames(byte[] bytes, int offset, String onlyId, String notId)
      throws NotSupportedException {
    for (ID3v2FrameSet frameSet : frameSets.values()) {
      if ((onlyId == null || onlyId.equals(frameSet.getId()))
          && (notId == null || !notId.equals(frameSet.getId()))) {
        for (ID3v2Frame frame : frameSet.getFrames()) {
          if (frame.getDataLength() > 0) {
            byte[] frameData = frame.toBytes();
            BufferTools.copyIntoByteBuffer(frameData, 0, frameData.length, bytes, offset);
            offset += frameData.length;
          }
        }
      }
    }
    return offset;
  }

  private int packFooter(byte[] bytes, int offset) {
    BufferTools.stringIntoByteBuffer(FOOTER_TAG, 0, FOOTER_TAG.length(), bytes, offset);
    // As in the header: split(".") took "." as a regex and wrote the footer as version 0.0.
    String[] s = version.split("\\.");
    if (s.length > 0) {
      byte majorVersion = Byte.parseByte(s[0]);
      bytes[offset + MAJOR_VERSION_OFFSET] = majorVersion;
    }
    if (s.length > 1) {
      byte minorVersion = Byte.parseByte(s[1]);
      bytes[offset + MINOR_VERSION_OFFSET] = minorVersion;
    }
    packFlags(bytes, offset);
    BufferTools.packSynchsafeInteger(getDataLength(), bytes, offset + DATA_LENGTH_OFFSET);
    return offset + FOOTER_LENGTH;
  }

  private int calculateDataLength() {
    int length = 0;
    if (extendedHeader) length += extendedHeaderLength;
    // A tag with a footer has no padding, and the footer isn't part of the size.
    if (!footer && padding) length += PADDING_LENGTH;
    for (ID3v2FrameSet frameSet : frameSets.values()) {
      for (ID3v2Frame frame : frameSet.getFrames()) {
        length += frame.getLength();
      }
    }
    return length;
  }

  /**
   * Whether frame data created by the setters should be unsynchronised; {@code false} here,
   * overridden by tags that apply unsynchronisation per frame.
   */
  protected boolean useFrameUnsynchronisation() {
    return false;
  }

  /** Returns the tag version as {@code major.minor}, for example {@code "3.0"}. */
  public String getVersion() {
    return version;
  }

  private void invalidateDataLength() {
    dataLength = 0;
  }

  /**
   * Returns the tag size as stored in the header: extended header, padding and all frames, without
   * header and footer. Computed from the frames and cached until a setter changes the tag.
   */
  public int getDataLength() {
    if (dataLength == 0) {
      dataLength = calculateDataLength();
    }
    return dataLength;
  }

  /** Returns the total size in bytes the tag takes in a file. */
  public int getLength() {
    return getDataLength() + HEADER_LENGTH + (footer ? FOOTER_LENGTH : 0);
  }

  /**
   * Returns the frames grouped by ID in sorted ID order. This is the live map: changing it does not
   * reset the cached tag size.
   */
  public Map<String, ID3v2FrameSet> getFrameSets() {
    return frameSets;
  }

  /** Returns whether padding is added when the tag is written. */
  public boolean getPadding() {
    return padding;
  }

  /**
   * Turns padding on or off.
   *
   * @param padding {@code true} to add {@link #PADDING_LENGTH} bytes of zero padding (ignored when
   *     the tag has a footer)
   */
  public void setPadding(boolean padding) {
    if (this.padding != padding) {
      invalidateDataLength();
      this.padding = padding;
    }
  }

  /** Returns whether the tag has a footer. */
  public boolean hasFooter() {
    return footer;
  }

  /**
   * Adds or removes the footer.
   *
   * @param footer {@code true} to write a footer
   */
  public void setFooter(boolean footer) {
    if (this.footer != footer) {
      invalidateDataLength();
      this.footer = footer;
    }
  }

  /** Returns whether the tag-level unsynchronisation flag is set. */
  public boolean hasUnsynchronisation() {
    return unsynchronisation;
  }

  /**
   * Sets the unsynchronisation flag.
   *
   * @param unsynchronisation {@code true} to mark the tag unsynchronised
   */
  public void setUnsynchronisation(boolean unsynchronisation) {
    if (this.unsynchronisation != unsynchronisation) {
      invalidateDataLength();
      this.unsynchronisation = unsynchronisation;
    }
  }

  /**
   * Returns whether the tag was parsed with the obsolete ID3v2.2 frame layout (3-character IDs).
   */
  public boolean getObseleteFormat() {
    return obseleteFormat;
  }

  /**
   * Returns the track number text (frame {@code TRCK}, {@code TRK} in the obsolete layout), such as
   * {@code "3"} or {@code "3/10"}, or {@code null} when absent.
   */
  public String getTrack() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_TRACK_OBSELETE);
    else frameData = extractTextFrameData(ID_TRACK);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the track by replacing the {@code TRCK} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param track the new track
   */
  public void setTrack(String track) {
    if (track != null && track.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, track));
      addFrame(createFrame(ID_TRACK, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the lead artist (frame {@code TPE1}, {@code TP1} in the obsolete v2.2 layout), or
   * {@code null} when the frame is absent or unreadable.
   */
  public String getArtist() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_ARTIST_OBSELETE);
    else frameData = extractTextFrameData(ID_ARTIST);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the artist by replacing the {@code TPE1} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param artist the new artist
   */
  public void setArtist(String artist) {
    if (artist != null && artist.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, artist));
      addFrame(createFrame(ID_ARTIST, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the title (frame {@code TIT2}, {@code TT2} in the obsolete v2.2 layout), or {@code
   * null} when the frame is absent or unreadable.
   */
  public String getTitle() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_TITLE_OBSELETE);
    else frameData = extractTextFrameData(ID_TITLE);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the title by replacing the {@code TIT2} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param title the new title
   */
  public void setTitle(String title) {
    if (title != null && title.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, title));
      addFrame(createFrame(ID_TITLE, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the album (frame {@code TALB}, {@code TAL} in the obsolete v2.2 layout), or {@code
   * null} when the frame is absent or unreadable.
   */
  public String getAlbum() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_ALBUM_OBSELETE);
    else frameData = extractTextFrameData(ID_ALBUM);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the album by replacing the {@code TALB} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param album the new album
   */
  public void setAlbum(String album) {
    if (album != null && album.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, album));
      addFrame(createFrame(ID_ALBUM, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the year (frame {@code TYER}, {@code TYE} in the obsolete v2.2 layout), or {@code null}
   * when the frame is absent or unreadable.
   */
  public String getYear() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_YEAR_OBSELETE);
    else frameData = extractTextFrameData(ID_YEAR);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the year by replacing the {@code TYER} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param year the new year
   */
  public void setYear(String year) {
    if (year != null && year.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, year));
      addFrame(createFrame(ID_YEAR, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the genre as an index into {@link ID3v1Genres#GENRES}: the number in {@code (n)} or a
   * plain number of the content type frame ({@code TCON}), or the index matching a genre name,
   * ignoring case. {@code -1} when absent or not recognised.
   */
  public int getGenre() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_GENRE_OBSELETE);
    else frameData = extractTextFrameData(ID_GENRE);
    if (frameData == null || frameData.getText() == null) return -1;
    String text = frameData.getText().toString();
    if (text == null || text.length() == 0) return -1;
    try {
      return extractGenreNumber(text);
    } catch (NumberFormatException e) {
      String description = extractGenreDescription(text);
      if (description != null && description.length() > 0) {
        for (int i = 0; i < ID3v1Genres.GENRES.length; i++) {
          if (ID3v1Genres.GENRES[i].compareToIgnoreCase(description) == 0) return i;
        }
      }
    }
    return -1;
  }

  /**
   * Sets the genre, written as {@code (n)Name} in the {@code TCON} frame.
   *
   * @param genre index into {@link ID3v1Genres#GENRES}; a negative value does nothing, and an index
   *     past the table is written with an empty name
   */
  public void setGenre(int genre) {
    if (genre >= 0) {
      invalidateDataLength();
      String genreDescription;
      try {
        genreDescription = ID3v1Genres.GENRES[genre];
      } catch (ArrayIndexOutOfBoundsException e) {
        genreDescription = "";
      }
      String combinedGenre = "(" + genre + ")" + genreDescription;
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(
              useFrameUnsynchronisation(), new EncodedText((byte) 0, combinedGenre));
      addFrame(createFrame(ID_GENRE, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the genre name: from {@link ID3v1Genres#GENRES} when the genre is a known index, else
   * the text after {@code (n)} or the whole frame text; {@code null} when absent.
   */
  public String getGenreDescription() {
    int genreNum = getGenre();
    if (genreNum >= 0) {
      try {
        return ID3v1Genres.GENRES[genreNum];
      } catch (ArrayIndexOutOfBoundsException e) {
        return null;
      }
    }
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_GENRE_OBSELETE);
    else frameData = extractTextFrameData(ID_GENRE);
    if (frameData != null && frameData.getText() != null) {
      String text = frameData.getText().toString();
      if (text != null && text.length() > 0) {
        String description = extractGenreDescription(text);
        if (description != null && description.length() > 0) {
          return description;
        }
      }
    }
    return null;
  }

  /**
   * Reads the genre number from a content type text.
   *
   * @param genreValue text such as {@code (13)Pop} or {@code 13}
   * @return the number
   * @throws NumberFormatException when the text has no number, for example a plain genre name
   */
  protected int extractGenreNumber(String genreValue) throws NumberFormatException {
    String value = genreValue.trim();
    if (value.length() > 0) {
      if (value.charAt(0) == '(') {
        int pos = value.indexOf(')');
        if (pos > 0) {
          return Integer.parseInt(value.substring(1, pos));
        }
      }
    }
    return Integer.parseInt(value);
  }

  /**
   * Returns the genre name part of a content type text.
   *
   * @param genreValue text such as {@code (13)Pop} or {@code Pop}
   * @return the text after the closing parenthesis, the trimmed text when it has no parentheses, or
   *     {@code null} when it is empty
   */
  protected String extractGenreDescription(String genreValue) throws NumberFormatException {
    String value = genreValue.trim();
    if (value.length() > 0) {
      if (value.charAt(0) == '(') {
        int pos = value.indexOf(')');
        if (pos > 0) {
          return value.substring(pos + 1);
        }
      }
      return value;
    }
    return null;
  }

  /**
   * Returns the first comment ({@code COMM}, {@code COM} in the obsolete layout) that is not an
   * iTunes comment (description not starting with {@code iTun}), or {@code null}.
   */
  public String getComment() {
    ID3v2CommentFrameData frameData;
    if (obseleteFormat) frameData = extractCommentFrameData(ID_COMMENT_OBSELETE, false);
    else frameData = extractCommentFrameData(ID_COMMENT, false);
    if (frameData != null && frameData.getComment() != null)
      return frameData.getComment().toString();
    return null;
  }

  /**
   * Sets the comment as a {@code COMM} frame with language {@code eng} and no description, keeping
   * the iTunes comment. Does nothing when the value is null or empty.
   *
   * @param comment the new comment
   */
  public void setComment(String comment) {
    if (comment != null && comment.length() > 0) {
      invalidateDataLength();
      ID3v2CommentFrameData frameData =
          new ID3v2CommentFrameData(
              useFrameUnsynchronisation(), "eng", null, new EncodedText((byte) 0, comment));
      replaceCommentFrame(frameData, false);
    }
  }

  /**
   * Returns the comment whose description is {@code iTunNORM} (iTunes sound check data), or {@code
   * null}.
   */
  public String getItunesComment() {
    ID3v2CommentFrameData frameData;
    if (obseleteFormat) frameData = extractCommentFrameData(ID_COMMENT_OBSELETE, true);
    else frameData = extractCommentFrameData(ID_COMMENT, true);
    if (frameData != null && frameData.getComment() != null)
      return frameData.getComment().toString();
    return null;
  }

  /**
   * Sets the iTunes comment as a {@code COMM} frame described {@code iTunNORM}, keeping the normal
   * comment. Does nothing when the value is null or empty.
   *
   * @param itunesComment the new iTunes comment
   */
  public void setItunesComment(String itunesComment) {
    if (itunesComment != null && itunesComment.length() > 0) {
      invalidateDataLength();
      ID3v2CommentFrameData frameData =
          new ID3v2CommentFrameData(
              useFrameUnsynchronisation(),
              "eng",
              new EncodedText((byte) 0, ITUNES_COMMENT_DESCRIPTION),
              new EncodedText((byte) 0, itunesComment));
      replaceCommentFrame(frameData, true);
    }
  }

  /**
   * Returns the composer (frame {@code TCOM}, {@code TCM} in the obsolete v2.2 layout), or {@code
   * null} when the frame is absent or unreadable.
   */
  public String getComposer() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_COMPOSER_OBSELETE);
    else frameData = extractTextFrameData(ID_COMPOSER);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the composer by replacing the {@code TCOM} frame, written in ISO-8859-1 (encoding 0). Does
   * nothing when the value is null or empty.
   *
   * @param composer the new composer
   */
  public void setComposer(String composer) {
    if (composer != null && composer.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, composer));
      addFrame(createFrame(ID_COMPOSER, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the original artist (frame {@code TOPE}, {@code TOA} in the obsolete v2.2 layout), or
   * {@code null} when the frame is absent or unreadable.
   */
  public String getOriginalArtist() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_ORIGINAL_ARTIST_OBSELETE);
    else frameData = extractTextFrameData(ID_ORIGINAL_ARTIST);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the original artist by replacing the {@code TOPE} frame, written in ISO-8859-1 (encoding
   * 0). Does nothing when the value is null or empty.
   *
   * @param originalArtist the new original artist
   */
  public void setOriginalArtist(String originalArtist) {
    if (originalArtist != null && originalArtist.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(
              useFrameUnsynchronisation(), new EncodedText((byte) 0, originalArtist));
      addFrame(createFrame(ID_ORIGINAL_ARTIST, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the copyright message (frame {@code TCOP}, {@code TCR} in the obsolete v2.2 layout), or
   * {@code null} when the frame is absent or unreadable.
   */
  public String getCopyright() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_COPYRIGHT_OBSELETE);
    else frameData = extractTextFrameData(ID_COPYRIGHT);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the copyright message by replacing the {@code TCOP} frame, written in ISO-8859-1 (encoding
   * 0). Does nothing when the value is null or empty.
   *
   * @param copyright the new copyright message
   */
  public void setCopyright(String copyright) {
    if (copyright != null && copyright.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, copyright));
      addFrame(createFrame(ID_COPYRIGHT, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the URL of the user-defined link frame ({@code WXXX}, {@code WXX} in the obsolete
   * layout), or {@code null} when absent.
   */
  public String getUrl() {
    ID3v2UrlFrameData frameData;
    if (obseleteFormat) frameData = extractUrlFrameData(ID_URL_OBSELETE);
    else frameData = extractUrlFrameData(ID_URL);
    if (frameData != null) return frameData.getUrl();
    return null;
  }

  /**
   * Sets the URL as a {@code WXXX} frame without a description. Does nothing when the value is null
   * or empty.
   *
   * @param url the new URL
   */
  public void setUrl(String url) {
    if (url != null && url.length() > 0) {
      invalidateDataLength();
      ID3v2UrlFrameData frameData = new ID3v2UrlFrameData(useFrameUnsynchronisation(), null, url);
      addFrame(createFrame(ID_URL, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the encoding software (frame {@code TENC}, {@code TEN} in the obsolete v2.2 layout), or
   * {@code null} when the frame is absent or unreadable.
   */
  public String getEncoder() {
    ID3v2TextFrameData frameData;
    if (obseleteFormat) frameData = extractTextFrameData(ID_ENCODER_OBSELETE);
    else frameData = extractTextFrameData(ID_ENCODER);
    if (frameData != null && frameData.getText() != null) return frameData.getText().toString();
    return null;
  }

  /**
   * Sets the encoding software by replacing the {@code TENC} frame, written in ISO-8859-1 (encoding
   * 0). Does nothing when the value is null or empty.
   *
   * @param encoder the new encoding software
   */
  public void setEncoder(String encoder) {
    if (encoder != null && encoder.length() > 0) {
      invalidateDataLength();
      ID3v2TextFrameData frameData =
          new ID3v2TextFrameData(useFrameUnsynchronisation(), new EncodedText((byte) 0, encoder));
      addFrame(createFrame(ID_ENCODER, frameData.toBytes()), true);
    }
  }

  /**
   * Returns the image bytes of the first attached picture frame ({@code APIC}, {@code PIC} in the
   * obsolete layout), or {@code null} when absent.
   */
  public byte[] getAlbumImage() {
    ID3v2PictureFrameData frameData;
    if (obseleteFormat) frameData = createPictureFrameData(ID_IMAGE_OBSELETE);
    else frameData = createPictureFrameData(ID_IMAGE);
    if (frameData != null) return frameData.getImageData();
    return null;
  }

  /**
   * Sets the album picture as an {@code APIC} frame of picture type 0 without description,
   * replacing the existing one. Does nothing unless both arguments are non-empty.
   *
   * @param albumImage the image file bytes
   * @param mimeType the MIME type, such as {@code image/jpeg}
   */
  public void setAlbumImage(byte[] albumImage, String mimeType) {
    if (albumImage != null && albumImage.length > 0 && mimeType != null && mimeType.length() > 0) {
      invalidateDataLength();
      ID3v2PictureFrameData frameData =
          new ID3v2PictureFrameData(
              useFrameUnsynchronisation(), mimeType, (byte) 0, null, albumImage);
      addFrame(createFrame(ID_IMAGE, frameData.toBytes()), true);
    }
  }

  /** Returns the MIME type of the first attached picture, or {@code null} when absent. */
  public String getAlbumImageMimeType() {
    ID3v2PictureFrameData frameData;
    if (obseleteFormat) frameData = createPictureFrameData(ID_IMAGE_OBSELETE);
    else frameData = createPictureFrameData(ID_IMAGE);
    if (frameData != null && frameData.getMimeType() != null) return frameData.getMimeType();
    return null;
  }

  /**
   * Removes every frame with the given ID and resets the cached size.
   *
   * @param id the frame ID, such as {@code APIC}
   */
  public void clearFrameSet(String id) {
    if (frameSets.remove(id) != null) {
      invalidateDataLength();
    }
  }

  private ID3v2TextFrameData extractTextFrameData(String id) {
    ID3v2FrameSet frameSet = frameSets.get(id);
    if (frameSet != null) {
      ID3v2Frame frame = frameSet.getFrames().get(0);
      ID3v2TextFrameData frameData;
      try {
        frameData = new ID3v2TextFrameData(useFrameUnsynchronisation(), frame.getData());
        return frameData;
      } catch (InvalidDataException e) {
        // do nothing
      }
    }
    return null;
  }

  private ID3v2UrlFrameData extractUrlFrameData(String id) {
    ID3v2FrameSet frameSet = frameSets.get(id);
    if (frameSet != null) {
      ID3v2Frame frame = frameSet.getFrames().get(0);
      ID3v2UrlFrameData frameData;
      try {
        frameData = new ID3v2UrlFrameData(useFrameUnsynchronisation(), frame.getData());
        return frameData;
      } catch (InvalidDataException e) {
        // do nothing
      }
    }
    return null;
  }

  private ID3v2CommentFrameData extractCommentFrameData(String id, boolean itunes) {
    ID3v2FrameSet frameSet = frameSets.get(id);
    if (frameSet != null) {
      for (ID3v2Frame frame : frameSet.getFrames()) {
        ID3v2CommentFrameData frameData = commentFrameData(frame, itunes);
        if (frameData != null) return frameData;
      }
    }
    return null;
  }

  /**
   * The frame's comment if it is the kind asked for, else null: the iTunes comment is described
   * "iTunNORM", and the comment is any whose description doesn't start with "iTun".
   */
  private ID3v2CommentFrameData commentFrameData(ID3v2Frame frame, boolean itunes) {
    ID3v2CommentFrameData frameData;
    try {
      frameData = new ID3v2CommentFrameData(useFrameUnsynchronisation(), frame.getData());
    } catch (InvalidDataException e) {
      return null;
    }
    // null when the description's bytes don't decode: not an iTunes comment then.
    String description = frameData.getDescription().toString();
    if (itunes) {
      return ITUNES_COMMENT_DESCRIPTION.equals(description) ? frameData : null;
    }
    return description != null && description.startsWith("iTun") ? null : frameData;
  }

  /**
   * Replaces the comment, or the iTunes comment, and keeps the other. Both are COMM frames, so
   * replacing the whole frame set made each setter delete what the other had set.
   */
  private void replaceCommentFrame(ID3v2CommentFrameData frameData, boolean itunes) {
    ID3v2FrameSet frameSet = frameSets.get(ID_COMMENT);
    if (frameSet != null) {
      frameSet.getFrames().removeIf(frame -> commentFrameData(frame, itunes) != null);
    }
    addFrame(createFrame(ID_COMMENT, frameData.toBytes()), false);
  }

  private ID3v2PictureFrameData createPictureFrameData(String id) {
    ID3v2FrameSet frameSet = frameSets.get(id);
    if (frameSet != null) {
      ID3v2Frame frame = frameSet.getFrames().get(0);
      ID3v2PictureFrameData frameData;
      try {
        if (obseleteFormat)
          frameData =
              new ID3v2ObseletePictureFrameData(useFrameUnsynchronisation(), frame.getData());
        else frameData = new ID3v2PictureFrameData(useFrameUnsynchronisation(), frame.getData());
        return frameData;
      } catch (InvalidDataException e) {
        // do nothing
      }
    }
    return null;
  }

  /** Tags are equal when their flags, sizes, version and frames are equal. */
  public boolean equals(Object obj) {
    if (!(obj instanceof AbstractID3v2Tag)) return false;
    if (super.equals(obj)) return true;
    AbstractID3v2Tag other = (AbstractID3v2Tag) obj;
    if (unsynchronisation != other.unsynchronisation) return false;
    if (extendedHeader != other.extendedHeader) return false;
    if (experimental != other.experimental) return false;
    if (footer != other.footer) return false;
    if (compression != other.compression) return false;
    if (dataLength != other.dataLength) return false;
    if (extendedHeaderLength != other.extendedHeaderLength) return false;
    if (version == null) {
      if (other.version != null) return false;
    } else if (other.version == null) return false;
    else if (!version.equals(other.version)) return false;
    if (frameSets == null && other.frameSets != null) {
      return false;
    } else if (other.frameSets == null) return false;
    else return frameSets.equals(other.frameSets);
  }
}
