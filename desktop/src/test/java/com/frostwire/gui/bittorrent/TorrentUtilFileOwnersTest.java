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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Finding the transfers that own the files selected in the Library, before deleting them. */
class TorrentUtilFileOwnersTest {

  private static final File A = new File("/downloads/a.mp3");
  private static final File B = new File("/downloads/b.mp3");
  private static final File C = new File("/downloads/c.mp3");

  private final Map<String, List<File>> filesOf =
      Map.of("first", List.of(A, B), "second", List.of(B, A, A), "other", List.of(C));

  @Test
  void eachTransferIsListedOnceHoweverManyFilesAreSelected() {
    List<String> listed = new ArrayList<>();
    TorrentUtil.ownersOfFiles(
        List.of(A, B, C),
        List.of("first", "other"),
        transfer -> {
          listed.add(transfer);
          return filesOf.get(transfer);
        });
    assertEquals(List.of("first", "other"), listed);
  }

  @Test
  void aFileThatNoTransferHasGetsNoOwner() {
    Map<File, List<String>> owners =
        TorrentUtil.ownersOfFiles(List.of(A, C), List.of("first"), filesOf::get);
    assertEquals(List.of("first"), owners.get(A));
    assertEquals(List.of(), owners.get(C));
    assertFalse(owners.containsKey(B), "only the selected files are looked up");
  }

  @Test
  void transfersSharingAFileAreAllReturnedOnceInTableOrder() {
    Map<File, List<String>> owners =
        TorrentUtil.ownersOfFiles(List.of(A, B), List.of("second", "first"), filesOf::get);
    assertEquals(List.of("second", "first"), owners.get(A));
    assertEquals(List.of("second", "first"), owners.get(B));
  }

  @Test
  void theLibraryLooksTheOwnersUpOnceBeforeItsDeleteLoop() throws Exception {
    String compact =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve(
                        "src/main/java/com/frostwire/gui/library/LibraryFilesTableMediator.java"),
                StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    int lookup = compact.indexOf("TorrentUtil.getOwners(selected)");
    int loop = compact.indexOf("for(Filefile:selected)");
    assertTrue(lookup >= 0 && loop > lookup, "lookup at " + lookup + ", loop at " + loop);
    assertEquals(lookup, compact.lastIndexOf("TorrentUtil.getOwners("));
  }
}
