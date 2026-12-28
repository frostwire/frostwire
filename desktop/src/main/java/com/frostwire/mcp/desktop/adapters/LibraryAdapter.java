/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.mcp.desktop.adapters;

import com.frostwire.jlibtorrent.FileStorage;
import com.frostwire.jlibtorrent.TorrentInfo;
import com.frostwire.util.PlaybackUtil;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.limegroup.gnutella.settings.LibrarySettings;
import com.limegroup.gnutella.settings.SharingSettings;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Converts library files to the JSON the MCP library tools return and classifies them by file
 * extension.
 */
public final class LibraryAdapter {

  private static final Set<String> AUDIO_EXT =
      Set.of("mp3", "ogg", "flac", "wav", "aac", "m4a", "wma", "opus");
  private static final Set<String> VIDEO_EXT =
      Set.of("mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "mpg", "mpeg", "3gp");
  private static final Set<String> IMAGE_EXT =
      Set.of("jpg", "jpeg", "png", "gif", "bmp", "svg", "webp");
  private static final Set<String> DOC_EXT =
      Set.of("pdf", "doc", "docx", "txt", "odt", "rtf", "epub");
  private static final Set<String> TORRENT_EXT = Set.of("torrent");

  private LibraryAdapter() {}

  /** Tells an agent why a {@code saveDir} was refused and what the user can do. */
  public static final String SAVE_FOLDER_REFUSED =
      "saveDir is not in the library. Use a folder inside it, or ask the user to add this one in"
          + " Options > Library.";

  /** Tells an agent that some of a torrent's files would leave the library. */
  public static final String TORRENT_REFUSED =
      "Some of the torrent's files are in folders outside the library.";

  /**
   * Finds a file inside the library: the torrent data folder, the folder of .torrent files and the
   * folders in Options &gt; Library, without those the user removed there (the data folder always
   * counts). The nearest of these folders decides, and the library folders themselves are not
   * inside it.
   *
   * <p>Links and {@code ..} in the folder's path are resolved first, so a path can't lead out of
   * the library; what a linked folder shows from elsewhere is not inside it either. A Windows
   * network path is refused without contacting its server, unless a library folder is there.
   *
   * @param path the path to look up; the file doesn't have to exist
   * @return the file in its resolved folder, itself not followed if it is a link; null when it is
   *     not in the library
   */
  public static File findInLibrary(String path) {
    Path file = toPath(path);
    if (file == null || !isPlainName(file.getFileName())) {
      return null;
    }
    Path parent = realPath(file.getParent().toFile());
    if (parent == null) {
      return null;
    }
    Path found = parent.resolve(file.getFileName());
    return isRealPathInLibrary(found) ? found.toFile() : null;
  }

  /**
   * Finds a folder where files may be saved: a library folder or one inside it, by the same rules
   * as {@link #findInLibrary(String)}.
   *
   * @param path the folder, which may not exist yet
   * @return the folder with its links resolved; null when it is not in the library
   */
  public static File findFolderInLibrary(String path) {
    Path given = toPath(path);
    Path folder = given == null ? null : resolve(given);
    return folder != null && isNearestIncluded(folder) ? folder.toFile() : null;
  }

  /**
   * Tells whether every file of a torrent goes inside the library, by the same rules as {@link
   * #findFolderInLibrary(String)}. A torrent names its own folders, which may lead into one that
   * the user removed from the library or through a link. Reads the file system.
   *
   * @param saveDir the folder the torrent is saved in
   * @param torrent the torrent; null when its files aren't known yet
   */
  public static boolean isTorrentInLibrary(File saveDir, TorrentInfo torrent) {
    Set<String> folders = new HashSet<>();
    folders.add(saveDir.getPath());
    if (torrent != null) {
      FileStorage files = torrent.files();
      for (int i = 0; i < files.numFiles(); i++) {
        File file = new File(saveDir, files.filePath(i));
        folders.add(file.getParent());
        if (isLink(file)) {
          folders.add(file.getPath());
        }
      }
    }
    return folders.stream().allMatch(folder -> findFolderInLibrary(folder) != null);
  }

  /**
   * Creates a folder for a download that starts in FrostWire's own folder when it is missing.
   *
   * @param folder the folder
   * @return whether files can be saved in it
   */
  public static boolean isReadyForFiles(File folder) {
    return (folder.isDirectory() || folder.mkdirs()) && folder.canWrite();
  }

  /**
   * Reads the optional {@code saveDir} argument of a download tool.
   *
   * @param arguments the tool's arguments
   * @return the torrent data folder when there is no {@code saveDir}; null when it is not in the
   *     library, see {@link #SAVE_FOLDER_REFUSED}
   */
  public static File saveFolder(JsonObject arguments) {
    JsonElement saveDir = arguments.get("saveDir");
    if (saveDir == null || saveDir.isJsonNull() || saveDir.getAsString().isEmpty()) {
      return SharingSettings.TORRENT_DATA_DIR_SETTING.getValue();
    }
    return findFolderInLibrary(saveDir.getAsString());
  }

  /**
   * Tells whether a file is inside the library, for a path whose links are already resolved.
   *
   * @param real the file's real path
   */
  public static boolean isRealPathInLibrary(Path real) {
    return !realPaths(libraryFolders()).contains(real)
        && real.getParent() != null
        && isNearestIncluded(real.getParent());
  }

  /**
   * Tells whether a path is a Windows network or device path outside the library's folders. Asking
   * Windows about such a file can log in to the server it names, so tools refuse it first. Reads
   * only the path's text, never the file system.
   *
   * @param path the path to check
   */
  public static boolean isForeignNetworkPath(String path) {
    File file = new File(path);
    return file.getPath().startsWith("\\\\")
        && libraryFolders().stream().noneMatch(folder -> isUnder(file, folder));
  }

  private static Set<File> libraryFolders() {
    Set<File> folders = new HashSet<>(LibrarySettings.DIRECTORIES_TO_INCLUDE.getValue());
    folders.add(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue());
    folders.add(SharingSettings.TORRENTS_DIR_SETTING.getValue());
    return folders;
  }

  private static boolean isNearestIncluded(Path folder) {
    Set<Path> included = realPaths(libraryFolders());
    Set<Path> removed = realPaths(LibrarySettings.DIRECTORIES_NOT_TO_INCLUDE.getValue());
    // Downloads go there even if the user doesn't want to see it in the Library tab.
    removed.removeAll(realPaths(Set.of(SharingSettings.TORRENT_DATA_DIR_SETTING.getValue())));
    for (Path dir = folder; dir != null; dir = dir.getParent()) {
      if (removed.contains(dir)) {
        return false;
      }
      if (included.contains(dir)) {
        return true;
      }
    }
    return false;
  }

  private static Path toPath(String path) {
    try {
      return isForeignNetworkPath(path) ? null : new File(path).getAbsoluteFile().toPath();
    } catch (InvalidPathException e) {
      return null;
    }
  }

  private static boolean isPlainName(Path name) {
    return name != null && !name.toString().equals(".") && !name.toString().equals("..");
  }

  private static boolean isUnder(File file, File folder) {
    try {
      return folder != null
          && file.getAbsoluteFile()
              .toPath()
              .normalize()
              .startsWith(folder.getAbsoluteFile().toPath().normalize());
    } catch (InvalidPathException e) {
      return false;
    }
  }

  private static Set<Path> realPaths(Set<File> files) {
    Set<Path> paths = new HashSet<>();
    for (File file : files) {
      try {
        Path path = file == null ? null : resolve(file.getAbsoluteFile().toPath());
        if (path != null) {
          paths.add(path);
        }
      } catch (InvalidPathException e) {
        // no such folder
      }
    }
    return paths;
  }

  /** Resolves the links of the part of the path that exists; null if one of them leads nowhere. */
  private static Path resolve(Path path) {
    Path missing = Path.of("");
    for (Path dir = path; dir != null; dir = dir.getParent()) {
      Path real = realPath(dir.toFile());
      if (real != null) {
        return missing.toString().isEmpty() ? real : real.resolve(missing);
      }
      if (!isPlainName(dir.getFileName()) || Files.isSymbolicLink(dir)) {
        return null;
      }
      missing = dir.getFileName().resolve(missing);
    }
    return null;
  }

  private static boolean isLink(File file) {
    try {
      return Files.isSymbolicLink(file.toPath());
    } catch (InvalidPathException e) {
      return false; // refused when its folder is looked up
    }
  }

  private static Path realPath(File file) {
    try {
      return file == null ? null : file.toPath().toRealPath();
    } catch (IOException | InvalidPathException e) {
      return null; // missing, unreadable or not a path
    }
  }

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
    String ext = extension.toLowerCase(Locale.ROOT);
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
