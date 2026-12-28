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

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The splash window measures the first text on the EDT. JdkWarmUp must already be loading the UI
 * fonts by then, or the EDT opens the font files and parses their character maps itself, which took
 * over 5 seconds on a 2-CPU Windows 10 machine (Icebase #fd055dfa087c, GitHub #1308). Initializer
 * needs the whole app around it, so guard the order at source level.
 */
class JdkWarmUpStartupOrderTest {
  private static final Path INITIALIZER =
      Path.of(System.getProperty("user.dir"))
          .resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java");
  private static final String START_WARM_UP =
      "JdkWarmUp.startInBackground(EarlyWindowText::sample,PerformanceMode::warmUpJdkStepsFinished,!PerformanceMode.isLite());";

  @Test
  void warmUpStartsAfterTheLookAndFeelAndBeforeTheSplash() throws Exception {
    String source = Files.readString(INITIALIZER).replaceAll("\\s+", "");
    int lookAndFeel = source.indexOf("ThemeMediator.loadThemeAtStartup(saved);");
    int warmUp = source.indexOf(START_WARM_UP);
    int splash = source.indexOf("switchSplashes(awtSplash);");

    assertTrue(lookAndFeel >= 0, "look and feel installation not found");
    assertTrue(splash >= 0, "splash switch not found");
    // The warm-up reads the look and feel's fonts, so it needs them installed first.
    assertTrue(lookAndFeel < warmUp, "warm-up starts before the look and feel is installed");
    assertTrue(warmUp < splash, "warm-up starts after the splash window measures text");
    assertEquals(warmUp, source.lastIndexOf(START_WARM_UP), "warm-up started twice");
  }

  /** The splash window's native look loaded a library on the EDT (Icebase #7551a70ebb82). */
  @Test
  void theMacLibrariesLoadBeforeTheLookAndFeelAndTheSplash() throws Exception {
    String source = Files.readString(INITIALIZER).replaceAll("\\s+", "");
    int libraries =
        source.indexOf("MacNativeLibraries.loadFrom(CommonUtils.getUserSettingsDir());");

    assertTrue(source.indexOf("preinit();") < libraries, "the settings folder is not known yet");
    assertTrue(
        libraries < source.indexOf("ThemeMediator.loadThemeAtStartup(saved);"),
        "the look and feel may load its library first");
  }

  /**
   * The warm-up loads every fallback font file, under the JDK's global font lock, only once the
   * main window is showing: loading them while the EDT built the setup wizard and the main window
   * made it wait for that lock (Icebase #7d83b84c37c5, #0068ec7873a2, frostwire/frostwire#1544).
   * The signal comes after the window is shown, also when startup leaves it in the tray.
   */
  @Test
  void theFallbackFontSweepStartsOnlyAfterTheMainWindowIsShown() throws Exception {
    String source = Files.readString(INITIALIZER).replaceAll("\\s+", "");
    String signal =
        "GUIMediator.safeInvokeLater(()->SwingUtilities.invokeLater(JdkWarmUp::mainWindowShown));";
    int show = source.indexOf("privatevoidhideSplashAndShowUI(){");
    int visible = source.indexOf("GUIMediator.setAppVisible(true);", show);
    int hidden = source.indexOf("GUIMediator.startupHidden();", show);
    int shown = source.indexOf(signal, show);
    int nextMethod = source.indexOf("privatevoid", show + 1);

    assertTrue(show >= 0 && visible > show && hidden > show, "hideSplashAndShowUI changed");
    assertTrue(shown > visible && shown > hidden, "the sweep may start before the main window");
    assertTrue(shown < nextMethod, "not signaled when the main window shows");
    assertEquals(
        shown + signal.indexOf("mainWindowShown"),
        source.indexOf("mainWindowShown"),
        "signaled before the main window is shown");
    assertEquals(shown, source.lastIndexOf(signal), "signaled twice");
    assertEquals(
        source.indexOf("mainWindowShown"),
        source.lastIndexOf("mainWindowShown"),
        "signaled more than once");
    assertTrue(
        source.indexOf("hideSplashAndShowUI();")
            > source.indexOf("startSetupManager(setupManager);"),
        "the main window shows before the setup wizard");
  }

  /**
   * The "Loading HTML Engine" startup step built an HTML label on the EDT, which parsed the HTML
   * DTD there (Icebase #fb904a5d872d). The startup thread loads it into a model instead.
   */
  @Test
  void htmlEngineLoadsOnTheStartupThreadNotOnTheEdt() throws Exception {
    String source = Files.readString(INITIALIZER).replaceAll("\\s+", "");

    assertFalse(source.contains("createHTMLView("), "an HTML view is built during startup");
    int htmlEngine = source.indexOf("JdkWarmUp.loadHtmlEngine();");
    assertTrue(htmlEngine >= 0, "HTML engine is not loaded at startup");
    int earlyUi = source.indexOf("privatevoidinitializeEarlyUI(){");
    int nextMethod = source.indexOf("privatevoid", earlyUi + 1);
    assertTrue(earlyUi < htmlEngine && htmlEngine < nextMethod, "moved out of initializeEarlyUI");
    assertFalse(
        source.substring(earlyUi, nextMethod).contains("safeInvokeAndWait(()->{JdkWarmUp"),
        "HTML engine loaded on the EDT");
  }
}
