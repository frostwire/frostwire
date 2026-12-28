/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.formdev.flatlaf.ui.FlatNativeMacLibrary;
import java.io.File;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.sqlite.SQLiteJDBCLoader;

/** The files are in the jars on every system, so all but the real loading runs everywhere. */
class MacNativeLibrariesTest {
  private static final FileTime LONG_AGO = FileTime.fromMillis(1_000_000_000_000L);

  @TempDir Path settings;

  private final List<String> loaded = new ArrayList<>();
  private String flatlafBefore;
  private String sqliteBefore;

  @BeforeEach
  void forget() {
    flatlafBefore = System.clearProperty(MacNativeLibraries.FLATLAF_PATH);
    sqliteBefore = System.clearProperty(MacNativeLibraries.SQLITE_PATH);
  }

  @AfterEach
  void putBack() {
    putBack(MacNativeLibraries.FLATLAF_PATH, flatlafBefore);
    putBack(MacNativeLibraries.SQLITE_PATH, sqliteBefore);
  }

  private static void putBack(String property, String value) {
    if (value == null) {
      System.clearProperty(property);
    } else {
      System.setProperty(property, value);
    }
  }

  @ParameterizedTest
  @CsvSource({"aarch64, arm64, aarch64", "x86_64, x86_64, x86_64"})
  void bothLibrariesAreKeptWhereFlatLafAndSqliteLook(
      String osArch, String flatlafArch, String sqliteArch) throws Exception {
    MacNativeLibraries.loadFrom(settings.toFile(), osArch, loaded::add);

    Path folder = settings.resolve("native").resolve(flatlafArch);
    String flatlaf = "libflatlaf-macos-" + flatlafArch + ".dylib";
    assertEquals(folder.toString(), System.getProperty(MacNativeLibraries.FLATLAF_PATH));
    assertEquals(folder.toString(), System.getProperty(MacNativeLibraries.SQLITE_PATH));
    assertArrayEquals(
        packed("/com/formdev/flatlaf/natives/" + flatlaf),
        Files.readAllBytes(folder.resolve(flatlaf)));
    assertArrayEquals(
        packed("/org/sqlite/native/Mac/" + sqliteArch + "/libsqlitejdbc.dylib"),
        Files.readAllBytes(folder.resolve("libsqlitejdbc.dylib")));
    assertEquals(
        List.of(
            folder.resolve(flatlaf).toString(), folder.resolve("libsqlitejdbc.dylib").toString()),
        loaded);
    try (Stream<Path> files = Files.list(folder)) {
      assertEquals(2, files.count(), "a temporary file was left");
    }
  }

  /** FlatLaf does not try its own copy after a file that fails. */
  @Test
  void aFileThatDoesNotLoadIsNotUsed() {
    MacNativeLibraries.loadFrom(
        settings.toFile(),
        "aarch64",
        file -> {
          throw new UnsatisfiedLinkError("not allowed on this disk");
        });

    assertNull(System.getProperty(MacNativeLibraries.FLATLAF_PATH));
    assertNull(System.getProperty(MacNativeLibraries.SQLITE_PATH));
  }

  @Test
  @DisabledOnOs(OS.WINDOWS)
  void nothingIsLoadedFromAFolderOthersCanWriteTo() throws Exception {
    Files.setPosixFilePermissions(settings, PosixFilePermissions.fromString("rwxrwxr-x"));

    MacNativeLibraries.loadFrom(settings.toFile(), "aarch64", loaded::add);

    assertEquals(List.of(), loaded);
    assertNull(System.getProperty(MacNativeLibraries.FLATLAF_PATH));
    assertTrue(Files.notExists(settings.resolve("native")));
  }

  /** In a JVM of its own, since a library loads once in each. */
  @Test
  @EnabledOnOs(OS.MAC)
  void flatLafAndSqliteWorkWithTheKeptFiles() throws Exception {
    String classPath =
        Stream.of(
                MacNativeLibrariesTest.class,
                MacNativeLibraries.class,
                WholeFiles.class,
                FlatNativeMacLibrary.class,
                SQLiteJDBCLoader.class)
            .map(MacNativeLibrariesTest::location)
            .distinct()
            .collect(Collectors.joining(File.pathSeparator));
    Process child =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.io.tmpdir=" + Files.createDirectory(settings.resolve("tmp")),
                "-cp",
                classPath,
                Child.class.getName(),
                settings.toString())
            .redirectErrorStream(true)
            .start();
    String output = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8);

    assertEquals(0, child.waitFor(), output);
    assertTrue(output.contains("flatlaf true, sqlite true"), output);
    try (Stream<Path> unpacked = Files.list(settings.resolve("tmp"))) {
      assertEquals(
          List.of(),
          unpacked.filter(file -> file.toString().endsWith("lib")).toList(),
          "unpacked again: " + output);
    }
  }

  /** What Initializer does, then the first use of each library. */
  static final class Child {
    public static void main(String[] args) throws Exception {
      MacNativeLibraries.loadFrom(new File(args[0]));
      boolean flatlaf = FlatNativeMacLibrary.isLoaded();
      System.out.println("flatlaf " + flatlaf + ", sqlite " + SQLiteJDBCLoader.initialize());
      try (Stream<Path> tmp = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
        tmp.forEach(file -> System.out.println("in tmp: " + file));
      }
    }
  }

  private static String location(Class<?> type) {
    try {
      return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  @Test
  void theNextStartUsesTheSameFileAndRepairsAWrongOne() throws Exception {
    MacNativeLibraries.loadFrom(settings.toFile(), "aarch64", loaded::add);
    Path kept = settings.resolve("native/arm64/libsqlitejdbc.dylib");
    Path wrong = settings.resolve("native/arm64/libflatlaf-macos-arm64.dylib");
    byte[] right = Files.readAllBytes(wrong);
    Files.setLastModifiedTime(kept, LONG_AGO);
    Files.write(wrong, new byte[] {1, 2, 3});

    forget();
    MacNativeLibraries.loadFrom(settings.toFile(), "aarch64", loaded::add);

    assertEquals(LONG_AGO, Files.getLastModifiedTime(kept), "macOS would check a new file again");
    assertArrayEquals(right, Files.readAllBytes(wrong));
  }

  @Test
  void aLibraryThatCannotBeKeptUnpacksItselfAsBefore() throws Exception {
    File folder = Files.writeString(settings.resolve("file"), "not a folder").toFile();

    MacNativeLibraries.load(
        "/org/sqlite/native/Mac/aarch64/libsqlitejdbc.dylib",
        folder,
        MacNativeLibraries.SQLITE_PATH,
        loaded::add);
    MacNativeLibraries.load(
        "/no/such/library.dylib", settings.toFile(), MacNativeLibraries.FLATLAF_PATH, loaded::add);

    assertNull(System.getProperty(MacNativeLibraries.SQLITE_PATH));
    assertNull(System.getProperty(MacNativeLibraries.FLATLAF_PATH));
  }

  @Test
  void aPathChosenOnTheCommandLineStays() {
    System.setProperty(MacNativeLibraries.SQLITE_PATH, "/chosen");

    MacNativeLibraries.loadFrom(settings.toFile(), "aarch64", loaded::add);

    assertEquals("/chosen", System.getProperty(MacNativeLibraries.SQLITE_PATH));
    assertTrue(Files.notExists(settings.resolve("native/arm64/libsqlitejdbc.dylib")));
  }

  private static byte[] packed(String resource) throws Exception {
    try (InputStream in = MacNativeLibrariesTest.class.getResourceAsStream(resource)) {
      return in.readAllBytes();
    }
  }
}
