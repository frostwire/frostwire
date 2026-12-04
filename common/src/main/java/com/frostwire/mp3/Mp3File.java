package com.frostwire.mp3;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.HashMap;
import java.util.Map;

/**
 * An MP3 file read from disk: its ID3v2 tag at the start, the run of MPEG audio frames (with an
 * optional Xing/Info VBR header frame first), an optional custom block after the audio and an
 * optional ID3v1 tag in the last 128 bytes. Construction reads the file and blocks on disk I/O, so
 * call it from a background thread. Offsets are byte positions in the file. Tags can be changed and
 * the result written with {@link #save(String)}, which never overwrites the source file. Not
 * thread-safe.
 */
public class Mp3File extends FileWrapper {
  private static final int DEFAULT_BUFFER_LENGTH = 65536;
  private static final int MINIMUM_BUFFER_LENGTH = 40;
  private static final int XING_MARKER_OFFSET_1 = 13;
  private static final int XING_MARKER_OFFSET_2 = 21;
  private static final int XING_MARKER_OFFSET_3 = 36;

  /** Size in bytes of the read buffer used when scanning and copying the file. */
  protected int bufferLength;

  private int xingOffset = -1;
  private int startOffset = -1;
  private int endOffset = -1;
  private int frameCount = 0;
  private Map<Integer, MutableInteger> bitrates = new HashMap<Integer, MutableInteger>();
  private int xingBitrate;
  private double bitrate = 0;
  private String channelMode;
  private String emphasis;
  private String layer;
  private String modeExtension;
  private int sampleRate;
  private boolean copyright;
  private boolean original;
  private String version;
  private ID3v1 id3v1Tag;
  private ID3v2 id3v2Tag;
  private byte[] customTag;
  private boolean scanFile;

  /** For subclasses that fill in their own state; reads nothing. */
  protected Mp3File() {}

  /**
   * Reads and scans an MP3 file with the default 64 KiB buffer, checking every frame.
   *
   * @param filename path of the file
   * @throws IOException when the file does not exist, cannot be read or is shorter than 128 bytes
   * @throws UnsupportedTagException when the ID3v2 tag has an unsupported version
   * @throws InvalidDataException when no valid MPEG frames are found or the ID3v2 tag is malformed
   */
  public Mp3File(String filename)
      throws IOException, UnsupportedTagException, InvalidDataException {
    this(filename, DEFAULT_BUFFER_LENGTH, true);
  }

  /**
   * Reads and scans an MP3 file, checking every frame.
   *
   * @param filename path of the file
   * @param bufferLength read buffer size in bytes, at least 41
   * @throws IOException when the file does not exist, cannot be read or is shorter than 128 bytes
   * @throws UnsupportedTagException when the ID3v2 tag has an unsupported version
   * @throws InvalidDataException when no valid MPEG frames are found or the ID3v2 tag is malformed
   * @throws IllegalArgumentException when the buffer is too small
   */
  public Mp3File(String filename, int bufferLength)
      throws IOException, UnsupportedTagException, InvalidDataException {
    this(filename, bufferLength, true);
  }

  /**
   * Reads an MP3 file with the default 64 KiB buffer.
   *
   * @param filename path of the file
   * @param scanFile {@code true} to scan all frames (exact duration, bitrates, custom tag); {@code
   *     false} to stop at the first frame, which is faster but leaves the end offset, duration and
   *     custom tag unset
   * @throws IOException when the file does not exist, cannot be read or is shorter than 128 bytes
   * @throws UnsupportedTagException when the ID3v2 tag has an unsupported version
   * @throws InvalidDataException when no valid MPEG frames are found or the ID3v2 tag is malformed
   */
  public Mp3File(String filename, boolean scanFile)
      throws IOException, UnsupportedTagException, InvalidDataException {
    this(filename, DEFAULT_BUFFER_LENGTH, scanFile);
  }

  /**
   * Reads an MP3 file: the ID3v1 tag, the audio frames, the ID3v2 tag and, when scanning, the
   * custom block after the audio.
   *
   * @param filename path of the file
   * @param bufferLength read buffer size in bytes, at least 41
   * @param scanFile {@code true} to scan all frames; {@code false} to stop at the first frame,
   *     leaving the end offset, duration and custom tag unset
   * @throws IOException when the file does not exist, cannot be read or is shorter than 128 bytes
   * @throws UnsupportedTagException when the ID3v2 tag has an unsupported version
   * @throws InvalidDataException when no valid MPEG frames are found or the ID3v2 tag is malformed
   * @throws IllegalArgumentException when the buffer is too small
   */
  public Mp3File(String filename, int bufferLength, boolean scanFile)
      throws IOException, UnsupportedTagException, InvalidDataException {
    super(filename);
    if (bufferLength < MINIMUM_BUFFER_LENGTH + 1)
      throw new IllegalArgumentException("Buffer too small");
    this.bufferLength = bufferLength;
    this.scanFile = scanFile;
    init();
  }

  private void init() throws IOException, UnsupportedTagException, InvalidDataException {
    try (RandomAccessFile file = new RandomAccessFile(filename, "r")) {
      initId3v1Tag(file);
      scanFile(file);
      if (startOffset < 0) {
        throw new InvalidDataException("No mpegs frames found");
      }
      initId3v2Tag(file);
      if (scanFile) {
        initCustomTag(file);
      }
    }
  }

  /**
   * Finds where the scan for audio frames should begin, past a leading ID3v2 tag if the file starts
   * with one.
   *
   * @param file the open file
   * @return the ID3v2 tag's total length (header plus size in the header), or 0 when the file has
   *     no ID3v2 tag or reading fails
   */
  protected int preScanFile(RandomAccessFile file) {
    byte[] bytes = new byte[AbstractID3v2Tag.HEADER_LENGTH];
    try {
      file.seek(0);
      int bytesRead = file.read(bytes, 0, AbstractID3v2Tag.HEADER_LENGTH);
      if (bytesRead == AbstractID3v2Tag.HEADER_LENGTH) {
        try {
          ID3v2TagFactory.sanityCheckTag(bytes);
          return AbstractID3v2Tag.HEADER_LENGTH
              + BufferTools.unpackSynchsafeInteger(
                  bytes[AbstractID3v2Tag.DATA_LENGTH_OFFSET],
                  bytes[AbstractID3v2Tag.DATA_LENGTH_OFFSET + 1],
                  bytes[AbstractID3v2Tag.DATA_LENGTH_OFFSET + 2],
                  bytes[AbstractID3v2Tag.DATA_LENGTH_OFFSET + 3]);
        } catch (NoSuchTagException | UnsupportedTagException e) {
          // do nothing
        }
      }
    } catch (IOException e) {
      // do nothing
    }
    return 0;
  }

  private void scanFile(RandomAccessFile file) throws IOException, InvalidDataException {
    byte[] bytes = new byte[bufferLength];
    int fileOffset = preScanFile(file);
    file.seek(fileOffset);
    boolean lastBlock = false;
    int lastOffset = fileOffset;
    while (!lastBlock) {
      int bytesRead = file.read(bytes, 0, bufferLength);
      if (bytesRead < bufferLength) lastBlock = true;
      if (bytesRead >= MINIMUM_BUFFER_LENGTH) {
        while (true) {
          try {
            int offset = 0;
            if (startOffset < 0) {
              offset = scanBlockForStart(bytes, bytesRead, fileOffset, offset);
              if (startOffset >= 0 && !scanFile) {
                return;
              }
              lastOffset = startOffset;
            }
            offset = scanBlock(bytes, bytesRead, fileOffset, offset);
            fileOffset += offset;
            file.seek(fileOffset);
            break;
          } catch (InvalidDataException e) {
            if (frameCount < 2) {
              startOffset = -1;
              xingOffset = -1;
              frameCount = 0;
              bitrates.clear();
              lastBlock = false;
              fileOffset = lastOffset + 1;
              if (fileOffset == 0)
                throw new InvalidDataException("Valid start of mpeg frames not found", e);
              file.seek(fileOffset);
              break;
            }
            return;
          }
        }
      }
    }
  }

  private int scanBlockForStart(byte[] bytes, int bytesRead, int absoluteOffset, int offset) {
    while (offset < bytesRead - MINIMUM_BUFFER_LENGTH) {
      if (bytes[offset] == (byte) 0xFF && (bytes[offset + 1] & (byte) 0xE0) == (byte) 0xE0) {
        try {
          MpegFrame frame =
              new MpegFrame(bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3]);
          if (xingOffset < 0 && isXingFrame(bytes, offset)) {
            xingOffset = absoluteOffset + offset;
            xingBitrate = frame.getBitrate();
            offset += frame.getLengthInBytes();
          } else {
            startOffset = absoluteOffset + offset;
            channelMode = frame.getChannelMode();
            emphasis = frame.getEmphasis();
            layer = frame.getLayer();
            modeExtension = frame.getModeExtension();
            sampleRate = frame.getSampleRate();
            version = frame.getVersion();
            copyright = frame.isCopyright();
            original = frame.isOriginal();
            frameCount++;
            addBitrate(frame.getBitrate());
            offset += frame.getLengthInBytes();
            return offset;
          }
        } catch (InvalidDataException e) {
          offset++;
        }
      } else {
        offset++;
      }
    }
    return offset;
  }

  private int scanBlock(byte[] bytes, int bytesRead, int absoluteOffset, int offset)
      throws InvalidDataException {
    while (offset < bytesRead - MINIMUM_BUFFER_LENGTH) {
      MpegFrame frame =
          new MpegFrame(bytes[offset], bytes[offset + 1], bytes[offset + 2], bytes[offset + 3]);
      sanityCheckFrame(frame, absoluteOffset + offset);
      int newEndOffset = absoluteOffset + offset + frame.getLengthInBytes() - 1;
      if (newEndOffset < maxEndOffset()) {
        endOffset = absoluteOffset + offset + frame.getLengthInBytes() - 1;
        frameCount++;
        addBitrate(frame.getBitrate());
        offset += frame.getLengthInBytes();
      } else {
        break;
      }
    }
    return offset;
  }

  private int maxEndOffset() {
    int maxEndOffset = (int) getLength();
    if (hasId3v1Tag()) maxEndOffset -= ID3v1Tag.TAG_LENGTH;
    return maxEndOffset;
  }

  private boolean isXingFrame(byte[] bytes, int offset) {
    if (bytes.length >= offset + XING_MARKER_OFFSET_1 + 3) {
      if ("Xing".equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_1, 4)))
        return true;
      if ("Info".equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_1, 4)))
        return true;
      if (bytes.length >= offset + XING_MARKER_OFFSET_2 + 3) {
        if ("Xing".equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_2, 4)))
          return true;
        if ("Info".equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_2, 4)))
          return true;
        if (bytes.length >= offset + XING_MARKER_OFFSET_3 + 3) {
          if ("Xing"
              .equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_3, 4)))
            return true;
          if ("Info"
              .equals(BufferTools.byteBufferToString(bytes, offset + XING_MARKER_OFFSET_3, 4)))
            return true;
        }
      }
    }
    return false;
  }

  private void sanityCheckFrame(MpegFrame frame, int offset) throws InvalidDataException {
    if (sampleRate != frame.getSampleRate())
      throw new InvalidDataException("Inconsistent frame header");
    if (!layer.equals(frame.getLayer()))
      throw new InvalidDataException("Inconsistent frame header");
    if (!version.equals(frame.getVersion()))
      throw new InvalidDataException("Inconsistent frame header");
    if (offset + frame.getLengthInBytes() > getLength())
      throw new InvalidDataException("Frame would extend beyond end of file");
  }

  private void addBitrate(int bitrate) {
    Integer key = bitrate;
    MutableInteger count = bitrates.get(key);
    if (count != null) {
      count.increment();
    } else {
      bitrates.put(key, new MutableInteger(1));
    }
    this.bitrate = ((this.bitrate * (frameCount - 1)) + bitrate) / frameCount;
  }

  private void initId3v1Tag(RandomAccessFile file) throws IOException {
    byte[] bytes = new byte[ID3v1Tag.TAG_LENGTH];
    file.seek(getLength() - ID3v1Tag.TAG_LENGTH);
    int bytesRead = file.read(bytes, 0, ID3v1Tag.TAG_LENGTH);
    if (bytesRead < ID3v1Tag.TAG_LENGTH) throw new IOException("Not enough bytes read");
    try {
      id3v1Tag = new ID3v1Tag(bytes);
    } catch (NoSuchTagException e) {
      id3v1Tag = null;
    }
  }

  private void initId3v2Tag(RandomAccessFile file)
      throws IOException, UnsupportedTagException, InvalidDataException {
    if (xingOffset == 0 || startOffset == 0) {
      id3v2Tag = null;
    } else {
      int bufferLength;
      if (hasXingFrame()) bufferLength = xingOffset;
      else bufferLength = startOffset;
      byte[] bytes = new byte[bufferLength];
      file.seek(0);
      int bytesRead = file.read(bytes, 0, bufferLength);
      if (bytesRead < bufferLength) throw new IOException("Not enough bytes read");
      try {
        id3v2Tag = ID3v2TagFactory.createTag(bytes);
      } catch (NoSuchTagException e) {
        id3v2Tag = null;
      }
    }
  }

  private void initCustomTag(RandomAccessFile file) throws IOException {
    int bufferLength = (int) (getLength() - (endOffset + 1));
    if (hasId3v1Tag()) bufferLength -= ID3v1Tag.TAG_LENGTH;
    if (bufferLength <= 0) {
      customTag = null;
    } else {
      customTag = new byte[bufferLength];
      file.seek(endOffset + 1);
      int bytesRead = file.read(customTag, 0, bufferLength);
      if (bytesRead < bufferLength) throw new IOException("Not enough bytes read");
    }
  }

  /** Returns the number of MPEG audio frames found by the scan, not counting a Xing/Info frame. */
  public int getFrameCount() {
    return frameCount;
  }

  /** Returns the file offset of the first audio frame, or {@code -1} when none was found. */
  public int getStartOffset() {
    return startOffset;
  }

  /**
   * Returns the file offset of the last byte of the last audio frame found. Stays {@code -1} when
   * the file was opened with {@code scanFile} false, since the scan then stops at the first frame.
   */
  public int getEndOffset() {
    return endOffset;
  }

  /**
   * Returns the duration in milliseconds, estimated from the audio size in bytes and the average
   * bitrate over all frames. Meaningful only when the whole file was scanned.
   */
  public long getLengthInMilliseconds() {
    double d = 8 * (endOffset - startOffset);
    return (long) ((d / bitrate) + 0.5);
  }

  /** Returns the duration rounded to whole seconds, from {@link #getLengthInMilliseconds()}. */
  public long getLengthInSeconds() {
    return ((getLengthInMilliseconds() + 500) / 1000);
  }

  /** Returns whether frames with more than one bitrate were found, which means variable bitrate. */
  public boolean isVbr() {
    return bitrates.size() > 1;
  }

  /** Returns the average bitrate in kilobits per second over all scanned frames, rounded. */
  public int getBitrate() {
    return (int) (bitrate + 0.5);
  }

  /**
   * Returns how many frames were seen at each bitrate (kilobits per second). The live map, not a
   * copy.
   */
  public Map<Integer, MutableInteger> getBitrates() {
    return bitrates;
  }

  /**
   * Returns the channel mode of the first audio frame, one of {@code MpegFrame.CHANNEL_MODE_*};
   * {@code null} if none was found.
   */
  public String getChannelMode() {
    return channelMode;
  }

  /** Returns the copyright bit of the first audio frame. */
  public boolean isCopyright() {
    return copyright;
  }

  /** Returns the emphasis of the first audio frame, one of {@code MpegFrame.EMPHASIS_*}. */
  public String getEmphasis() {
    return emphasis;
  }

  /** Returns the MPEG layer of the first audio frame ({@code I}, {@code II} or {@code III}). */
  public String getLayer() {
    return layer;
  }

  /**
   * Returns the mode extension of the first audio frame, one of {@code MpegFrame.MODE_EXTENSION_*}.
   */
  public String getModeExtension() {
    return modeExtension;
  }

  /** Returns the original bit of the first audio frame. */
  public boolean isOriginal() {
    return original;
  }

  /**
   * Returns the sampling frequency in hertz of the first audio frame; later frames with a different
   * rate end the scan.
   */
  public int getSampleRate() {
    return sampleRate;
  }

  /** Returns the MPEG version of the first audio frame, such as {@code "1.0"}. */
  public String getVersion() {
    return version;
  }

  /**
   * Returns whether a Xing or Info frame (the VBR header some encoders put before the audio) was
   * found.
   */
  public boolean hasXingFrame() {
    return (xingOffset >= 0);
  }

  /** Returns the file offset of the Xing/Info frame, or {@code -1} when there is none. */
  public int getXingOffset() {
    return xingOffset;
  }

  /**
   * Returns the bitrate in kilobits per second declared by the Xing/Info frame's own MPEG header.
   */
  public int getXingBitrate() {
    return xingBitrate;
  }

  /** Returns whether the file has an ID3v1 tag in its last 128 bytes. */
  public boolean hasId3v1Tag() {
    return id3v1Tag != null;
  }

  /** Returns the ID3v1 tag, or {@code null} when the file has none. */
  public ID3v1 getId3v1Tag() {
    return id3v1Tag;
  }

  /**
   * Replaces the ID3v1 tag to be written by {@link #save(String)}.
   *
   * @param id3v1Tag the new tag, or {@code null} to drop it
   */
  public void setId3v1Tag(ID3v1 id3v1Tag) {
    this.id3v1Tag = id3v1Tag;
  }

  /** Returns whether the file starts with an ID3v2 tag. */
  public boolean hasId3v2Tag() {
    return id3v2Tag != null;
  }

  /** Returns the ID3v2 tag, or {@code null} when the file has none. */
  public ID3v2 getId3v2Tag() {
    return id3v2Tag;
  }

  /**
   * Replaces the ID3v2 tag to be written by {@link #save(String)}.
   *
   * @param id3v2Tag the new tag, or {@code null} to drop it
   */
  public void setId3v2Tag(ID3v2 id3v2Tag) {
    this.id3v2Tag = id3v2Tag;
  }

  /** Returns whether there are bytes between the last audio frame and the ID3v1 tag. */
  public boolean hasCustomTag() {
    return customTag != null;
  }

  /**
   * Returns the bytes between the last audio frame and the ID3v1 tag (or the file end), or {@code
   * null} when there are none or the file was not fully scanned.
   */
  public byte[] getCustomTag() {
    return customTag;
  }

  /**
   * Replaces the custom block to be written by {@link #save(String)}.
   *
   * @param customTag the bytes to write after the audio, or {@code null} for none
   */
  public void setCustomTag(byte[] customTag) {
    this.customTag = customTag;
  }

  /**
   * Writes a new file: the ID3v2 tag, the audio frames copied from the original (starting at the
   * Xing/Info frame when there is one), the custom block and the ID3v1 tag, each only when present.
   * Blocks on disk I/O.
   *
   * @param newFilename path of the file to write; must differ from the source file name, compared
   *     ignoring case
   * @throws IOException when writing or reading fails
   * @throws NotSupportedException when a tag cannot be serialised
   * @throws IllegalArgumentException when {@code newFilename} is the source file name
   */
  public void save(String newFilename) throws IOException, NotSupportedException {
    if (filename.compareToIgnoreCase(newFilename) == 0) {
      throw new IllegalArgumentException("Save filename same as source filename");
    }
    try (RandomAccessFile saveFile = new RandomAccessFile(newFilename, "rw")) {
      if (hasId3v2Tag()) {
        saveFile.write(id3v2Tag.toBytes());
      }
      saveMpegFrames(saveFile);
      if (hasCustomTag()) {
        saveFile.write(customTag);
      }
      if (hasId3v1Tag()) {
        saveFile.write(id3v1Tag.toBytes());
      }
    }
  }

  private void saveMpegFrames(RandomAccessFile saveFile) throws IOException {
    int filePos = xingOffset;
    if (filePos < 0) filePos = startOffset;
    if (filePos < 0) return;
    if (endOffset < filePos) return;
    try (RandomAccessFile file = new RandomAccessFile(filename, "r")) {
      byte[] bytes = new byte[bufferLength];
      file.seek(filePos);
      while (true) {
        int bytesRead = file.read(bytes, 0, bufferLength);
        if (filePos + bytesRead <= endOffset) {
          saveFile.write(bytes, 0, bytesRead);
          filePos += bytesRead;
        } else {
          saveFile.write(bytes, 0, endOffset - filePos + 1);
          break;
        }
      }
    }
  }
}
