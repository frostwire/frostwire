/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * The form in which search keywords are compared with the names of search results, transfers and
 * files: accents removed and lower case, so "canción" finds "CANCION".
 *
 * <p>The search box and the Library search each did this with {@code
 * String.replaceAll("\\p{InCombiningDiacriticalMarks}+", "")}, which compiles the regex on every
 * call, for every keyword and every result, on the EDT. The first compile of a Unicode block also
 * initializes {@code Character.UnicodeBlock}, several hundred objects: on a slow machine the first
 * search froze there (Icebase #914536b5767d, frostwire/frostwire#1521). The pattern is compiled
 * once here, and {@link JdkWarmUp} runs it at startup, off the EDT.
 */
public final class SearchText {

  private static final Pattern COMBINING_MARKS =
      Pattern.compile("\\p{InCombiningDiacriticalMarks}+");

  private static final Pattern WHITE_SPACE = Pattern.compile("\\s+");

  private SearchText() {}

  /**
   * {@code text} without accents (its NFKD form without combining accents), in lower case, and with
   * the Turkish ı as i. What isn't an accent is put together again: 가 must not be found in 각, nor は
   * in ば.
   */
  public static String normalize(String text) {
    String decomposed = Normalizer.normalize(text, Normalizer.Form.NFKD);
    String plain = COMBINING_MARKS.matcher(decomposed).replaceAll("");
    return Normalizer.normalize(plain, Normalizer.Form.NFC)
        .toLowerCase(Locale.US)
        .replace('ı', 'i');
  }

  /**
   * Whether a text contains every word of {@code query}, in any order and also inside its own
   * words, compared as {@link #normalize} writes them. A query without words accepts every text.
   *
   * @param query what the user typed; null is the same as empty
   */
  public static Predicate<String> everyWord(String query) {
    if (query == null || query.isBlank()) {
      return text -> true;
    }
    String[] words = WHITE_SPACE.split(normalize(query).strip());
    return text -> {
      String normalized = normalize(text);
      return Arrays.stream(words).allMatch(normalized::contains);
    };
  }
}
