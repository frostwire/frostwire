/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android;

import static org.junit.Assert.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * R8 stops a release whose code refers to a class that is not in it, unless a rule silences it.
 * Rules for whole packages, some of libraries that had left years ago, hid any such class of OkHttp
 * and Okio.
 */
public class ReleaseRulesTest {
  /** Android has neither package, and the code that uses them is not reached there. */
  private static final Set<String> SILENCED_PACKAGES =
      Set.of("java.lang.foreign.**", "javax.naming.**");

  @Test
  public void missingClassesAreSilencedByNameOnly() throws IOException {
    assertEquals(List.of(), hiding(Files.readString(Path.of("proguard-rules.pro"))));
  }

  @Test
  public void aRuleThatHidesMoreThanOneClassIsFoundHoweverItIsWritten() {
    assertEquals(
        List.of("b.**", "everything", "c.?", "everything"),
        hiding(
            """
            -dontwarn a.A, # one class
              b.**
            -dontwarn # all of them
            -keep class d.** { *; }
            -dontwarn c.?,javax.naming.**
            -ignorewarnings
            """));
  }

  /** What the rules silence besides single classes. */
  private static List<String> hiding(String rules) {
    List<String> found = new ArrayList<>();
    Matcher rule =
        Pattern.compile("-(?:dontwarn|ignorewarnings)\\b([^-]*)")
            .matcher(rules.replaceAll("#.*", ""));
    while (rule.find()) {
      String classes = rule.group(1).strip();
      if (classes.isEmpty()) {
        found.add("everything");
      }
      for (String name : classes.split("\\s*,\\s*")) {
        if (name.matches(".*[*?!].*") && !SILENCED_PACKAGES.contains(name)) {
          found.add(name);
        }
      }
    }
    return found;
  }
}
