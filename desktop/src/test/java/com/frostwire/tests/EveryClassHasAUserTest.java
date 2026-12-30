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

  private static final Pattern COMMENT = Pattern.compile("(?s)/\\*.*?\\*/|//[^\n]*");
  private static final Pattern STATIC_METHOD =
      Pattern.compile("(?m)^  [\\w ]*\\bstatic [^=;{(]* (\\w+)\\(");
  private static final List<String> SOURCE_FOLDERS =
      List.of(
          "common/src/main/java",
          "desktop/src/main/java",
          "android/src/main",
          "android/apollo/src");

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
    for (String folder : SOURCE_FOLDERS) {
      Path sources = Path.of("..", folder);
      try (var files = Files.walk(sources)) {
        for (Path file : files.filter(EveryClassHasAUserTest::isSource).toList()) {
          countWords(file, filesNaming);
          if (!folder.startsWith("android")) {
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

  /**
   * The copy of Commons IO had 7,000 lines for 17 methods, and nobody noticed a fault in one. Only
   * names are compared, so this can miss an unused method too.
   */
  @Test
  void everyMethodCopiedFromCommonsIoIsCalled() throws IOException {
    StringBuilder all = new StringBuilder();
    Map<String, Long> declared = new HashMap<>();
    for (String folder : SOURCE_FOLDERS) {
      try (var files = Files.walk(Path.of("..", folder))) {
        for (Path file : files.filter(EveryClassHasAUserTest::isSource).toList()) {
          String code = COMMENT.matcher(Files.readString(file)).replaceAll("");
          all.append(code);
          if (file.getParent().endsWith("org/apache/commons/io")) {
            STATIC_METHOD
                .matcher(code)
                .results()
                .forEach(method -> declared.merge(method.group(1), 1L, Long::sum));
          }
        }
      }
    }
    assertTrue(declared.size() > 10, declared.toString());
    Map<String, Long> named =
        Pattern.compile("\\b\\w+(?=\\s*\\()|(?<=::)\\w+")
            .matcher(all)
            .results()
            .map(call -> call.group())
            .filter(declared::containsKey)
            .collect(Collectors.groupingBy(name -> name, Collectors.counting()));
    declared.keySet().removeIf(name -> named.get(name) > declared.get(name));
    assertEquals(Set.of(), declared.keySet(), "Copied methods that nothing calls");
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
