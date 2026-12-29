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
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * GitHub runs the whole suite on Linux, where a test that needs macOS or Windows skips itself. Such
 * a test must be named in the job of .github/workflows/tests.yml that runs on its system.
 */
class OneSystemTestsRunInCiTest {
  private static final Pattern MAC_ONLY = onlyOn("MAC", "isMacOSX");
  private static final Pattern WINDOWS_ONLY = onlyOn("WINDOWS", "isWindows");
  private static final Pattern FILTER = Pattern.compile("--tests '([^']+)'");

  @Test
  void theMacJobRunsEveryTestThatNeedsMacOS() throws IOException {
    assertEveryClassRunsIn("macos", MAC_ONLY);
  }

  @Test
  void theWindowsJobRunsEveryTestThatNeedsWindows() throws IOException {
    assertEveryClassRunsIn("windows", WINDOWS_ONLY);
  }

  @Test
  void bothWaysToSkipATestAreFound() {
    assertTrue(MAC_ONLY.matcher("@EnabledOnOs(OS.MAC)").find());
    assertTrue(MAC_ONLY.matcher("@EnabledOnOs(value = OS.MAC, disabledReason = \"\")").find());
    assertTrue(MAC_ONLY.matcher("Assumptions.assumeTrue(\n  OSUtils.isMacOSX(), \"\")").find());
    assertTrue(WINDOWS_ONLY.matcher("assumeTrue(OSUtils.isWindows());").find());
  }

  private static Pattern onlyOn(String os, String check) {
    return Pattern.compile(
        "@EnabledOnOs\\([^)]*\\b" + os + "\\b|assumeTrue\\(\\s*OSUtils\\." + check + "\\(\\)");
  }

  private static void assertEveryClassRunsIn(String job, Pattern onlyThere) throws IOException {
    String workflow = Files.readString(Path.of("../.github/workflows/tests.yml"));
    Matcher body = Pattern.compile("(?ms)^  " + job + ":\\R(.*?)(?=^  \\S|\\z)").matcher(workflow);
    assertTrue(body.find(), "tests.yml has no job named " + job);
    List<Pattern> filters = new ArrayList<>();
    Matcher filter = FILTER.matcher(body.group(1));
    while (filter.find()) {
      filters.add(Pattern.compile("\\Q" + filter.group(1).replace("*", "\\E.*\\Q") + "\\E"));
    }

    List<String> classes = classesWith(onlyThere);
    assertTrue(!classes.isEmpty(), "no test found: has the way to write them changed?");
    List<String> left =
        classes.stream()
            .filter(name -> filters.stream().noneMatch(f -> f.matcher(name).matches()))
            .toList();
    assertEquals(List.of(), left, "add these to the job " + job + " in tests.yml");
  }

  private static List<String> classesWith(Pattern pattern) throws IOException {
    List<String> names = new ArrayList<>();
    for (Path root : List.of(Path.of("src/test/java"), Path.of("../common/src/test/java"))) {
      try (Stream<Path> files = Files.walk(root)) {
        for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
          String name = root.relativize(file).toString().replaceAll("\\.java$", "");
          name = name.replaceAll("[/\\\\]", ".");
          boolean self = name.equals(OneSystemTestsRunInCiTest.class.getName());
          if (!self && pattern.matcher(Files.readString(file)).find()) {
            names.add(name);
          }
        }
      }
    }
    return names;
  }
}
