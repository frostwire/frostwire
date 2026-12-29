/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.search;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The guide for adding a search engine has an example that works, and names what exists. */
class SearchGuideTest {
  private static final Path REPO = Path.of(System.getProperty("user.dir")).getParent();
  private static final Path GUIDE =
      REPO.resolve("common/src/main/java/com/frostwire/search/README.md");

  @Test
  void theExampleIsTheOneCompiledHere() throws IOException {
    List<String> code = found("(?s)```java\\n(.*?)```");
    String example = read(Path.of("src/test/java/com/frostwire/search/ExampleSearchPattern.java"));
    assertEquals(List.of(example.substring(example.indexOf("public class"))), code);
  }

  @Test
  void theExampleReadsAPage() {
    SearchPattern pattern = new ExampleSearchPattern();
    assertEquals("https://example.com/search?q=user+manual", pattern.getSearchUrl("user+manual"));

    List<FileSearchResult> results =
        pattern.parseResults(
            "<li><a href=\"/files/7\">Manual &amp; notes.pdf</a> <span>1.5 MB</span></li>"
                + "<li><a href=\"/files/8\">No size</a></li>"
                + "<li><a href=\"/files/9\">Map.png</a> <span>1.2.3 KB</span></li>");
    assertEquals(2, results.size());
    CompositeFileSearchResult manual = (CompositeFileSearchResult) results.get(0);
    assertEquals("Manual & notes.pdf", manual.getDisplayName());
    assertEquals(1_572_864, manual.getSize());
    assertEquals("https://example.com/files/7", manual.getDetailsUrl());
    assertEquals("Example", manual.getSource());
    assertEquals(-1, results.get(1).getSize());

    assertTrue(pattern.parseResults(null).isEmpty());
    assertTrue(pattern.parseResults("<html>Nothing found</html>").isEmpty());
  }

  @Test
  void theClassesAndFilesItNamesExist() throws IOException {
    Set<String> classes = new HashSet<>();
    for (String sources : List.of("common/src/main/java", "common/src/test/java", "desktop/src")) {
      try (Stream<Path> files = Files.walk(REPO.resolve(sources))) {
        classes.addAll(
            files
                .map(file -> file.getFileName().toString())
                .filter(name -> name.endsWith(".java"))
                .map(name -> name.substring(0, name.length() - ".java".length()))
                .collect(Collectors.toSet()));
      }
    }
    Set<String> named = new TreeSet<>(found("`([A-Z][a-z]\\w*[A-Z]\\w*)[`.(]"));
    assertFalse(named.isEmpty());
    named.removeAll(classes);
    assertEquals(Set.of(), named, "classes that don't exist");

    Set<String> paths = new TreeSet<>(found("`((?:common|desktop|android)/[\\w/.-]+)`"));
    assertFalse(paths.isEmpty());
    paths.removeIf(path -> Files.exists(REPO.resolve(path)));
    assertEquals(Set.of(), paths, "files that don't exist");
  }

  private static List<String> found(String regex) throws IOException {
    return Pattern.compile(regex).matcher(read(GUIDE)).results().map(m -> m.group(1)).toList();
  }

  private static String read(Path file) throws IOException {
    return Files.readString(file).replace("\r\n", "\n");
  }
}
