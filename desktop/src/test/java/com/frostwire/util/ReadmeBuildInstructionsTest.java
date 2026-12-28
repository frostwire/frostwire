/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The desktop and Android READMEs ask for what the build needs, and name what exists. */
class ReadmeBuildInstructionsTest {
  private static final Path REPO = Path.of(System.getProperty("user.dir")).getParent();
  private static final String DESKTOP = "desktop/README.md";
  private static final String ANDROID = "android/README.md";

  @Test
  void theJdksAreTheOnesOfOurCi() throws IOException {
    String desktopJdk = only(".github/workflows/tests.yml", "java-version: '(\\d+)'");
    String androidJdk = only(".github/actions/android-setup/action.yml", "java-version: '(\\d+)'");

    assertEquals(Set.of(desktopJdk), all(DESKTOP, "(?i)jdk[- ]?(\\d+)"));
    String compiler = only("android/build.gradle", "jvmToolchain\\((\\d+)\\)");
    assertEquals(new TreeSet<>(Set.of(androidJdk, compiler)), all(ANDROID, "(?i)jdk[- ]?(\\d+)"));
    assertEquals(Set.of(androidJdk), all(ANDROID, "JAVA_HOME=\\S*?(\\d+)"));
  }

  @Test
  void theAndroidVersionsAreTheOnesOfTheBuild() throws IOException {
    String build = "android/build.gradle";
    assertEquals(only(build, "minSdkVersion (\\d+)"), only(ANDROID, "Minimum API (\\d+)"));
    assertEquals(only(build, "targetSdkVersion (\\d+)"), only(ANDROID, "Target API (\\d+)"));
    assertEquals(
        only(build, "version = release\\((\\d+)\\)") + "." + only(build, "minorApiLevel = (\\d+)"),
        only(ANDROID, "SDK of API ([\\d.]+\\d)"));
    assertEquals(
        only("android/telluride-native.gradle", "tellurideNdkVersion = \"([\\d.]+)\""),
        only(ANDROID, "NDK (\\d[\\d.]*\\d)"));
  }

  @Test
  void everyTestItNamesExists() throws IOException {
    Set<String> existing;
    try (Stream<Path> files = Files.walk(REPO.resolve("android/src/test/java"))) {
      existing =
          files
              .map(file -> file.getFileName().toString())
              .filter(name -> name.endsWith(".java"))
              .map(name -> name.substring(0, name.length() - ".java".length()))
              .collect(Collectors.toSet());
    }
    Set<String> named = all(ANDROID, "(?<!\\w)([*A-Z][*\\w]*Test)\\b");
    assertFalse(named.isEmpty());
    for (String test : named) {
      Pattern pattern = Pattern.compile(test.replace("*", "\\w*"));
      assertTrue(existing.stream().anyMatch(name -> pattern.matcher(name).matches()), test);
    }
  }

  @Test
  void theTestsItNamesInFullAreInThatPackage() throws IOException {
    Set<String> named = all(ANDROID, "\"(com\\.[\\w.]+Test)\"");
    assertFalse(named.isEmpty());
    for (String test : named) {
      Path file = REPO.resolve("android/src/test/java/" + test.replace('.', '/') + ".java");
      assertTrue(Files.exists(file), test);
    }
  }

  @Test
  void everyFolderTheyDescribeExists() throws IOException {
    for (String readme : List.of(DESKTOP, ANDROID)) {
      Set<String> folders = all(readme, "(?m)^\\| \\*\\*([^*|]+/[^*|]*?)/?\\*\\*");
      assertTrue(folders.size() > 3, readme + ": " + folders);
      for (String folder : folders) {
        assertTrue(
            Files.exists(REPO.resolve(readme).resolveSibling(folder)), readme + ": " + folder);
      }
    }
  }

  /** The one value the pattern's group has in this file. */
  private static String only(String file, String regex) throws IOException {
    Set<String> values = all(file, regex);
    assertEquals(1, values.size(), file + " " + regex + ": " + values);
    return values.iterator().next();
  }

  private static Set<String> all(String file, String regex) throws IOException {
    return Pattern.compile(regex)
        .matcher(Files.readString(REPO.resolve(file)))
        .results()
        .map((MatchResult match) -> match.group(1))
        .collect(Collectors.toCollection(TreeSet::new));
  }
}
