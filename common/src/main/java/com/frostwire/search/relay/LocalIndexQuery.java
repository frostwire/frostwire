/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/** The words required for a local torrent or file match. */
public final class LocalIndexQuery {
  private final Set<String> words = new LinkedHashSet<>();

  /** Splits on everything except Unicode letters and digits. Null gives no words. */
  public LocalIndexQuery(String query) {
    if (query == null) return;
    String text = query.toLowerCase(Locale.ROOT);
    int start = 0;
    for (int i = 0; i < text.length(); ) {
      int cp = text.codePointAt(i);
      int next = i + Character.charCount(cp);
      if (!Character.isLetterOrDigit(cp)) {
        if (start < i) words.add(text.substring(start, i));
        start = next;
      }
      i = next;
    }
    if (start < text.length()) words.add(text.substring(start));
  }

  /** Returns distinct lowercase words in order of first occurrence. */
  public Set<String> words() {
    return Collections.unmodifiableSet(words);
  }

  /** Quotes each word for FTS5 MATCH so operators such as OR are literal words. */
  public String match() {
    return words.isEmpty() ? "" : "\"" + String.join("\" \"", words) + "\"";
  }
}
