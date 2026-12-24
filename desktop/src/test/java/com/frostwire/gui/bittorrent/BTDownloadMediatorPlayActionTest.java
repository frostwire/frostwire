/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.bittorrent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Which selected transfer the Transfers tab's Play action applies to (Icebase #d5bfb1068c5e). */
class BTDownloadMediatorPlayActionTest {

  @TempDir Path tmp;

  @Test
  void aFolderIsNeverPlayedNorSearched() throws Exception {
    Files.createFile(tmp.resolve("song.mp3"));
    AtomicInteger listings = new AtomicInteger();
    File folder =
        new File(tmp.toString()) {
          private static final long serialVersionUID = 1L;

          @Override
          public File[] listFiles() {
            listings.incrementAndGet();
            return super.listFiles();
          }
        };
    assertFalse(BTDownloadMediator.isSingleMediaFile(savedTo(folder)));
    assertEquals(0, listings.get(), "the folder was searched for an answer that is always no");
  }

  @Test
  void onlyAPlayableFileThatExistsIsPlayed() throws Exception {
    assertTrue(played(Files.createFile(tmp.resolve("song.mp3"))));
    assertFalse(played(Files.createFile(tmp.resolve("notes.txt"))));
    assertFalse(played(tmp.resolve("gone.mp3")));
    assertFalse(BTDownloadMediator.isSingleMediaFile(savedTo(null)));
  }

  private static boolean played(Path file) {
    return BTDownloadMediator.isSingleMediaFile(savedTo(file.toFile()));
  }

  private static BTDownload savedTo(File saveLocation) {
    return (BTDownload)
        Proxy.newProxyInstance(
            BTDownload.class.getClassLoader(),
            new Class<?>[] {BTDownload.class},
            (proxy, method, args) -> {
              if ("getSaveLocation".equals(method.getName())) {
                return saveLocation;
              }
              throw new UnsupportedOperationException(method.getName());
            });
  }
}
