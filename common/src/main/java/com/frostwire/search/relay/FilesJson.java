/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search.relay;

import com.frostwire.util.Logger;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;

/**
 * The list of files stored with an indexed torrent, a JSON array of objects with a {@code path} and
 * a {@code size}.
 */
public final class FilesJson {
  private static final Logger LOG = Logger.getLogger(FilesJson.class);

  private FilesJson() {}

  /**
   * One file of a stored list.
   *
   * @param path the file's path in the torrent, never empty
   * @param size its size in bytes, 0 when the list does not say
   */
  public record FileEntry(String path, long size) {}

  /**
   * Reads the files of a stored list, one entry at a time. A tree of the whole list takes several
   * times its size, and a torrent can have hundreds of thousands of files.
   *
   * <p>A list with a syntax error has no files. An entry without a path is skipped, and one with a
   * value of the wrong kind ends the list there. Reading stops after {@code maxFiles} files, so
   * nothing past them is checked, not even its syntax.
   *
   * @param json the stored list, null or empty for no files
   * @param maxFiles how many files to return at most
   * @return the files, in the order of the list
   */
  public static List<FileEntry> parse(String json, int maxFiles) {
    List<FileEntry> files = new ArrayList<>();
    if (json == null || json.isEmpty() || "[]".equals(json)) {
      return files;
    }
    try (JsonReader reader = new JsonReader(new StringReader(json))) {
      reader.setStrictness(Strictness.LENIENT);
      reader.beginArray();
      // The cap goes first: hasNext() already reads on, and fails on a list that ends there.
      while (files.size() < maxFiles && reader.hasNext()) {
        JsonElement element = JsonParser.parseReader(reader);
        try {
          FileEntry file = toFile(element.getAsJsonObject());
          if (file != null) {
            files.add(file);
          }
        } catch (RuntimeException e) {
          LOG.warn("Stopped at an unexpected value after " + files.size() + " files", e);
          return files;
        }
      }
      if (files.size() >= maxFiles) {
        return files;
      }
      reader.endArray();
      reader.setStrictness(Strictness.LEGACY_STRICT);
      if (reader.peek() != JsonToken.END_DOCUMENT) {
        throw new JsonParseException("Text after the end of the list");
      }
      return files;
    } catch (IOException | JsonParseException | IllegalStateException e) {
      // Gson wraps this one. Running out of memory says nothing about the list.
      if (e.getCause() instanceof OutOfMemoryError) {
        throw (OutOfMemoryError) e.getCause();
      }
      LOG.warn("Unreadable file list of " + json.length() + " characters", e);
      return new ArrayList<>();
    }
  }

  private static FileEntry toFile(JsonObject entry) {
    JsonElement path = entry.get("path");
    if (path == null || path.isJsonNull() || path.getAsString().isEmpty()) {
      return null;
    }
    JsonElement size = entry.get("size");
    return new FileEntry(
        path.getAsString(), size == null || size.isJsonNull() ? 0 : size.getAsLong());
  }

  static String minimal(int fileCount, long totalSize) {
    if (fileCount <= 0) {
      fileCount = 1;
    }
    long per = totalSize > 0 && fileCount > 0 ? totalSize / fileCount : 0;
    return "[" + singleEntry(fileCount == 1 ? null : "a.bin", per) + "]";
  }

  private static String singleEntry(String name, long size) {
    StringBuilder sb = new StringBuilder(64);
    sb.append("{");
    sb.append("\"size\":").append(size);
    if (name != null) {
      sb.append(",\"path\":\"").append(name).append("\"");
    }
    sb.append("}");
    return sb.toString();
  }
}
