/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReservedFileTest {
  @TempDir File folder;

  private ReservedFile reserve(String name) {
    return ReservedFile.reserve(
        n -> ReservedFile.numbered(folder, name, Integer.MAX_VALUE, n), File::exists);
  }

  @Test
  void aNameHeldByAnotherDownloadIsNotFreeUntilItIsReleased() {
    ReservedFile first = reserve("song.mp3");
    ReservedFile second = reserve("song.mp3");
    assertEquals("song.mp3", first.file().getName());
    assertEquals("song (1).mp3", second.file().getName());

    first.release();
    assertFalse(first.isHeld());
    ReservedFile third = reserve("song.mp3");
    assertEquals("song.mp3", third.file().getName());

    first.release(); // a late second release must not free the name of its new holder
    assertTrue(third.isHeld());
    assertEquals("song (2).mp3", reserve("song.mp3").file().getName());
  }

  @Test
  void aNameThatDiffersOnlyInCaseIsTheSameFileOnMostSystems() {
    ReservedFile first = reserve("Song.mp3");
    assertEquals("song (1).MP3", reserve("song.MP3").file().getName());
    assertTrue(first.isHeld());
  }

  @Test
  void namesOnTheDiskAreSkipped() throws Exception {
    Files.createFile(folder.toPath().resolve("README"));
    Files.createFile(folder.toPath().resolve("README (1)"));
    assertEquals("README (2)", reserve("README").file().getName());
  }

  @Test
  void aNameIsFreeAgainWhenItsDownloadWasDroppedWithoutEnding() throws Exception {
    reserve("dropped.mp3");
    String name = "";
    for (int i = 0; i < 100 && !name.equals("dropped.mp3"); i++) {
      System.gc();
      Thread.sleep(20);
      ReservedFile again = reserve("dropped.mp3");
      name = again.file().getName();
      again.release();
    }
    assertEquals("dropped.mp3", name);
  }

  @Test
  void longNamesKeepTheirNumberAndExtension() {
    String longName = "x".repeat(300);
    ReservedFile first = reserve(longName + "1.mp3");
    ReservedFile second = reserve(longName + "2.mp3");
    assertNotEquals(first.file(), second.file());
    assertTrue(second.file().getName().endsWith("x (1).mp3"), second.file().getName());
    assertEquals(255, second.file().getAbsolutePath().length());
    assertEquals(
        "x".repeat(127) + " (3).mp3",
        ReservedFile.numbered(folder, longName + ".mp3", 127, 3).getName());
  }

  @Test
  void aFolderWithALongPathStillGivesDifferentNames() {
    File deep = Path.of(folder.getPath(), "d".repeat(200), "e".repeat(100)).toFile();
    assertEquals(".mp3", ReservedFile.numbered(deep, "song.mp3", 127, 0).getName());
    assertEquals(" (1).mp3", ReservedFile.numbered(deep, "song.mp3", 127, 1).getName());
  }
}
