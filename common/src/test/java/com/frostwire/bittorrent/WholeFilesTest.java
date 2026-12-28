/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.bittorrent;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class WholeFilesTest {
  private static final byte[] OLD = "the old state".getBytes(StandardCharsets.UTF_8);
  private static final byte[] NEW = "new".getBytes(StandardCharsets.UTF_8);

  @TempDir Path dir;

  @Test
  void theOldFileIsReplacedNotOverwritten() throws Exception {
    Path file = Files.write(dir.resolve("a.resume"), OLD);
    Path sameFile = Files.createLink(dir.resolve("link"), file);

    WholeFiles.write(file.toFile(), NEW);

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertArrayEquals(OLD, Files.readAllBytes(sameFile), "the old bytes were never touched");
    assertNothingLeft(2);
  }

  @Test
  void aNewFileAndItsFolderAreMade() throws Exception {
    Path file = dir.resolve("home/a.resume");

    WholeFiles.write(file.toFile(), NEW);

    assertArrayEquals(NEW, Files.readAllBytes(file));
  }

  @Test
  void theFileIsWrittenInPlaceWhenItCannotBeReplaced() throws Exception {
    Path file = Files.write(dir.resolve("a.resume"), OLD);

    WholeFiles.write(
        file.toFile(),
        NEW,
        (tmp, target) -> {
          throw new AccessDeniedException(target.toString());
        });

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertNothingLeft(1);
  }

  @Test
  void theOldFileStaysWhenTheNewOneCannotBeWritten() throws Exception {
    Path file = Files.write(dir.resolve("a.resume"), OLD);
    Files.createDirectories(dir.resolve("a.resume.tmp/occupied"));

    assertThrows(IOException.class, () -> WholeFiles.write(file.toFile(), NEW));

    assertArrayEquals(OLD, Files.readAllBytes(file));
  }

  @Test
  void aFailureIsReportedAndLeavesNoTemporaryFile() throws Exception {
    Path folder = Files.createDirectories(dir.resolve("a.resume/occupied")).getParent();

    assertThrows(IOException.class, () -> WholeFiles.write(folder.toFile(), NEW));

    assertNothingLeft(1);
  }

  private void assertNothingLeft(int files) throws IOException {
    try (var left = Files.list(dir)) {
      assertEquals(files, left.count());
    }
  }
}
