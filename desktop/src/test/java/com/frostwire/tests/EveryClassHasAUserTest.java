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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Five classes stayed for years after the features that used them were removed, because their own
 * tests made them look used. Every class of common and desktop must be named in another source file
 * of the apps or in a build file. A comment counts, so this can miss an unused class but never
 * accuses a used one.
 */
class EveryClassHasAUserTest {
  private static final Pattern WORD = Pattern.compile("\\w+");

  /** Copied from Apache projects and kept whole. */
  private static final Path COPIED = Path.of("org", "apache");

  /** Found when this check was added and not decided yet. Only remove names from this list. */
  private static final Set<String> KNOWN =
      Set.of(
          "ActionIconAndNameEditor",
          "AquaComboBoxUI",
          "AquaImageFactory",
          "AquaListUI",
          "AquaTabbedPaneUI",
          "AquaTableUI",
          "AquaTextAreaUI",
          "AquaTreeUI",
          "BeveledCellPainter",
          "CMYKJPEGImageReader",
          "InternetArchiveCrawledStreamableSearchResult",
          "KeywordMediaType",
          "LibraryIconList",
          "MediaButton",
          "ProgressMonitor",
          "RegexSearchPattern",
          "RemoveFuzzyFromMessageBundlesCommand",
          "SkinComboPopup",
          "SkinHandler",
          "StdioTransport");

  @Test
  void everyClassIsNamedOutsideItsOwnFile() throws IOException {
    Map<String, Integer> filesNaming = new HashMap<>();
    Set<String> classes = new HashSet<>();
    for (String folder :
        List.of(
            "common/src/main/java",
            "desktop/src/main/java",
            "android/src/main",
            "android/apollo/src")) {
      Path sources = Path.of("..", folder);
      try (var files = Files.walk(sources)) {
        for (Path file : files.filter(EveryClassHasAUserTest::isSource).toList()) {
          countWords(file, filesNaming);
          if (!folder.startsWith("android") && !sources.relativize(file).startsWith(COPIED)) {
            classes.add(file.getFileName().toString().replace(".java", ""));
          }
        }
      }
    }
    countWords(Path.of("build.gradle"), filesNaming);
    countWords(Path.of("..", "android", "build.gradle"), filesNaming);
    assertTrue(classes.size() > 1000, () -> "Only " + classes.size() + " classes found");
    classes.removeIf(name -> filesNaming.get(name) > 1);
    assertEquals(new TreeSet<>(KNOWN), new TreeSet<>(classes), "Classes that nothing uses");
  }

  private static boolean isSource(Path file) {
    String name = file.getFileName().toString();
    return name.matches(".*\\.(java|kt)") && !name.endsWith("-info.java");
  }

  private static void countWords(Path file, Map<String, Integer> filesNaming) throws IOException {
    WORD.matcher(Files.readString(file))
        .results()
        .map(word -> word.group())
        .collect(Collectors.toSet())
        .forEach(word -> filesNaming.merge(word, 1, Integer::sum));
  }
}
