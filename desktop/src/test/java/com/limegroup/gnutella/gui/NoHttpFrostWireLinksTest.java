/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Checks that both apps use HTTPS for FrostWire and FrostClick links. */
class NoHttpFrostWireLinksTest {
  private static final Pattern HTTP_LINK =
      Pattern.compile("(?i)http://(?:[a-z0-9-]+\\.)*frost(?:wire|click)\\.com(?![a-z0-9_.-])");

  @Test
  void frostWireAndFrostClickLinksUseHttps() throws IOException {
    List<String> hits = new ArrayList<>();
    for (String root :
        List.of(
            "src/main/java",
            "../common/src/main/java",
            "../android/src/main/java",
            "../android/apollo/src")) {
      Path dir = Path.of(root);
      assertTrue(Files.isDirectory(dir), "Missing source directory: " + dir);
      try (Stream<Path> files = Files.walk(dir)) {
        Stream<Path> sources = files.filter(path -> path.toString().endsWith(".java"));
        var iterator = sources.iterator();
        assertTrue(iterator.hasNext(), "No Java sources in " + dir);
        while (iterator.hasNext()) {
          Path file = iterator.next();
          List<String> lines = Files.readAllLines(file, StandardCharsets.ISO_8859_1);
          for (int i = 0; i < lines.size(); i++) {
            if (HTTP_LINK.matcher(lines.get(i)).find()) {
              hits.add(file + ":" + (i + 1));
            }
          }
        }
      }
    }
    assertTrue(hits.isEmpty(), "Use HTTPS for FrostWire and FrostClick links in " + hits);
  }
}
