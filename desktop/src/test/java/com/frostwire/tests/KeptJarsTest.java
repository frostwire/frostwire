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
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * A library kept as a file in {@code lib/jars} is not checked for known vulnerabilities, and nobody
 * hears of a new version. Declare it in build.gradle instead, or add it here with the reason.
 */
class KeptJarsTest {
  private static final Set<String> KEPT =
      Set.of(
          "gettext-ant-tasks", // builds the translations; not on Maven Central
          "i2p-sam", // built from the source of the I2P release that build.gradle names
          "messages"); // our own translations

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
}
