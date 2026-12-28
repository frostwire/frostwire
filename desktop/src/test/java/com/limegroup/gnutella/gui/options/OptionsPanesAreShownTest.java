/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui.options;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** A pane that no page of Options shows is dead code, and so is usually the setting it edits. */
class OptionsPanesAreShownTest {

  private static final Path OPTIONS = Path.of("src/main/java/com/limegroup/gnutella/gui/options");

  @Test
  void everyPaneIsOnAPageOfTheOptionsWindow() throws Exception {
    String constructor =
        Files.readString(OPTIONS.resolve("OptionsConstructor.java")).replaceAll("//.*", "");
    try (Stream<Path> files = Files.walk(OPTIONS.resolve("panes"))) {
      List<String> panes =
          files
              .map(file -> file.getFileName().toString())
              .filter(name -> name.endsWith("PaneItem.java"))
              .map(name -> name.substring(0, name.length() - ".java".length()))
              .filter(name -> !name.equals("PaneItem") && !name.equals("AbstractPaneItem"))
              .sorted()
              .toList();
      assertTrue(panes.size() > 30, "found the panes: " + panes);
      assertEquals(
          List.of(),
          panes.stream()
              .filter(name -> !constructor.matches("(?s).*\\b" + name + "\\.class\\b.*"))
              .toList(),
          "not on any page");
    }
  }
}
