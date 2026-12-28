/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * The release build keeps every file under res, used or not. The pictures of ads whose code was
 * removed in 2025 were still in the app a year later.
 */
public class ResourceFilesAreUsedTest {
  /** A use, as in R.drawable.name or @drawable/name. The @+id of a view is not one. */
  private static final Pattern USE =
      Pattern.compile("(?:\\bR\\.|@(?:[\\w.]+:)?)([a-z]+)[./](\\w+)");

  @Test
  public void everyResourceFileIsUsed() throws IOException {
    Map<String, StringBuilder> resources = new HashMap<>();
    ArrayDeque<String> toRead = new ArrayDeque<>();
    toRead.add(Files.readString(Path.of("AndroidManifest.xml")));
    for (Path file : filesIn("src/main/java", "apollo/src", "../common/src/main/java")) {
      if (file.toString().matches(".*\\.(java|kt)")) {
        toRead.add(Files.readString(file));
      }
    }
    for (Path file : filesIn("res", "apollo/res")) {
      String type = file.getParent().getFileName().toString().replaceAll("-.*", "");
      String name = file.getFileName().toString();
      String text = name.endsWith(".xml") ? Files.readString(file) : "";
      if (type.equals("values")) {
        toRead.add(text);
      } else if (!name.startsWith(".")) {
        resources
            .computeIfAbsent(type + "/" + name.replaceAll("\\..*", ""), k -> new StringBuilder())
            .append(text);
      }
    }
    assertTrue("found only " + resources.size() + " resources", resources.size() > 200);

    // From the code on, so that a picture only an unused layout shows is unused too.
    Set<String> used = new HashSet<>();
    while (!toRead.isEmpty()) {
      for (Matcher m = USE.matcher(toRead.remove()); m.find(); ) {
        String resource = m.group(1) + "/" + m.group(2);
        if (resources.containsKey(resource) && used.add(resource)) {
          toRead.add(resources.get(resource).toString());
        }
      }
    }
    TreeSet<String> unused = new TreeSet<>(resources.keySet());
    unused.removeAll(used);
    assertEquals("remove these files", new TreeSet<String>(), unused);
  }

  private static List<Path> filesIn(String... folders) throws IOException {
    List<Path> all = new ArrayList<>();
    for (String folder : folders) {
      try (Stream<Path> files = Files.walk(Path.of(folder))) {
        files.filter(Files::isRegularFile).forEach(all::add);
      }
    }
    return all;
  }
}
