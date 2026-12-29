/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import com.frostwire.util.Logger;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;

/**
 * Deletes what the search cache of older versions left on the disk. FrostWire kept the torrents and
 * pages it read during a search there; no search has used it for a long time, and the old files
 * could take up hundreds of megabytes.
 */
public final class OldCrawlCache {
  private static final Logger LOG = Logger.getLogger(OldCrawlCache.class);

  private OldCrawlCache() {}

  /**
   * Deletes these folders with everything inside, and nothing beside them. One that isn't there, or
   * that isn't a real folder but a file or a link to somewhere else, is skipped. A link inside one
   * is removed without touching what it points to. A folder that can't be deleted is logged and
   * tried again at the next start. Works on the disk, so call it off the UI thread.
   *
   * @param folders the exact folders the cache was in
   */
  public static void delete(File... folders) {
    for (File folder : folders) {
      try {
        Path path = folder.toPath();
        if (isRealFolder(path)) {
          deleteTree(path);
          LOG.info("Deleted the old search cache in " + folder);
        }
      } catch (IOException | RuntimeException e) {
        LOG.warn("Could not delete the old search cache in " + folder, e);
      }
    }
  }

  private static void deleteTree(Path path) throws IOException {
    if (isRealFolder(path)) {
      List<Path> children = new ArrayList<>();
      try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
        entries.forEach(children::add);
      }
      for (Path child : children) {
        deleteTree(child);
      }
    }
    Files.delete(path);
  }

  /** False for links too, and for Windows junctions, which Java reports as "other". */
  private static boolean isRealFolder(Path path) throws IOException {
    try {
      BasicFileAttributes attributes =
          Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      return attributes.isDirectory() && !attributes.isOther();
    } catch (NoSuchFileException e) {
      return false;
    }
  }
}
