/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * CI replays the saved inputs of every fuzz harness ({@code make desktop-fuzz-replay}). Jazzer
 * finds them by folder name only, {@code <package>/<Class>Inputs/<method>/}, and a harness without
 * any passes on an empty input. So each harness must have one, and each folder a harness.
 */
class FuzzHarnessInputsTest {
  private static final Path HARNESSES = Path.of("../common/fuzz/src/test/java");
  private static final Path INPUTS = Path.of("../common/fuzz/src/test/resources");
  private static final Pattern FUZZ_TEST =
      Pattern.compile("@FuzzTest(?:\\([^)]*\\))?\\s+(?:public\\s+)?void\\s+(\\w+)\\s*\\(");
  private static final Pattern ANNOTATION = Pattern.compile("(?m)^\\s*@FuzzTest\\b");

  @Test
  void everyFuzzTestHasASavedInput() throws IOException {
    Set<String> missing = fuzzTests();
    missing.removeAll(foldersWithInputs());
    assertEquals(Set.of(), missing, "no saved input to replay: add 2 to 5 under " + INPUTS);
  }

  @Test
  void everyInputsFolderBelongsToAFuzzTest() throws IOException {
    Set<String> unused = foldersWithInputs();
    unused.removeAll(fuzzTests());
    assertEquals(Set.of(), unused, "nothing replays these: rename them with their harness");
  }

  /** The folder each harness reads its inputs from, relative to {@link #INPUTS}. */
  private static Set<String> fuzzTests() throws IOException {
    Set<String> folders = new TreeSet<>();
    try (Stream<Path> files = Files.walk(HARNESSES)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        String source = Files.readString(file);
        String type = name(HARNESSES.relativize(file)).replaceFirst("\\.java$", "");
        int found = 0;
        for (Matcher test = FUZZ_TEST.matcher(source); test.find(); found++) {
          folders.add(type + "Inputs/" + test.group(1));
        }
        assertEquals(
            ANNOTATION.matcher(source).results().count(), found, "unread @FuzzTest in " + file);
      }
    }
    assertFalse(folders.isEmpty(), "no fuzz harness found in " + HARNESSES.toAbsolutePath());
    return folders;
  }

  private static Set<String> foldersWithInputs() throws IOException {
    Set<String> folders = new TreeSet<>();
    try (Stream<Path> files = Files.walk(INPUTS)) {
      for (Path file : files.filter(Files::isRegularFile).toList()) {
        String folder = name(INPUTS.relativize(file.getParent()));
        if (folder.contains("Inputs") && Files.size(file) > 0) {
          folders.add(folder);
        }
      }
    }
    return folders;
  }

  private static String name(Path path) {
    return path.toString().replace('\\', '/');
  }
}
