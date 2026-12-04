package com.andrew.apollo.format;

import android.text.TextUtils;

/** Helper that upper-cases (title-cases) the first letter of each word of a string. */
public class Capitalize {

  /** Not meant to be instantiated: all methods are static. */
  public Capitalize() {}

  /**
   * Title-cases the first character of every whitespace-separated word of {@code str}, leaving the
   * rest of each word as it is.
   *
   * @param str the text to capitalize, may be null or empty
   * @return the capitalized text, or {@code str} itself when it is null or empty
   */
  public static String capitalize(String str) {
    return capitalize(str, null);
  }

  /**
   * Capitalizes the first character in a string
   *
   * @param str The string to capitalize
   * @param delimiters The delimiters
   * @return A captitalized string
   */
  public static String capitalize(String str, char... delimiters) {
    final int delimLen = delimiters == null ? -1 : delimiters.length;
    if (TextUtils.isEmpty(str) || delimLen == 0) {
      return str;
    }
    final char[] buffer = str.toCharArray();
    boolean capitalizeNext = true;
    for (int i = 0; i < buffer.length; i++) {
      char ch = buffer[i];
      if (isDelimiter(ch, delimiters)) {
        capitalizeNext = true;
      } else if (capitalizeNext) {
        buffer[i] = Character.toTitleCase(ch);
        capitalizeNext = false;
      }
    }
    return new String(buffer);
  }

  /**
   * Is the character a delimiter.
   *
   * @param ch the character to check
   * @param delimiters the delimiters
   * @return true if it is a delimiter
   */
  private static boolean isDelimiter(char ch, char[] delimiters) {
    if (delimiters == null) {
      return Character.isWhitespace(ch);
    }
    for (char delimiter : delimiters) {
      if (ch == delimiter) {
        return true;
      }
    }
    return false;
  }
}
