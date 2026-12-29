/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU General Public License as published by
 *     the Free Software Foundation, either version 3 of the License, or
 *     (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU General Public License for more details.
 *
 *     You should have received a copy of the GNU General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.frostwire.tests;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class TestClassesContainTestsTest {
  private static final Pattern TEST_FILE = Pattern.compile(".*(?:Tests?\\.java|Test\\.kt)");
  private static final Pattern TEST_ANNOTATION =
      Pattern.compile(
          "(?m)^\\s*(?:@\\w+\\s+)*@(?:[\\w.]+\\.)?(?:Test|ParameterizedTest|RepeatedTest|TestFactory)\\b");

  @Test
  void everyTestFileContainsATest() throws IOException {
    List<Path> missing = new ArrayList<>();
    for (String module : List.of("common", "desktop", "android")) {
      Path root = Path.of("..", module, "src", "test");
      try (var files = Files.walk(root)) {
        var tests =
            files
                .filter(p -> TEST_FILE.matcher(p.getFileName().toString()).matches())
                .sorted()
                .toList();
        assertTrue(tests.size() >= 100, () -> "Only " + tests.size() + " test files under " + root);
        for (Path test : tests) {
          if (!TEST_ANNOTATION.matcher(Files.readString(test)).find()) {
            missing.add(test);
          }
        }
      }
    }
    assertTrue(missing.isEmpty(), () -> "Missing JUnit tests in " + missing);
  }
}
