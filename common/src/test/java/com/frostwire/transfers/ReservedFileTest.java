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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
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

  /** Linux and Android count bytes: a long title of three-byte letters could not be saved. */
  @Test
  void aLongNameInAnyScriptCanBeWritten() throws Exception {
    for (String letter : List.of("動", "ก", "é", "🎵")) {
      for (int number : new int[] {0, 12}) {
        File file = ReservedFile.numbered(folder, letter.repeat(250) + ".mp4", 250, number);
        String name = file.getName();
        int bytes = name.getBytes(StandardCharsets.UTF_8).length;

        assertTrue(bytes + ".mux-.merged".length() <= 255, bytes + " bytes: " + name);
        assertTrue(name.startsWith(letter), name);
        String end = number == 0 ? ".mp4" : " (12).mp4";
        assertEquals("", name.replace(letter, "").replace(end, ""), "no half letters");
        assertTrue(name.endsWith(end), name);
        Files.createFile(file.toPath());
      }
    }
  }

  @Test
  void aDotInsideATitleStartsNoExtension() {
    String title = "Vol. " + "動".repeat(100);
    String name = ReservedFile.numbered(folder, title, 250, 1).getName();
    assertTrue(name.startsWith("Vol. 動動") && name.endsWith("動 (1)"), name);
    assertTrue(name.getBytes(StandardCharsets.UTF_8).length <= 242, name);
  }

  @Test
  void theLongestPathIsTheSameWithoutAnExtension() {
    File file = ReservedFile.numbered(folder, "x".repeat(300), Integer.MAX_VALUE, 0);
    assertEquals(255, file.getAbsolutePath().length());
  }

  @Test
  void aNameThatFitsStaysWhole() {
    String name = "動".repeat(60) + " [1080p].mp4";
    assertEquals(name, ReservedFile.numbered(new File("/v"), name, Integer.MAX_VALUE, 0).getName());
  }
}
