/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.util.OSUtils;
import com.limegroup.gnutella.util.Launcher;
import java.awt.GraphicsEnvironment;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Opening a file runs Desktop.open() on a pool thread, where nothing can catch an exception that
 * escapes. Desktop.open() throws IllegalArgumentException when the file no longer exists, which the
 * crash reporter received from real installs (7.1.0 build 332, Windows 11). The failure must reach
 * the caller's onFailure instead.
 */
class LauncherFailureHandlingTest {

  @Test
  void openingAFileThatVanishedDoesNotEscapeThePoolThread() throws Exception {
    Assumptions.assumeFalse(
        GraphicsEnvironment.isHeadless(), "Desktop.open() is only reachable with a display");
    File vanished = Files.createTempFile("frostwire-launcher-", ".txt").toFile();
    assertTrue(vanished.delete());

    List<Throwable> escaped = new CopyOnWriteArrayList<>();
    CompletableFuture<Exception> reported = new CompletableFuture<>();
    Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
    Thread.setDefaultUncaughtExceptionHandler((thread, error) -> escaped.add(error));
    try {
      Launcher.launchFile(vanished, reported::complete);
      // the open runs asynchronously on DesktopParallelExecutor
      assertInstanceOf(IllegalArgumentException.class, reported.get(5, TimeUnit.SECONDS));
    } finally {
      Thread.setDefaultUncaughtExceptionHandler(previous);
    }

    assertEquals(List.of(), escaped, "the background open must report a missing file, not throw");
  }

  @Test
  void programsAreRecognizedInUpperAndLowerCase(@TempDir Path dir) throws Exception {
    for (String name :
        List.of("setup.exe", "movie.EXE", "a.Bat", "b.msi", "c.SCR", "d.ps1", "e.hta", "f.url")) {
      assertRefused(Files.createFile(dir.resolve(name)));
    }
    for (String name : List.of("a.command", "b.Tool", "c.terminal", "d.webloc", "e.pkg")) {
      assertRefused(Files.createFile(dir.resolve(name)));
    }
    for (String name : List.of("a.desktop", "b.sh", "c.AppImage", "d.deb", "e.jar", "f.py")) {
      assertRefused(Files.createFile(dir.resolve(name)));
    }
  }

  @Test
  void mediaDocumentsArchivesAndFoldersAreNotPrograms(@TempDir Path dir) throws Exception {
    for (String name : List.of("song.mp3", "book.pdf", "files.zip", "disk.dmg", "readme")) {
      assertFalse(Launcher.isForbidden(Files.createFile(dir.resolve(name)).toFile()), name);
    }
    for (String name : List.of("Album", "folder.com")) {
      assertFalse(Launcher.isForbidden(Files.createDirectory(dir.resolve(name)).toFile()), name);
    }
  }

  @Test
  void foldersThatMacOsRunsAsProgramsAreRefused(@TempDir Path dir) throws Exception {
    for (String name : List.of("Some.app", "Other.APP", "Some.workflow")) {
      assertRefused(Files.createDirectory(dir.resolve(name)));
    }
  }

  /** Windows ignores dots and spaces at the end of a name, so "setup.exe." starts setup.exe. */
  @Test
  void dotsAndSpacesAfterTheExtensionDoNotHideAProgram(@TempDir Path dir) throws Exception {
    Assumptions.assumeFalse(OSUtils.isWindows(), "Windows cannot store such a name");
    assertRefused(Files.createFile(dir.resolve("setup.exe.")));
    assertRefused(Files.createFile(dir.resolve("setup.exe . ")));
  }

  /** A torrent can mark its files as executable, and macOS runs one without an extension. */
  @Test
  void anExecutableFileWithoutAnExtensionIsRefused(@TempDir Path dir) throws Exception {
    Assumptions.assumeFalse(OSUtils.isWindows(), "Windows goes by the extension only");
    Path program = Files.createFile(dir.resolve("readme"));
    assertTrue(program.toFile().setExecutable(true));
    assertRefused(program);

    Path song = Files.createFile(dir.resolve("song.mp3"));
    assertTrue(song.toFile().setExecutable(true));
    assertFalse(
        Launcher.isForbidden(song.toFile()), "opens in the music player, whatever its mode");
  }

  private static void assertRefused(Path file) {
    assertTrue(Launcher.isForbidden(file.toFile()), file.getFileName().toString());
  }
}
