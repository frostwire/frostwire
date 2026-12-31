/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * GitHub runs the whole suite on Linux, where a test that needs macOS or Windows skips itself. Such
 * a test must be named in the job of .github/workflows/tests.yml that runs on its system. So must
 * the tests of code that replaces files, which Windows does in its own way.
 */
class OneSystemTestsRunInCiTest {
  private static final Pattern MAC_ONLY = onlyOn("MAC", "isMacOSX");
  private static final Pattern WINDOWS_ONLY = onlyOn("WINDOWS", "isWindows");
  private static final Pattern REPLACES_FILES =
      Pattern.compile(
          "\\bWholeFiles\\b|ReservedFile\\.reserve|ATOMIC_MOVE|REPLACE_EXISTING|\\brenameTo\\s*\\(");
  private static final Map<String, String> OTHER_TESTS =
      Map.of(
          "com.frostwire.bittorrent.BTDownload",
          "com.frostwire.bittorrent.BTDownloadResumeDataTest",
          "com.frostwire.bittorrent.BTEngine",
          "com.frostwire.bittorrent.BTEngineSessionTest",
          "com.frostwire.bittorrent.SavedTorrent",
          "com.frostwire.bittorrent.BTEngineDownloadTest",
          "com.frostwire.gui.bittorrent.BTDownloadMediator",
          "com.frostwire.gui.bittorrent.MetadataLoaderTest",
          "com.frostwire.gui.bittorrent.HttpBTDownload",
          "com.frostwire.gui.bittorrent.HttpDownloadLostConnectionTest",
          "com.frostwire.gui.bittorrent.SlideDownload",
          "com.frostwire.gui.bittorrent.HttpDownloadOwnFilesTest",
          "com.frostwire.mcp.desktop.tools.transfer.DownloadTorrentTool",
          "com.frostwire.mcp.desktop.tools.transfer.DownloadToolsTest",
          "com.frostwire.transfers.BaseHttpDownload",
          "com.frostwire.transfers.BaseHttpDownloadOwnFilesTest",
          "com.frostwire.transfers.SoundcloudDownload",
          "com.frostwire.transfers.BaseHttpDownloadOwnFilesTest");
  private static final Pattern ANYTHING = Pattern.compile("");
  private static final Pattern FILTER = Pattern.compile("--tests '([^']+)'");
  private static final List<Path> TESTS =
      List.of(Path.of("src/test/java"), Path.of("../common/src/test/java"));
  private static final List<Path> APPS =
      List.of(Path.of("src/main/java"), Path.of("../common/src/main/java"));

  @Test
  void theMacJobRunsEveryTestThatNeedsMacOS() throws IOException {
    assertEveryClassRunsIn("macos", classesWith(MAC_ONLY, TESTS));
  }

  @Test
  void theWindowsJobRunsEveryTestThatNeedsWindows() throws IOException {
    assertEveryClassRunsIn("windows", classesWith(WINDOWS_ONLY, TESTS));
  }

  /** MacNativeLibraries is Mac-only, ShellFolder delegates to File, and Apache code is copied. */
  @Test
  void theWindowsJobRunsTheTestsOfCodeThatReplacesFiles() throws IOException {
    List<String> written = classesWith(ANYTHING, TESTS);
    List<String> required = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (String name : classesWith(REPLACES_FILES, APPS)) {
      if (name.startsWith("org.apache.")
          || name.equals("com.frostwire.util.MacNativeLibraries")
          || name.equals("com.frostwire.gui.theme.ShellFolder")) {
        continue;
      }
      String test = OTHER_TESTS.getOrDefault(name, name + "Test");
      if (!written.contains(test)) {
        missing.add(name + " -> " + test);
      }
      required.add(test);
    }
    assertEquals(List.of(), missing, "missing tests for code that replaces files");
    assertEveryClassRunsIn("windows", required);
  }

  @Test
  void everyFilterNamesATestClass() throws IOException {
    List<String> classes = classesWith(ANYTHING, TESTS);
    for (String job : List.of("windows", "macos")) {
      List<String> dead =
          filtersOf(job).stream()
              .filter(f -> classes.stream().noneMatch(f.asMatchPredicate()))
              .map(Pattern::pattern)
              .toList();
      assertEquals(List.of(), dead, "the job " + job + " in tests.yml names tests that are gone");
    }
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

  private static void assertEveryClassRunsIn(String job, List<String> classes) throws IOException {
    assertFalse(classes.isEmpty(), "no test found: has the way to write them changed?");
    List<Pattern> filters = filtersOf(job);
    List<String> left =
        classes.stream()
            .filter(name -> filters.stream().noneMatch(f -> f.matcher(name).matches()))
            .toList();
    assertEquals(List.of(), left, "add these to the job " + job + " in tests.yml");
  }

  private static List<Pattern> filtersOf(String job) throws IOException {
    String workflow = Files.readString(Path.of("../.github/workflows/tests.yml"));
    Matcher body = Pattern.compile("(?ms)^  " + job + ":\\R(.*?)(?=^  \\S|\\z)").matcher(workflow);
    assertTrue(body.find(), "tests.yml has no job named " + job);
    return FILTER
        .matcher(body.group(1))
        .results()
        .map(f -> Pattern.compile("\\Q" + f.group(1).replace("*", "\\E.*\\Q") + "\\E"))
        .toList();
  }

  /** The classes under these folders whose source has the pattern, except this one. */
  private static List<String> classesWith(Pattern pattern, List<Path> roots) throws IOException {
    List<String> names = new ArrayList<>();
    for (Path root : roots) {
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
