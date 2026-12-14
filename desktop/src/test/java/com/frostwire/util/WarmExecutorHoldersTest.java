/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * frostwire/frostwire#1700: a class that starts a {@code WarmExecutors} thread in its static
 * initializer makes whichever thread touches it first pay for Thread.start, which stalled the EDT
 * on starved machines (Icebase #f9e369be3727). Every such class must be initialized at startup.
 */
class WarmExecutorHoldersTest {

  private static final Pattern CALL =
      Pattern.compile("WarmExecutors\\s*\\.\\s*(serialQueue|pool)\\(");

  /** Classes that call WarmExecutors but need no startup initialization, each with its reason. */
  private static final Map<String, String> EXEMPT =
      Map.of(
          "com.limegroup.gnutella.gui.ShellFolderWarmUp",
              "ShellFolderWarmUp.prepareAtStartup() runs on the startup thread",
          "com.limegroup.gnutella.gui.NativeFileIconController",
              "an instance queue IconManager builds on the EDT: frostwire/frostwire#1700 follow-up");

  @Test
  void everyClassStartingAWarmExecutorIsInitializedAtStartupOrExempt() throws IOException {
    List<String> missing = new ArrayList<>();
    for (String holder : holders()) {
      boolean listed =
          JdkWarmUp.EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE.stream()
                  .anyMatch(c -> c.equals(holder) || c.startsWith(holder + "$"))
              || JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains(holder);
      if (!listed && !EXEMPT.containsKey(holder)) {
        missing.add(holder);
      }
    }
    assertTrue(
        missing.isEmpty(),
        "add to JdkWarmUp.EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE (or EXEMPT, with a reason): "
            + missing);
  }

  @Test
  void theExemptionsAreStillHolders() throws IOException {
    List<String> holders = holders();
    for (String exempt : EXEMPT.keySet()) {
      assertTrue(holders.contains(exempt), exempt + " no longer calls WarmExecutors: drop it");
    }
  }

  @Test
  void theListedClassesExistAndInitializeOffTheEdt() {
    for (String name : JdkWarmUp.EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE) {
      assertDoesNotThrow(() -> Class.forName(name, false, getClass().getClassLoader()), name);
    }
    assertDoesNotThrow(JdkWarmUp::initializeExecutorHolders);
  }

  @Test
  void startupInitializesTheHoldersBeforeTheMainWindowIsBuilt() throws IOException {
    String initializer =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"),
            StandardCharsets.UTF_8);
    int holders = initializer.indexOf("JdkWarmUp.initializeExecutorHolders();");
    int window = initializer.indexOf("GUIMediator.safeInvokeAndWait(GUIMediator::instance);");
    assertTrue(holders >= 0 && window > holders, "initialize the holders before the main window");
  }

  /**
   * Fully qualified names of the main classes whose source calls WarmExecutors.serialQueue/pool.
   */
  private static List<String> holders() throws IOException {
    Path root = Path.of("src/main/java");
    List<String> holders = new ArrayList<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file :
          (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
        boolean calls =
            Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(l -> !l.startsWith("*") && !l.startsWith("//") && !l.startsWith("/*"))
                .anyMatch(l -> CALL.matcher(l).find());
        if (calls) {
          String rel = root.relativize(file).toString().replace('/', '.').replace('\\', '.');
          holders.add(rel.substring(0, rel.length() - ".java".length()));
        }
      }
    }
    return holders;
  }
}
