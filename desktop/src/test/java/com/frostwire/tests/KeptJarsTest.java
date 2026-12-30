/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * A library kept as a file in {@code lib/jars}, or as a copy of its source, is not checked for
 * known vulnerabilities, and nobody hears of a new version. Declare it in build.gradle instead, or
 * add it here with the reason.
 */
class KeptJarsTest {
  private static final Set<String> KEPT =
      Set.of(
          "gettext-ant-tasks", // builds the translations; not on Maven Central
          "i2p-sam", // built from the source of the I2P release that build.gradle names
          "messages"); // our own translations

  private static final Set<String> COPIED =
      Set.of(
          "com/apple/laf", // stubs of the macOS look and feel's classes
          "com/frostwire/mp3", // mp3agic, with changes of ours
          "net/miginfocom", // MigLayout, with changes of ours
          "org/apache/commons/io"); // Commons IO, with changes of ours

  private static final Pattern OURS =
      Pattern.compile("com/(frostwire|limegroup)/.*|org/limewire/.*");

  @Test
  void onlyLibrariesThatCannotBeDeclaredAreKeptAsFiles() throws IOException {
    try (var jars = Files.list(Path.of("lib/jars"))) {
      assertEquals(
          KEPT,
          jars.map(jar -> jar.getFileName().toString())
              .filter(name -> name.endsWith(".jar") && !name.equals("frostwire.jar"))
              .map(name -> name.replaceFirst("(-[0-9].*)?\\.jar$", ""))
              .collect(Collectors.toSet()));
    }
  }

  @Test
  void onlyLibrariesThatWeChangedAreKeptAsSource() throws IOException {
    Set<String> strangers = new TreeSet<>();
    for (Path root : List.of(Path.of("src/main/java"), Path.of("../common/src/main/java"))) {
      try (var files = Files.walk(root)) {
        files
            .filter(file -> file.toString().endsWith(".java"))
            .map(file -> root.relativize(file).toString().replace('\\', '/'))
            .map(
                name ->
                    COPIED.stream().filter(c -> name.startsWith(c + "/")).findAny().orElse(name))
            .filter(name -> COPIED.contains(name) || !OURS.matcher(name).matches())
            .forEach(strangers::add);
      }
    }
    assertEquals(new TreeSet<>(COPIED), strangers);
  }
}
