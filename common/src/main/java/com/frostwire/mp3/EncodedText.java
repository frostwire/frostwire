package com.frostwire.mp3;

import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.*;
import java.util.Arrays;

/**
 * A piece of ID3v2 text together with the encoding byte that says how it is stored. The raw bytes
 * are kept as read, so text can be copied back into a frame unchanged. Not thread-safe.
 */
public class EncodedText {
  /** ID3v2 encoding byte 0: ISO-8859-1, terminated by one zero byte. */
  public static final byte TEXT_ENCODING_ISO_8859_1 = 0;

  /** ID3v2 encoding byte 1: UTF-16 with a byte order mark, terminated by two zero bytes. */
  public static final byte TEXT_ENCODING_UTF_16 = 1;

  /**
   * ID3v2 encoding byte 2 (ID3v2.4 only): UTF-16 big endian without a byte order mark, terminated
   * by two zero bytes.
   */
  public static final byte TEXT_ENCODING_UTF_16BE = 2;

  /** ID3v2 encoding byte 3 (ID3v2.4 only): UTF-8, terminated by one zero byte. */
  public static final byte TEXT_ENCODING_UTF_8 = 3;

  /** Java charset name for {@link #TEXT_ENCODING_ISO_8859_1}. */
  public static final String CHARSET_ISO_8859_1 = "ISO-8859-1";

  /** Java charset name for {@link #TEXT_ENCODING_UTF_16}. */
  public static final String CHARSET_UTF_16 = "UTF-16";

  /** Java charset name for {@link #TEXT_ENCODING_UTF_16BE}. */
  public static final String CHARSET_UTF_16BE = "UTF-16BE";

  /** Java charset name for {@link #TEXT_ENCODING_UTF_8}. */
  public static final String CHARSET_UTF_8 = "UTF-8";

  private static final String[] characterSets = {
    CHARSET_ISO_8859_1, CHARSET_UTF_16, CHARSET_UTF_16BE, CHARSET_UTF_8
  };
  private byte[] value;
  private byte textEncoding;

  /**
   * Returns {@code textEncoding}, a frame's encoding byte read from a tag, if it is one of the four
   * ID3v2 encodings. Checked while the frame is parsed, so a bad byte rejects the frame instead of
   * making every later read of its text throw.
   */
  public static byte checkTextEncoding(byte textEncoding) throws InvalidDataException {
    if (textEncoding < TEXT_ENCODING_ISO_8859_1 || textEncoding > TEXT_ENCODING_UTF_8) {
      throw new InvalidDataException("Invalid text encoding " + textEncoding);
    }
    return textEncoding;
  }

  /**
   * Wraps text bytes that are already encoded.
   *
   * @param textEncoding the ID3v2 encoding byte of {@code value}; not validated here
   * @param value the encoded bytes, without terminator; kept, not copied
   */
  public EncodedText(byte textEncoding, byte[] value) {
    this.textEncoding = textEncoding;
    this.value = value;
  }

  /**
   * Encodes a string with the charset of the given encoding byte, falling back to UTF-8 bytes when
   * the string has characters the charset cannot hold.
   *
   * @param textEncoding the ID3v2 encoding byte, 0 to 3
   * @param ascii the text to encode
   * @throws IllegalArgumentException when {@code textEncoding} is not 0 to 3
   */
  public EncodedText(byte textEncoding, String ascii) {
    this.textEncoding = textEncoding;
    value = stringToUnicodeBytes(ascii, characterSetForTextEncoding(textEncoding));
  }

  /**
   * Decodes bytes and cuts the result at the first NUL character.
   *
   * @param bytes the encoded text
   * @param characterSet a Java charset name, such as {@link #CHARSET_UTF_16}
   * @return the decoded text, or {@code null} when the bytes are not valid in that charset
   */
  public static String unicodeBytesToString(byte[] bytes, String characterSet) {
    Charset charset = Charset.forName(characterSet);
    CharsetDecoder decoder = charset.newDecoder();
    try {
      CharBuffer cbuf = decoder.decode(ByteBuffer.wrap(bytes));
      String s = cbuf.toString();
      int length = s.indexOf(0);
      if (length == -1) return s;
      return s.substring(0, length);
    } catch (CharacterCodingException e) {
      return null;
    }
  }

  /**
   * Encodes text; characters the charset cannot represent make the whole string fall back to UTF-8
   * bytes.
   *
   * @param s the text
   * @param characterSet a Java charset name
   * @return the encoded bytes
   */
  public static byte[] stringToUnicodeBytes(String s, String characterSet) {
    Charset charset = Charset.forName(characterSet);
    CharsetEncoder encoder = charset.newEncoder();
    ByteBuffer byteBuffer;
    try {
      byteBuffer = encoder.encode(CharBuffer.wrap(s));
      return BufferTools.copyBuffer(byteBuffer.array(), 0, byteBuffer.limit());
    } catch (CharacterCodingException e) {
      return stringToUTF8Bytes(s);
    }
  }

  private static byte[] stringToUTF8Bytes(String s) {
    return s.getBytes(StandardCharsets.UTF_8);
  }

  private String characterSetForTextEncoding(byte textEncoding) {
    try {
      return characterSets[textEncoding];
    } catch (ArrayIndexOutOfBoundsException e) {
      throw new IllegalArgumentException("Invalid text encoding " + textEncoding);
    }
  }

  /** Returns the ID3v2 encoding byte (0 to 3) that describes {@link #toBytes()}. */
  public byte getTextEncoding() {
    return textEncoding;
  }

  /**
   * Changes the encoding byte only; the stored bytes are not re-encoded, so use it only to correct
   * a wrong label.
   *
   * @param textEncoding the ID3v2 encoding byte
   */
  public void setTextEncoding(byte textEncoding) {
    this.textEncoding = textEncoding;
  }

  /** Returns the encoded bytes without terminator, the array itself and not a copy. */
  public byte[] toBytes() {
    return value;
  }

  /** Returns the decoded text, or {@code null} when the bytes are invalid for their encoding. */
  public String toString() {
    return unicodeBytesToString(value, characterSetForTextEncoding(textEncoding));
  }

  /**
   * Returns the Java charset name for this text's encoding byte.
   *
   * @throws IllegalArgumentException when the encoding byte is not 0 to 3
   */
  public String getCharacterSet() {
    return characterSetForTextEncoding(textEncoding);
  }

  /** Two texts are equal when they have the same encoding byte and the same bytes. */
  public boolean equals(Object obj) {
    if (!(obj instanceof EncodedText)) return false;
    if (super.equals(obj)) return true;
    EncodedText other = (EncodedText) obj;
    if (textEncoding != other.textEncoding) return false;
    return Arrays.equals(value, other.value);
  }

  @Override
  public int hashCode() {
    return 31 * textEncoding + Arrays.hashCode(value);
  }
}
