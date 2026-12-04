/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.util.PlaybackUtil;
import com.google.gson.JsonObject;
import java.io.File;
import java.util.Set;

/**
 * Converts library files to the JSON the MCP library tools return and classifies them by file
 * extension.
 */
public final class LibraryAdapter {

  private static final Set<String> AUDIO_EXT =
      Set.of("mp3", "ogg", "flac", "wav", "aac", "m4a", "wma", "opus");
  private static final Set<String> VIDEO_EXT =
      Set.of("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v");
  private static final Set<String> IMAGE_EXT =
      Set.of("jpg", "jpeg", "png", "gif", "bmp", "svg", "webp");
  private static final Set<String> DOC_EXT =
      Set.of("pdf", "doc", "docx", "txt", "odt", "rtf", "epub");
  private static final Set<String> TORRENT_EXT = Set.of("torrent");

  private LibraryAdapter() {}

  /**
   * Classifies a file extension, case-insensitively and without the dot.
   *
   * @param extension for example {@code mp3}; may be null or empty
   * @return one of {@code audio}, {@code video}, {@code images}, {@code documents}, {@code
   *     torrents} or {@code other}
   */
  public static String getMediaType(String extension) {
    if (extension == null || extension.isEmpty()) {
      return "other";
    }
    String ext = extension.toLowerCase();
    if (AUDIO_EXT.contains(ext)) return "audio";
    if (VIDEO_EXT.contains(ext)) return "video";
    if (IMAGE_EXT.contains(ext)) return "images";
    if (DOC_EXT.contains(ext)) return "documents";
    if (TORRENT_EXT.contains(ext)) return "torrents";
    return "other";
  }

  /**
   * Describes a file as JSON with {@code name}, {@code path} (absolute), {@code size} in bytes,
   * {@code lastModified} (epoch milliseconds), {@code extension}, {@code mediaType} and whether the
   * player can play it ({@code playable}). Reads the file's metadata from disk.
   *
   * @param file the file to describe
   */
  public static JsonObject toFileJson(File file) {
    JsonObject json = new JsonObject();
    json.addProperty("name", file.getName());
    json.addProperty("path", file.getAbsolutePath());
    json.addProperty("size", file.length());
    json.addProperty("lastModified", file.lastModified());
    String ext = "";
    String name = file.getName();
    int dotIdx = name.lastIndexOf('.');
    if (dotIdx >= 0 && dotIdx < name.length() - 1) {
      ext = name.substring(dotIdx + 1);
    }
    json.addProperty("extension", ext);
    json.addProperty("mediaType", getMediaType(ext));
    json.addProperty("playable", PlaybackUtil.isPlayableFile(name));
    return json;
  }
}
