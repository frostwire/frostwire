/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * A forced full collection pauses every thread, so the desktop app leaves collecting to the JVM.
 */
class NoExplicitGcStructureTest {

  @Test
  void productionCodeNeverForcesAGarbageCollection() throws IOException {
    Path desktop = Path.of(System.getProperty("user.dir"));
    List<String> offenders = new ArrayList<>();
    for (Path root :
        List.of(desktop.resolve("src/main/java"), desktop.resolve("../common/src/main/java"))) {
      assertTrue(Files.isDirectory(root), "missing source folder " + root);
      try (Stream<Path> files = Files.walk(root)) {
        for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
          String compact = Files.readString(file, StandardCharsets.UTF_8).replaceAll("\\s+", "");
          if (compact.contains("System.gc()") || compact.contains("Runtime.getRuntime().gc()")) {
            offenders.add(file.getFileName().toString());
          }
        }
      }
    }
    assertEquals(List.of(), offenders);
  }
}
