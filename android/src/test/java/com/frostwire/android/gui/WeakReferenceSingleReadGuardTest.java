/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */
package com.frostwire.android.gui;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * A weak reference is checked with Ref.alive(ref) and then read with ref.get(): the garbage
 * collector can clear it in between, so a second get() can return null where the check promised an
 * object (a flaky SearchFragmentDownloadTest, and a null download in the app). Code that needs the
 * referent more than once reads it once into a local, with Ref.get(ref).
 */
public class WeakReferenceSingleReadGuardTest {

  private static final Pattern ALIVE = Pattern.compile("Ref\\.alive\\(([\\w.]+)\\)");

  @Test
  public void noWeakReferenceIsReadSeveralTimesAfterItsAliveCheck() throws IOException {
    List<String> offenders = new ArrayList<>();
    try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
      for (Path file :
          (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
        List<String> lines = Files.readAllLines(file);
        for (int i = 0; i < lines.size(); i++) {
          Matcher alive = ALIVE.matcher(lines.get(i));
          while (alive.find()) {
            String ref = alive.group(1);
            String window = String.join("\n", lines.subList(i, Math.min(lines.size(), i + 7)));
            Matcher gets = Pattern.compile(Pattern.quote(ref) + "\\.get\\(\\)").matcher(window);
            int reads = 0;
            while (gets.find()) {
              reads++;
            }
            if (reads > 1) {
              offenders.add(file + ":" + (i + 1) + " reads " + ref + " " + reads + " times");
            }
          }
        }
      }
    }
    assertTrue("read the reference once into a local (Ref.get): " + offenders, offenders.isEmpty());
  }
}
