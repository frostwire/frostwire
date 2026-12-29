/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.util.OSInfo;

class PackagedJarExtractionTest {
  @TempDir Path extracted;

  @Test
  void applicationJarUnpacksWithoutCaseInsensitivePathCollisions() throws Exception {
    verify("frostwire.jar");
  }

  @Test
  void daemonJarUnpacksWithoutCaseInsensitivePathCollisions() throws Exception {
    verify("icebridge.jar");
  }

  /**
   * Each installer is built on its own system. The relay's jar carried the torrent libraries of
   * four, which made every download about 20 MB larger.
   */
  @Test
  void bothJarsCarryOnlyTheTorrentLibraryOfTheBuildPlatform() throws Exception {
    List<String> application = torrentLibraries("frostwire.jar");

    assertEquals(1, application.size(), () -> "in frostwire.jar: " + application);
    assertEquals(application, torrentLibraries("icebridge.jar"));
  }

  /** sqlite-jdbc brings its library for 20 systems. The relay has no database. */
  @Test
  void onlyTheApplicationCarriesSqliteAndOnlyForTheBuildPlatform() throws Exception {
    List<String> application = entries("frostwire.jar", ".*sqlitejdbc\\.(so|dylib|dll)");

    // The one that sqlite-jdbc looks for on this system.
    String expected =
        "org/sqlite/native/"
            + OSInfo.getNativeLibFolderPathForCurrentOS()
            + "/"
            + System.mapLibraryName("sqlitejdbc");
    assertEquals(List.of(expected), application);
    assertEquals(List.of(), entries("icebridge.jar", ".*org/sqlite/.*"));
  }

  /**
   * IceBridge needs 9 of Netty's 39 modules. The others brought libraries for every system, code
   * for protocols that nothing here speaks, and their security notices.
   */
  @Test
  void bothJarsCarryOnlyTheNettyModulesInUse() throws Exception {
    List<String> used =
        Stream.of(
                "buffer",
                "codec-base",
                "codec-compression",
                "codec-http",
                "common",
                "handler",
                "resolver",
                "transport",
                "transport-native-unix-common")
            .map(module -> "META-INF/maven/io.netty/netty-" + module + "/pom.properties")
            .sorted()
            .toList();
    for (String jar : List.of("frostwire.jar", "icebridge.jar")) {
      assertEquals(used, entries(jar, "META-INF/maven/io\\.netty/.*/pom\\.properties"), jar);
      assertEquals(List.of(), entries(jar, "META-INF/native/.*netty.*"), jar);
    }
  }

  private static List<String> torrentLibraries(String filename) throws Exception {
    return entries(filename, ".*jlibtorrent[^/]*\\.(so|dylib|dll)");
  }

  private static List<String> entries(String filename, String pattern) throws Exception {
    try (ZipFile archive = new ZipFile(builtJar(filename).toFile())) {
      return archive.stream()
          .map(ZipEntry::getName)
          .filter(name -> name.matches(pattern))
          .sorted()
          .toList();
    }
  }

  private static Path builtJar(String filename) {
    Path jar = Path.of(System.getProperty("user.dir"), "build", "libs", filename);
    assertTrue(Files.isRegularFile(jar), "test must run against the built artifact");
    return jar;
  }

  private void verify(String filename) throws Exception {
    Path jar = builtJar(filename);
    try (ZipFile archive = new ZipFile(jar.toFile())) {
      Map<String, String> files = new HashMap<>();
      for (ZipEntry entry : archive.stream().toList()) {
        if (!entry.isDirectory()) {
          String previous =
              files.putIfAbsent(entry.getName().toLowerCase(Locale.ROOT), entry.getName());
          assertNull(
              previous, "case-insensitive file alias: " + previous + " / " + entry.getName());
        }
      }
      for (ZipEntry entry : archive.stream().toList()) {
        String name = entry.getName();
        for (int slash = name.indexOf('/'); slash >= 0; slash = name.indexOf('/', slash + 1)) {
          String parent = name.substring(0, slash).toLowerCase(Locale.ROOT);
          assertFalse(
              files.containsKey(parent),
              "file/directory collision: " + files.get(parent) + " / " + name);
        }
        Path target = extracted.resolve(name);
        if (entry.isDirectory()) {
          Files.createDirectories(target);
        } else {
          Files.createDirectories(target.getParent());
          try (var content = archive.getInputStream(entry)) {
            Files.copy(content, target);
          }
        }
      }
      // Relocate the conflicting root license instead of dropping legal resources.
      assertTrue(Files.size(extracted.resolve("META-INF/licenses/LICENSE")) > 0);
      assertTrue(Files.size(extracted.resolve("META-INF/license/LICENSE.slf4j.txt")) > 0);
      assertTrue(Files.isRegularFile(extracted.resolve("META-INF/MANIFEST.MF")));
      assertTrue(
          archive.stream()
              .anyMatch(
                  entry ->
                      entry.getName().endsWith(".dylib")
                          || entry.getName().endsWith(".so")
                          || entry.getName().endsWith(".dll")),
          "packaging must retain native libraries for the build platform");
    }
  }
}
