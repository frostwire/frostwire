package com.limegroup.gnutella.util;

import java.util.NoSuchElementException;

/**
 * A tokenizer like {@link java.util.StringTokenizer} that keeps text between double quotes together
 * as part of one token: the quotes themselves are removed, separators inside them are kept, and a
 * backslash escapes a quote inside quotes. The default separator is a space.
 */
public class QuotedStringTokenizer {
  private static final char QUOTE_CHAR = '"';
  private final boolean returnSeparators;
  private final String text;
  private final int maxIndex;
  private String separators;
  private int index;

  /**
   * Constructs a <code>QuotedStringTokenizer</code>.
   *
   * @see java.util.StringTokenizer
   */
  private QuotedStringTokenizer(String text, String separators, boolean returnSeparators) {
    this.text = text;
    this.maxIndex = text.length() - 1;
    this.separators = separators;
    this.returnSeparators = returnSeparators;
  }

  /**
   * Constructs a <code>QuotedStringTokenizer</code>.
   *
   * @see java.util.StringTokenizer
   */
  QuotedStringTokenizer(String text) {
    this(text, " ", false);
  }

  int countTokens() {
    int count = 0;
    int i = index;
    Token token;
    while ((token = nextToken(i)) != null) {
      count++;
      i = token.nextIndex;
    }
    return count;
  }

  /**
   * Changes the separator characters used from now on and returns the next token.
   *
   * @param separators the characters that separate tokens, outside quotes @return the next token
   * @throws java.util.NoSuchElementException if there are no more tokens
   */
  public String nextToken(String separators) {
    this.separators = separators;
    return nextToken();
  }

  /**
   * Returns the next token and advances past it.
   *
   * @return the next token, without its enclosing quotes @throws java.util.NoSuchElementException
   *     if there are no more tokens
   */
  public String nextToken() {
    Token token = nextToken(index);
    if (token != null) {
      index = token.nextIndex;
      return token.text;
    }
    throw new NoSuchElementException();
  }

  private Token nextToken(int index) {
    if (index > maxIndex) {
      return null;
    }
    if (returnSeparators && separators.indexOf(text.charAt(index)) != -1) {
      return new Token(text.substring(index, index + 1), index + 1);
    }
    // lets get started
    int i = index;
    boolean inQuotes = false;
    StringBuilder token = new StringBuilder();
    // eat separators
    while (i <= maxIndex && separators.indexOf(text.charAt(i)) != -1) {
      i++;
    }
    if (i > maxIndex) {
      return null;
    }
    while (i <= maxIndex) {
      char c = text.charAt(i);
      if (separators.indexOf(c) != -1) {
        if (inQuotes) {
          token.append(c);
        } else {
          return new Token(token.toString(), i);
        }
      } else if (c == QUOTE_CHAR) {
        inQuotes = !inQuotes;
      } else if (c == '\\' && inQuotes && i < maxIndex && text.charAt(i + 1) == QUOTE_CHAR) {
        token.append(QUOTE_CHAR);
        i++;
      } else {
        token.append(c);
      }
      i++;
    }
    return new Token(token.toString(), i);
  }

  private class Token {
    final String text;
    final int nextIndex;

    Token(String text, int nextIndex) {
      this.text = text;
      this.nextIndex = nextIndex;
    }
  }
}
