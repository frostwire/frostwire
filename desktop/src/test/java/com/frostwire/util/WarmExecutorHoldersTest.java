/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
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
          "ShellFolderWarmUp.prepareAtStartup() runs on the startup thread");

  /** The thread each listed holder starts, by the name its WarmExecutors call gives it. */
  private static final List<String> THREAD_NAMES =
      List.of(
          "LibraryUtils-Executor",
          "TransferDetailFiles-Rebuild",
          "TorrentControl",
          "FileChooserIcons",
          "FileChooserDirectoryDisplayLoader",
          "NativeFolderPicker",
          "IconLoader",
          "DesktopParallelExecutor",
          "BackgroundQueuedExecutor",
          "clipboard parser",
          "SearchMediator-SearchQueue");

  @Test
  void everyClassStartingAWarmExecutorIsInitializedAtStartupOrExempt() throws IOException {
    List<String> all = new ArrayList<>(JdkWarmUp.EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE);
    all.addAll(JdkWarmUp.TRANSLATED_EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE);
    all.addAll(JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE);
    List<String> missing = new ArrayList<>();
    for (Map.Entry<String, Integer> holder : holders().entrySet()) {
      String name = holder.getKey();
      long listed = all.stream().filter(c -> c.equals(name) || c.startsWith(name + "$")).count();
      // One list entry per call: a second holder in the same file needs its own entry.
      if (listed < holder.getValue() && !EXEMPT.containsKey(name)) {
        missing.add(name + " (" + holder.getValue() + " calls, " + listed + " listed)");
      }
    }
    assertTrue(
        missing.isEmpty(),
        "add to JdkWarmUp.EXECUTOR_HOLDER_CLASSES_TO_INITIALIZE (or EXEMPT, with a reason): "
            + missing);
  }

  @Test
  void theExemptionsAreStillHolders() throws IOException {
    Map<String, Integer> holders = holders();
    for (String exempt : EXEMPT.keySet()) {
      assertTrue(holders.containsKey(exempt), exempt + " no longer calls WarmExecutors: drop it");
    }
  }

  @Test
  void initializingTheHoldersStartsEveryWorkerThread() {
    JdkWarmUp.initializeExecutorHolders();
    JdkWarmUp.initializeTranslatedExecutorHolders();

    Set<String> alive = new HashSet<>();
    for (Thread t : Thread.getAllStackTraces().keySet()) {
      if (t.isAlive()) {
        alive.add(t.getName());
      }
    }
    for (String name : THREAD_NAMES) {
      assertTrue(alive.contains(name), "no live thread named " + name);
    }
  }

  @Test
  void startupInitializesTheHoldersAroundTheSetupWizard() throws IOException {
    String initializer =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"),
            StandardCharsets.UTF_8);
    int early = initializer.indexOf("private void initializeEarlyUI()");
    int earlyCall = initializer.indexOf("JdkWarmUp.initializeExecutorHolders();", early);
    int earlyEnd = initializer.indexOf("\n  }\n", early);
    assertTrue(early >= 0 && earlyCall > early && earlyCall < earlyEnd, "in initializeEarlyUI");

    int callEarlyUi = initializer.indexOf("    initializeEarlyUI();");
    int wizard = initializer.indexOf("    startSetupManager(setupManager);");
    assertTrue(callEarlyUi >= 0 && wizard > callEarlyUi, "the early UI step precedes the wizard");

    int translated = initializer.indexOf("JdkWarmUp.initializeTranslatedExecutorHolders();");
    int window = initializer.indexOf("GUIMediator.safeInvokeAndWait(GUIMediator::instance);");
    assertTrue(
        translated > wizard && window > translated,
        "the translated holders go after the wizard and before the main window");
  }

  /** Main classes whose source calls WarmExecutors.serialQueue/pool, with the number of calls. */
  private static Map<String, Integer> holders() throws IOException {
    Path root = Path.of("src/main/java");
    Map<String, Integer> holders = new TreeMap<>();
    try (Stream<Path> files = Files.walk(root)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
        long calls =
            Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                .map(String::strip)
                .filter(l -> !l.startsWith("*") && !l.startsWith("//") && !l.startsWith("/*"))
                .filter(l -> CALL.matcher(l).find())
                .count();
        if (calls > 0) {
          String rel = root.relativize(file).toString().replace('/', '.').replace('\\', '.');
          holders.put(rel.substring(0, rel.length() - ".java".length()), (int) calls);
        }
      }
    }
    return holders;
  }
}
