/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Old search cache folders go away with their content; what is beside them stays. */
class OldCrawlCacheTest {
  @TempDir Path parent;

  @Test
  void deletesOnlyTheGivenFolders() throws IOException {
    Path cache = folder("crawldb.2", "crawldb");
    Path nested = Files.createDirectories(cache.resolve("more"));
    Files.writeString(nested.resolve("x"), "x");
    Path other = folder("crawldb.20", "crawldb");

    OldCrawlCache.delete(cache.toFile(), parent.resolve("crawldb.1").toFile());

    assertFalse(Files.exists(cache));
    assertEquals("data", Files.readString(other.resolve("crawldb")));
  }

  @Test
  void aSecondRunDoesNothing() throws IOException {
    File cache = folder("crawldb.2", "crawldb").toFile();
    OldCrawlCache.delete(cache);
    OldCrawlCache.delete(cache);
    assertFalse(cache.exists());
    assertTrue(Files.isDirectory(parent));
  }

  @Test
  void aFileWithTheNameOfTheFolderStays() throws IOException {
    Path file = Files.writeString(parent.resolve("crawldb"), "not a folder");
    OldCrawlCache.delete(file.toFile());
    assertTrue(Files.exists(file));
  }

  @Test
  void linksAreNeverFollowed() throws Exception {
    Path target = folder("music", "song.mp3");
    Path cache = folder("crawldb.2", "crawldb");
    Path linkedCache = parent.resolve("crawldb.1");
    link(linkedCache, target);
    link(cache.resolve("inside"), target);

    OldCrawlCache.delete(linkedCache.toFile(), cache.toFile());

    assertEquals("data", Files.readString(target.resolve("song.mp3")));
    assertTrue(Files.exists(linkedCache), "a link in place of the folder is left alone");
    assertFalse(Files.exists(cache));
  }

  @Test
  void aFolderThatCannotBeDeletedDoesNotStopTheNextOne() throws IOException {
    Path next = folder("crawldb.2", "crawldb");
    File failing =
        new File("crawldb.1") {
          private static final long serialVersionUID = 1L;

          @Override
          public Path toPath() {
            throw new InvalidPathException("crawldb.1", "test");
          }
        };
    OldCrawlCache.delete(failing, next.toFile());
    assertFalse(Files.exists(next));
  }

  /** A link that needs no special rights: a junction on Windows, a symbolic link elsewhere. */
  private static void link(Path link, Path target) throws Exception {
    if (File.separatorChar != '\\') {
      Files.createSymbolicLink(link, target);
      return;
    }
    Process process =
        new ProcessBuilder("cmd", "/c", "mklink", "/J", link.toString(), target.toString())
            .redirectErrorStream(true)
            .start();
    String output = new String(process.getInputStream().readAllBytes());
    assertEquals(0, process.waitFor(), output);
  }

  private Path folder(String name, String file) throws IOException {
    Path folder = Files.createDirectory(parent.resolve(name));
    Files.writeString(folder.resolve(file), "data");
    return folder;
  }
}
