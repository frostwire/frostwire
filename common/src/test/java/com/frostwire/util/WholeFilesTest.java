/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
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
  void aFileThatIsReadAtThatMomentIsReplacedALittleLater() throws Exception {
    Path file = Files.write(dir.resolve("a.resume"), OLD);
    Path sameFile = Files.createLink(dir.resolve("link"), file);
    AtomicInteger tries = new AtomicInteger();

    WholeFiles.write(
        file.toFile(),
        NEW,
        false,
        (tmp, target) -> {
          // what Windows does while another program has the file open
          if (tries.incrementAndGet() < 4) {
            throw new AccessDeniedException(target.toString());
          }
          WholeFiles.replace(tmp, target);
        });

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertArrayEquals(OLD, Files.readAllBytes(sameFile), "the old bytes were never touched");
    assertNothingLeft(2);
  }

  @Test
  void anInterruptedThreadStillWritesAndStaysInterrupted() throws Exception {
    int tries;
    boolean interrupted;

    Thread.currentThread().interrupt();
    try {
      tries = triesUntilWrittenInPlace(new AccessDeniedException("a.resume"));
    } finally {
      interrupted = Thread.interrupted();
    }

    assertTrue(interrupted);
    assertEquals(1, tries, "it doesn't wait any more");
  }

  @Test
  void theFileIsWrittenInPlaceWhenItStaysOpen() throws Exception {
    assertEquals(
        WholeFiles.REPLACE_TRIES, triesUntilWrittenInPlace(new AccessDeniedException("a.resume")));
  }

  @Test
  void aFailureThatWaitingDoesNotCureIsNotTriedAgain() throws Exception {
    assertEquals(1, triesUntilWrittenInPlace(new NoSuchFileException("a.resume.tmp")));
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

  @Test
  void aPrivateFileStaysPrivateAlsoWhileItIsWritten() throws Exception {
    Path file = Files.write(dir.resolve("a.props"), OLD);
    assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
    AtomicReference<String> whileWriting = new AtomicReference<>();

    WholeFiles.write(
        file.toFile(),
        NEW,
        false,
        (tmp, target) -> {
          whileWriting.set(PosixFilePermissions.toString(Files.getPosixFilePermissions(tmp)));
          WholeFiles.replace(tmp, target);
        });

    assertEquals("rw-------", whileWriting.get());
    assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
  }

  @Test
  void aSharedFileStaysSharedAndAReadOnlyOneIsReplaced() throws Exception {
    Path file = Files.write(dir.resolve("a.props"), OLD);
    assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
    Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("r--rw-rw-"));

    WholeFiles.write(file.toFile(), NEW);

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertEquals("rw-rw-rw-", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
  }

  @Test
  void aLinkGoesOnPointingToTheReplacedFile() throws Exception {
    Path file = Files.createDirectories(dir.resolve("elsewhere")).resolve("a.props");
    Files.write(file, OLD);
    Path link = dir.resolve("link.props");
    try {
      Files.createSymbolicLink(link, file);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "links need a special right on Windows");
    }

    WholeFiles.write(link.toFile(), NEW);

    assertTrue(Files.isSymbolicLink(link));
    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertNothingLeft(2);
    try (var left = Files.list(file.getParent())) {
      assertEquals(1, left.count());
    }
  }

  @Test
  void aLinkToAMissingFileMakesThatFile() throws Exception {
    Path file = dir.resolve("missing.props");
    Path link = dir.resolve("link.props");
    try {
      Files.createSymbolicLink(link, file);
    } catch (IOException | UnsupportedOperationException e) {
      assumeTrue(false, "links need a special right on Windows");
    }

    WholeFiles.write(link.toFile(), NEW);

    assertTrue(Files.isSymbolicLink(link));
    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertNothingLeft(2);
  }

  @Test
  void aFileInAFolderThatCannotBeWrittenToIsStillWritten() throws Exception {
    Path folder = Files.createDirectories(dir.resolve("locked"));
    Path file = Files.write(folder.resolve("a.props"), OLD);
    assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
    Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("r-xr-xr-x"));
    try {
      WholeFiles.write(file.toFile(), NEW);
      assertArrayEquals(NEW, Files.readAllBytes(file));
    } finally {
      Files.setPosixFilePermissions(folder, PosixFilePermissions.fromString("rwxr-xr-x"));
    }
  }

  @Test
  void aSyncedFileIsReplacedTheSameWay() throws Exception {
    Path file = Files.write(dir.resolve("a.props"), OLD);
    Path sameFile = Files.createLink(dir.resolve("link"), file);

    WholeFiles.writeAndSync(file.toFile(), NEW);

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertArrayEquals(OLD, Files.readAllBytes(sameFile), "the old bytes were never touched");
    assertNothingLeft(2);
  }

  @Test
  void aTemporaryFileLeftByACrashIsReplaced() throws Exception {
    Path file = Files.write(dir.resolve("a.resume"), OLD);
    Files.write(dir.resolve("a.resume.tmp"), OLD);

    WholeFiles.write(file.toFile(), NEW);

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertNothingLeft(1);
  }

  /** Writes over a file whose replacement always fails, and returns how often it was tried. */
  private int triesUntilWrittenInPlace(IOException failure) throws IOException {
    Path file = Files.write(dir.resolve("a.resume"), OLD);
    AtomicInteger tries = new AtomicInteger();

    WholeFiles.write(
        file.toFile(),
        NEW,
        false,
        (tmp, target) -> {
          tries.incrementAndGet();
          throw failure;
        });

    assertArrayEquals(NEW, Files.readAllBytes(file));
    assertNothingLeft(1);
    return tries.get();
  }

  private void assertNothingLeft(int files) throws IOException {
    try (var left = Files.list(dir)) {
      assertEquals(files, left.count());
    }
  }
}
