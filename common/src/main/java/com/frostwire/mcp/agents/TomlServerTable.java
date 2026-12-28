/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.agents;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

/**
 * Edits FrostWire's {@code [<configKey>.frostwire]} table in the text of a TOML file, line by line,
 * so that every other line stays as the user wrote it. It is not a full TOML parser: where the
 * server could be set in another form, such as an inline table, it throws instead of guessing.
 */
final class TomlServerTable {

  private final List<String> server;
  // Without the line feed; those of a Windows file still end in a carriage return.
  private final List<String> lines;
  private final String carriageReturn;
  private final BitSet continued = new BitSet();

  TomlServerTable(String text, String configKey) {
    this.server = Arrays.asList(configKey, "frostwire");
    this.lines = new ArrayList<>(Arrays.asList(text.split("\n", -1)));
    boolean windows = (text.contains("\n") ? text : System.lineSeparator()).contains("\r\n");
    this.carriageReturn = windows ? "\r" : "";
  }

  /** Tells whether the server, or a table below it, is in the text. */
  boolean exists() throws IOException {
    return !tables().isEmpty();
  }

  /** Returns the text with the server's URL set. A new server is enabled, an old one as it was. */
  String withUrl(String url) throws IOException {
    int header = -1;
    int urlLine = -1;
    boolean hasEnabled = false;
    for (int[] table : tables()) {
      if (server.equals(tableName(table[0]))) {
        header = table[0];
        urlLine = find("url", table);
        hasEnabled = find("enabled", table) >= 0;
        if (urlLine >= 0 && continued.get(urlLine + 1)) {
          throw new IOException("the URL is written in several lines");
        }
        if (find("command", table) >= 0) {
          throw new IOException("the server runs a command, which can't have a URL too");
        }
      }
    }
    int last = lines.size() - 1;
    if (!lines.get(last).isEmpty()) {
      lines.set(last, lines.get(last) + carriageReturn);
      lines.add("");
    }
    if (header < 0) {
      header = lines.size() - 1;
      if (header > 0 && !lines.get(header - 1).trim().isEmpty()) {
        lines.add(header++, carriageReturn);
      }
      lines.add(header, "[" + String.join(".", server) + "]" + carriageReturn);
    }
    if (urlLine < 0) {
      urlLine = header + 1;
      lines.add(urlLine, "");
    }
    lines.set(urlLine, "url = \"" + url + "\"" + carriageReturn);
    if (!hasEnabled) {
      lines.add(urlLine + 1, "enabled = true" + carriageReturn);
    }
    return String.join("\n", lines);
  }

  /** Returns the text without the server and the tables below it. */
  String without() throws IOException {
    List<int[]> tables = tables();
    for (int i = tables.size() - 1; i >= 0; i--) {
      int start = tables.get(i)[0];
      lines.subList(start, tables.get(i)[1]).clear();
      if (start > 0 && lines.get(start - 1).trim().isEmpty()) {
        lines.remove(start - 1);
      }
    }
    if (!lines.isEmpty() && lines.get(lines.size() - 1).endsWith("\r")) {
      lines.add(""); // a carriage return without its line feed is not TOML
    }
    return String.join("\n", lines);
  }

  private int find(String key, int[] table) throws IOException {
    for (int i = table[0] + 1; i < table[1]; i++) {
      if (Collections.singletonList(key).equals(keyName(i))) {
        return i;
      }
    }
    return -1;
  }

  /**
   * Finds the lines that start inside a string or an array of several lines: what looks like a
   * table there is only text or a value.
   */
  private void findContinuedLines() throws IOException {
    continued.clear();
    String quotes = null; // of the string of several lines that is open
    int brackets = 0;
    for (int n = 0; n < lines.size(); n++) {
      continued.set(n, quotes != null || brackets > 0);
      String line = lines.get(n);
      int i = 0;
      while (i < line.length()) {
        char c = line.charAt(i);
        if (quotes != null) {
          if (line.startsWith(quotes, i)) {
            i += quotes.length();
            // The string may end in one or two quotes of its own.
            while (i < line.length() && line.charAt(i) == quotes.charAt(0)) {
              i++;
            }
            quotes = null;
          } else {
            i += c == '\\' && quotes.charAt(0) == '"' ? 2 : 1;
          }
        } else if (line.startsWith("\"\"\"", i) || line.startsWith("'''", i)) {
          quotes = line.substring(i, i + 3);
          i += 3;
        } else if (c == '"' || c == '\'') {
          i = endOfQuoted(line, i) + 1;
          if (i == 0) {
            throw new IOException("line " + (n + 1) + " has a string without an end");
          }
        } else if (c == '#') {
          break;
        } else {
          if (c == '[' || c == '{') {
            brackets++;
          } else if (c == ']' || c == '}') {
            brackets--;
          }
          i++;
        }
      }
    }
    if (quotes != null || brackets != 0) {
      throw new IOException("a string or an array has no end");
    }
  }

  /**
   * Returns the first line and the end of the server's table and of those below it. Blank lines and
   * comments right before the next table belong to that one.
   */
  private List<int[]> tables() throws IOException {
    findContinuedLines();
    List<int[]> tables = new ArrayList<>();
    List<String> current = new ArrayList<>();
    int start = -1;
    for (int i = 0; i <= lines.size(); i++) {
      List<String> name = i < lines.size() ? tableName(i) : null;
      if (start >= 0 && (name != null || i == lines.size())) {
        int end = i;
        while (end > start + 1 && !continued.get(end - 1) && isBlankOrComment(lines.get(end - 1))) {
          end--;
        }
        tables.add(new int[] {start, end});
        start = -1;
      }
      if (i == lines.size()) {
        break;
      }
      if (name != null) {
        current = name;
        if (isServer(name)) {
          start = i;
          if (name.size() == server.size() && lines.get(i).trim().startsWith("[[")) {
            throw new IOException("line " + (i + 1) + " sets the server as a list");
          }
        }
      } else if (start < 0) {
        List<String> key = keyName(i);
        if (key != null) {
          List<String> full = new ArrayList<>(current);
          full.addAll(key);
          if (isServer(full) || full.equals(server.subList(0, 1))) {
            throw new IOException("line " + (i + 1) + " sets the server without a table");
          }
        }
      }
    }
    return tables;
  }

  private boolean isServer(List<String> name) {
    return name.size() >= server.size() && name.subList(0, server.size()).equals(server);
  }

  private static boolean isBlankOrComment(String line) {
    String text = line.trim();
    return text.isEmpty() || text.startsWith("#");
  }

  /** Returns the parts of the name in a table's header line, null for any other line. */
  private List<String> tableName(int line) throws IOException {
    String text = text(line).trim();
    String close = text.startsWith("[[") ? "]]" : "]";
    if (continued.get(line) || !text.startsWith("[")) {
      return null;
    }
    List<String> name = new ArrayList<>();
    int end = readName(text, close.length(), name);
    if (end < 0 || !text.startsWith(close, end)) {
      return null;
    }
    return isBlankOrComment(text.substring(end + close.length())) ? name : null;
  }

  /** Returns the parts of the key that the line sets, null when it sets none. */
  private List<String> keyName(int line) throws IOException {
    if (continued.get(line)) {
      return null;
    }
    String text = text(line);
    List<String> name = new ArrayList<>();
    int end = readName(text, 0, name);
    return end >= 0 && text.startsWith("=", end) ? name : null;
  }

  private String text(int line) {
    String text = lines.get(line);
    return text.startsWith("\uFEFF") ? text.substring(1) : text; // a byte order mark
  }

  /**
   * Adds the parts of a dotted name, such as {@code a . "b"}, to {@code name}.
   *
   * @return the index of the first character after the name and its spaces, -1 if there is no name
   */
  private static int readName(String text, int from, List<String> name) throws IOException {
    int i = from;
    while (true) {
      i = skipSpaces(text, i);
      if (i >= text.length()) {
        return -1;
      }
      char quote = text.charAt(i);
      int start = i;
      if (quote == '"' || quote == '\'') {
        i = endOfQuoted(text, start);
        if (i < 0) {
          return -1;
        }
        String part = text.substring(start + 1, i);
        String codes = part.replace("\\\\", ""); // without the backslashes of a Windows path
        if (quote == '"' && (codes.contains("\\u") || codes.contains("\\U"))) {
          throw new IOException("a name with a character written as its code");
        }
        name.add(part);
        i++;
      } else {
        while (i < text.length() && isBare(text.charAt(i))) {
          i++;
        }
        if (i == start) {
          return -1;
        }
        name.add(text.substring(start, i));
      }
      i = skipSpaces(text, i);
      if (i >= text.length() || text.charAt(i) != '.') {
        return i;
      }
      i++;
    }
  }

  /** Returns the index of the quote that ends the string starting at {@code start}, or -1. */
  private static int endOfQuoted(String text, int start) {
    char quote = text.charAt(start);
    for (int i = start + 1; i < text.length(); i++) {
      if (text.charAt(i) == quote) {
        return i;
      }
      if (quote == '"' && text.charAt(i) == '\\') {
        i++;
      }
    }
    return -1;
  }

  private static int skipSpaces(String text, int from) {
    int i = from;
    while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
      i++;
    }
    return i;
  }

  private static boolean isBare(char c) {
    return c >= 'a' && c <= 'z'
        || c >= 'A' && c <= 'Z'
        || c >= '0' && c <= '9'
        || c == '_'
        || c == '-';
  }
}
