/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.android.gui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

/**
 * A view that only some screen sizes have is null on the others: code that looks it up crashes
 * there. Every version of a layout must declare the same view ids.
 */
public class LayoutVariantParityTest {
  private static final Pattern VIEW_ID = Pattern.compile("android:id=\"@\\+?id/(\\w+)\"");

  /** Separates the version from the build in the small header; no code looks it up. */
  private static final String ONLY_IN_SMALL_HEADER = "nav_view_header_main_comma";

  @Test
  public void everyVersionOfALayoutHasTheSameViews() throws IOException {
    Path module = Files.isDirectory(Paths.get("apollo/res")) ? Paths.get("") : Paths.get("android");
    TreeMap<String, TreeMap<String, Set<String>>> layouts = new TreeMap<>();
    for (String res : new String[] {"res", "apollo/res"}) {
      try (DirectoryStream<Path> folders =
          Files.newDirectoryStream(module.resolve(res), "layout*")) {
        for (Path folder : folders) {
          try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.xml")) {
            for (Path file : files) {
              layouts
                  .computeIfAbsent(file.getFileName().toString(), name -> new TreeMap<>())
                  .put(res + "/" + folder.getFileName(), viewIds(file));
            }
          }
        }
      }
    }
    assertTrue(layouts.get("nav_view_header.xml").size() > 1);
    layouts.forEach(
        (name, versions) ->
            versions.forEach(
                (folder, ids) ->
                    assertEquals(
                        name + " in " + folder + " against " + versions.firstKey(),
                        versions.firstEntry().getValue(),
                        ids)));
  }

  private static Set<String> viewIds(Path file) throws IOException {
    Set<String> ids = new TreeSet<>();
    Matcher matcher = VIEW_ID.matcher(Files.readString(file));
    while (matcher.find()) {
      ids.add(matcher.group(1));
    }
    ids.remove(ONLY_IN_SMALL_HEADER);
    return ids;
  }
}
