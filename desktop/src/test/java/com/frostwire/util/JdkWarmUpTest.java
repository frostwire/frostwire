/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.frostwire.gui.theme.PlatformFonts;
import java.awt.Color;
import java.awt.EventQueue;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.stream.Collectors;
import javax.swing.ActionMap;
import javax.swing.InputMap;
import javax.swing.KeyStroke;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.nimbus.NimbusLookAndFeel;
import javax.swing.text.html.parser.DTD;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdkWarmUpTest {

  @Test
  void macLabelsShapeAllTabLabelFacesBeforeTheFirstComplexTabLabel() throws Exception {
    String source = warmUpSource().replaceAll("\\s+", "");
    int warm =
        source.indexOf(
            "if(OSUtils.isMacOSX()){warmUpLabelCascades(label,bold,PlatformFonts.TRANSFER_DETAIL_LINK);");
    assertTrue(warm >= 0 && warm < source.indexOf("awaitSplashShown(SPLASH_SHOWN"));
    List<Integer> shaped = new ArrayList<>();
    class LabelFont extends Font {
      private static final long serialVersionUID = 1L;

      LabelFont(int style) {
        super(Font.SANS_SERIF, style, 12);
      }

      @Override
      public GlyphVector layoutGlyphVector(
          FontRenderContext context, char[] text, int start, int limit, int flags) {
        if (limit > start) {
          shaped.add(getStyle());
        }
        return super.layoutGlyphVector(context, text, start, limit, flags);
      }
    }
    JdkWarmUp.warmUpLabelCascades(
        new LabelFont(Font.PLAIN), new LabelFont(Font.BOLD), new LabelFont(Font.PLAIN));
    assertEquals(List.of(Font.PLAIN, Font.BOLD, Font.PLAIN), shaped);
  }

  @Test
  void distinctFontsKeepsOneFontPerFamilyAndStyleAndSkipsOtherValues() {
    UIDefaults defaults = new UIDefaults();
    defaults.put("Label.font", new Font(Font.DIALOG, Font.PLAIN, 12));
    defaults.put("Table.font", new Font(Font.DIALOG, Font.PLAIN, 13)); // same data, other size
    defaults.put("TitledBorder.font", new Font(Font.DIALOG, Font.BOLD, 12));
    defaults.put("TextArea.font", new Font(Font.MONOSPACED, Font.PLAIN, 12));
    defaults.put("Label.foreground", Color.BLACK);
    defaults.put("Button.margin", "not a font");

    List<Font> fonts = JdkWarmUp.distinctFonts(defaults);

    assertEquals(
        Set.of("Dialog/0", "Dialog/1", "Monospaced/0"),
        fonts.stream().map(f -> f.getName() + "/" + f.getStyle()).collect(Collectors.toSet()));
    assertEquals(3, fonts.size());
  }

  /**
   * On a scaled display Swing paints through the screen's scale, and font strikes are keyed by
   * their transform: the warm-up must also rasterize at that scale (Icebase #c8c8e424495c,
   * frostwire/frostwire#1346).
   */
  @Test
  void glyphsAreWarmedAtTheScreenScaleToo() {
    AffineTransform scaled = AffineTransform.getScaleInstance(1.5, 1.5);

    List<AffineTransform> transforms = JdkWarmUp.glyphTransforms(scaled);

    assertEquals(List.of(new AffineTransform(), scaled), transforms);
    assertEquals(List.of(new AffineTransform()), JdkWarmUp.glyphTransforms(new AffineTransform()));
    assertEquals(List.of(new AffineTransform()), JdkWarmUp.glyphTransforms(null));
    assertDoesNotThrow(
        () ->
            JdkWarmUp.rasterizeGlyphs(
                PlatformFonts.dialog(Font.PLAIN, 12), null, "FrostWire", scaled));
  }

  @Test
  void fallbackSlotFontsIncludeTheSetupWizardTitleFont() {
    // SetupWindow's title is a 16 pt bold Dialog; its fallback slots are Dialog bold's.
    Font title = PlatformFonts.dialog(Font.BOLD, 16);

    List<Font> fonts = JdkWarmUp.fallbackSlotFonts(new UIDefaults());

    assertTrue(
        fonts.stream()
            .anyMatch(
                f ->
                    f.getFontName().equals(title.getFontName())
                        && f.getStyle() == title.getStyle()),
        "Dialog bold is warmed up before the splash: " + fonts);
  }

  @Test
  void fallbackSlotFontsKeepOneFontPerFamilyAndStyle() {
    UIDefaults defaults = new UIDefaults();
    defaults.put("Label.font", new FontUIResource(PlatformFonts.dialog(Font.PLAIN, 13)));

    List<Font> fonts = JdkWarmUp.fallbackSlotFonts(defaults);

    assertEquals(
        fonts.size(),
        fonts.stream().map(f -> f.getFontName() + "/" + f.getStyle()).distinct().count());
  }

  /**
   * Before the splash, each UI font loads only the fallback slots its first windows' text needs: a
   * character is looked up slot by slot until one maps it, so asking for the text's characters
   * loads the slots up to its script's font. The unmapped code point the warm-up used walked every
   * slot of every UI font, dozens of font files under the JDK's global font lock, while the EDT
   * waited for that lock to build the wizard and the main window (Icebase #7d83b84c37c5,
   * #0068ec7873a2, frostwire/frostwire#1544).
   */
  @Test
  void initializeSlotsForLooksUpOnlyTheTextsCharacters() {
    List<Integer> asked = new ArrayList<>();
    Font font =
        new Font(Font.DIALOG, Font.BOLD, 12) {
          @Override
          public boolean canDisplay(int codePoint) {
            asked.add(codePoint);
            return super.canDisplay(codePoint);
          }
        };
    String text = "Next >> 次へ Next";

    JdkWarmUp.initializeSlotsFor(font, text);

    assertEquals(text.codePoints().distinct().boxed().toList(), asked);
    assertFalse(asked.contains(0x0378), "walked every slot");
  }

  @Test
  void beforeTheSplashTheFontsLoadOnlyTheSlotsOfTheFirstWindowsText() throws Exception {
    String source = warmUpSource();
    String beforeSplash =
        source.substring(0, source.indexOf("awaitSplashShown(SPLASH_SHOWN")).replaceAll("\\s+", "");

    assertTrue(
        beforeSplash.contains(
            "for(Fontfont:fallbackSlotFonts(UIManager.getDefaults())){initializeSlotsFor(font,text);}"),
        "the UI fonts (Dialog bold included, #1329) don't load the first windows' slots");
    assertTrue(
        beforeSplash.contains("Stringtext=earlyWindowText(earlyWindowText);"),
        "the slots are not those of the first windows' text");
    for (String sweep :
        List.of(
            "UNMAPPED_CODE_POINT", "SCRIPT_GLYPH_SAMPLE", "warmUpTextLayout(", "SHAPING_SAMPLE")) {
      assertFalse(beforeSplash.contains(sweep), sweep + " loads every slot before the splash");
    }
  }

  /**
   * Every other fallback slot loads only once the main window is showing, on its own thread below
   * normal priority, so the EDT building the wizard and the main window doesn't wait for the font
   * lock behind dozens of font files (Icebase #7d83b84c37c5, #0068ec7873a2,
   * frostwire/frostwire#1544).
   */
  @Test
  void theFallbackFontSweepWaitsForTheMainWindowAndRunsBelowNormalPriority() throws Exception {
    CountDownLatch mainWindowShown = new CountDownLatch(1);
    CountDownLatch swept = new CountDownLatch(1);
    AtomicReference<Thread> sweeper = new AtomicReference<>();

    Thread thread =
        JdkWarmUp.startFallbackFontSweep(
            mainWindowShown,
            TimeUnit.MINUTES.toMillis(1),
            () -> {
              sweeper.set(Thread.currentThread());
              swept.countDown();
            });

    assertTrue(thread.isDaemon());
    assertTrue(thread.getPriority() < Thread.NORM_PRIORITY, "competes with the EDT");
    assertFalse(swept.await(300, TimeUnit.MILLISECONDS), "swept before the main window showed");
    mainWindowShown.countDown();
    assertTrue(swept.await(5, TimeUnit.SECONDS), "not swept after the main window showed");
    assertSame(thread, sweeper.get());
    thread.join();
  }

  @Test
  void theFallbackFontSweepGivesUpWaitingForAMainWindowThatNeverShows() throws Exception {
    CountDownLatch swept = new CountDownLatch(1);
    JdkWarmUp.startFallbackFontSweep(new CountDownLatch(1), 50, swept::countDown);
    assertTrue(swept.await(5, TimeUnit.SECONDS));
  }

  /**
   * Automatic picks Lite after a slow warm-up (frostwire/frostwire#1555): the JDK steps report how
   * long they ran, and a step that failed reports nothing.
   */
  @Test
  void timedStepsReportHowLongTheyRan() throws Exception {
    List<Long> reported = new ArrayList<>();
    JdkWarmUp.timed(
            () -> {
              try {
                Thread.sleep(20);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            },
            reported::add)
        .run();
    assertEquals(1, reported.size());
    assertTrue(reported.get(0) >= 20, "reported " + reported.get(0) + " ms");

    Runnable failing =
        JdkWarmUp.timed(
            () -> {
              throw new IllegalStateException("step failed");
            },
            reported::add);
    try {
      failing.run();
    } catch (IllegalStateException expected) {
      // tracked() still counts the step as finished
    }
    assertEquals(1, reported.size(), "a failed step reported a time");
    String start = methodSource("public static void startInBackground(").replaceAll("\\s+", "");
    assertTrue(
        start.contains("tracked(timed(()->warmUp(earlyWindowText),jdkStepsDone))"),
        "the JDK steps aren't timed");
  }

  /**
   * Lite runs a cheap subset of the font sweep (frostwire/frostwire#1555, #1562): the warm-up has
   * the same three threads in both modes, and finishes when all three are done.
   */
  @Test
  void liteRunsTheCheapFontSweepAndStillFinishes() throws Exception {
    assertEquals(3, JdkWarmUp.warmUpThreads());
    WarmUpProgress progress = new WarmUpProgress();
    progress.start(JdkWarmUp.warmUpThreads(), 0);
    progress.stepFinished(1);
    progress.stepFinished(2);
    assertFalse(progress.snapshot(3).done(), "the Lite sweep is a step too");
    progress.stepFinished(3);
    assertTrue(progress.snapshot(4).done());
    String start = methodSource("public static void startInBackground(").replaceAll("\\s+", "");
    assertTrue(
        start.contains("}else{")
            && start.contains(
                "startFallbackFontSweep(MAIN_WINDOW_SHOWN,MAIN_WINDOW_WAIT_MS,tracked(JdkWarmUp::sweepFallbackFontsLite));"),
        "Lite doesn't start its cheap sweep");
    assertTrue(JdkWarmUp.LITE_SWEEP_FONTS >= 1 && JdkWarmUp.LITE_SWEEP_FONTS <= 3);
    String liteSweep =
        methodSource("private static void sweepFallbackFontsLite() {").replaceAll("\\s+", "");
    assertTrue(liteSweep.contains("rasterizeGlyphs(font,desktopHints,SCRIPT_GLYPH_SAMPLE)"));
    assertFalse(liteSweep.contains("initializeAllSlots"), "Lite loads every slot");
    assertFalse(liteSweep.contains("createSlotStrikes"), "Lite creates every slot's strike");
    String initializer =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java"))
            .replaceAll("\\s+", "");
    assertTrue(
        initializer.contains("PerformanceMode::warmUpJdkStepsFinished,!PerformanceMode.isLite());"),
        "the font sweep runs in Lite");
  }

  @Test
  void everyFallbackSlotLoadsOnlyInTheSweepStartedForTheMainWindow() throws Exception {
    String warmUp = warmUpSource();
    for (String sweep :
        List.of(
            "UNMAPPED_CODE_POINT", "SCRIPT_GLYPH_SAMPLE", "warmUpTextLayout(", "sweepFallback")) {
      assertFalse(warmUp.contains(sweep), sweep + " runs before the main window shows");
    }
    String start = methodSource("public static void startInBackground(").replaceAll("\\s+", "");
    assertTrue(
        start.contains(
            "if(fontSweep){startFallbackFontSweep(MAIN_WINDOW_SHOWN,MAIN_WINDOW_WAIT_MS,tracked(JdkWarmUp::sweepFallbackFonts));}"),
        "startInBackground doesn't start the sweep for the main window, or not only when asked");
    assertTrue(
        methodSource("private static void sweepFallbackFonts() {")
            .replaceAll("\\s+", "")
            .contains(
                "for(Fontfont:fallbackSlotFonts(UIManager.getDefaults())){initializeAllSlots(font,"),
        "the sweep doesn't load every UI font's slots");
  }

  /**
   * The sweep loads a font's slots a few at a time, one script after another and every remaining
   * slot last, pausing after each lookup so the EDT can take the font lock in between.
   */
  @Test
  void initializeAllSlotsLooksUpOneScriptAtATimeAndPausesBetween() {
    List<String> calls = new ArrayList<>();
    Font font =
        new Font(Font.DIALOG, Font.PLAIN, 12) {
          @Override
          public boolean canDisplay(int codePoint) {
            calls.add(Integer.toHexString(codePoint));
            return super.canDisplay(codePoint);
          }
        };

    JdkWarmUp.initializeAllSlots(font, () -> calls.add("pause"));

    int[] codePoints = JdkWarmUp.SLOT_SWEEP_CODE_POINTS;
    List<String> expected = new ArrayList<>();
    for (int cp : codePoints) {
      expected.add(Integer.toHexString(cp));
      expected.add("pause");
    }
    assertEquals(expected, calls);
    assertEquals(0x0378, codePoints[codePoints.length - 1], "every remaining slot last");
    Set<Character.UnicodeScript> scripts = new HashSet<>();
    for (int i = 0; i < codePoints.length - 1; i++) {
      assertTrue(scripts.add(Character.UnicodeScript.of(codePoints[i])), "a script twice");
    }
    assertTrue(scripts.contains(Character.UnicodeScript.HAN), scripts.toString());
    assertTrue(scripts.contains(Character.UnicodeScript.ARABIC), scripts.toString());
  }

  /**
   * Loading a slot reads its character map, not its scaler: the first table cell, label or bold
   * caption with text in the slot's script created the slot font's strike and scaler, reading the
   * font file, on the EDT (Icebase #b1a05774f024, #0bf97dd98611, #392d07638e23,
   * frostwire/frostwire#1562). The sweep creates them, after the main window shows, for the fonts
   * text paints with and their bold.
   */
  @Test
  void theSweepCreatesEverySlotsStrikeForTheTextFontsAndTheirBold() throws Exception {
    String sweep =
        methodSource("private static void sweepFallbackFonts() {").replaceAll("\\s+", "");
    assertTrue(
        sweep.contains(
            "for(Fontfont:slotStrikeFonts(UIManager.getDefaults())){"
                + "initializeAllSlots(font,JdkWarmUp::releaseFontLock);"
                + "int[]codePoints=oneCodePointPerSlot(font,candidates);"
                + "for(AffineTransformtransform:glyphTransforms(screenTransform())){"
                + "createSlotStrikes(font,desktopHints,transform,codePoints,"
                + "JdkWarmUp::releaseFontLock);"),
        "the sweep doesn't create each slot's strike for the text fonts");
    assertFalse(warmUpSource().contains("createSlotStrikes"), "slot strikes before the splash");

    UIDefaults defaults = new UIDefaults();
    Font label = new FontUIResource(Font.SANS_SERIF, Font.PLAIN, 13);
    defaults.put("Label.font", label);
    defaults.put("Table.font", new FontUIResource(label.deriveFont(15f)));
    Set<Font> fonts = JdkWarmUp.slotStrikeFonts(defaults);
    assertTrue(fonts.containsAll(JdkWarmUp.textFonts(defaults)), fonts::toString);
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD)), "the bold label font");
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD, 15f)), "the bold table font");
    assertTrue(fonts.containsAll(JdkWarmUp.mainWindowPlatformFonts()), fonts::toString);
  }

  /**
   * The sweep measures one code point of each slot the font maps any candidate with, so every slot
   * the script sample reaches gets its strike, and no slot is measured twice.
   */
  @Test
  void oneCodePointPerSlotCoversEverySlotOfTheCandidatesOnce() {
    Font font = new Font(Font.DIALOG, Font.PLAIN, 12);
    int[] candidates = JdkWarmUp.slotCandidateCodePoints();
    int[] codePoints = JdkWarmUp.oneCodePointPerSlot(font, candidates);

    Set<Integer> measured = new HashSet<>();
    for (int cp : codePoints) {
      assertTrue(font.canDisplay(cp), Integer.toHexString(cp));
      assertTrue(measured.add(slotOf(font, cp)), "slot measured twice: " + Integer.toHexString(cp));
    }
    Set<Integer> expected = new HashSet<>();
    for (int cp : candidates) {
      if (font.canDisplay(cp)) {
        expected.add(slotOf(font, cp));
      }
    }
    JdkWarmUp.SCRIPT_GLYPH_SAMPLE
        .codePoints()
        .filter(cp -> Character.isLetter(cp) && font.canDisplay(cp))
        .forEach(cp -> expected.add(slotOf(font, cp)));
    assertEquals(expected, measured);
  }

  private static int slotOf(Font font, int codePoint) {
    return font.createGlyphVector(
                new java.awt.font.FontRenderContext(null, true, true),
                Character.toString(codePoint))
            .getGlyphCode(0)
        >>> 24;
  }

  /** A letter of every script and code points spread over each block, never the same twice. */
  @Test
  void slotCandidatesSpanEveryScriptAndBlock() {
    int[] candidates = JdkWarmUp.slotCandidateCodePoints();
    assertEquals(candidates.length, Arrays.stream(candidates).distinct().count(), "duplicates");
    Set<Character.UnicodeScript> scripts = new HashSet<>();
    Set<Character.UnicodeBlock> blocks = new HashSet<>();
    for (int cp : candidates) {
      assertFalse(Character.isWhitespace(cp) || Character.isISOControl(cp), "invisible " + cp);
      scripts.add(Character.UnicodeScript.of(cp));
      blocks.add(Character.UnicodeBlock.of(cp));
    }
    for (Character.UnicodeScript script :
        List.of(
            Character.UnicodeScript.MALAYALAM,
            Character.UnicodeScript.SINHALA,
            Character.UnicodeScript.TAMIL,
            Character.UnicodeScript.ETHIOPIC,
            Character.UnicodeScript.HAN)) {
      assertTrue(scripts.contains(script), "missing " + script);
    }
    assertTrue(blocks.contains(Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_B));
    assertTrue(blocks.contains(Character.UnicodeBlock.MATHEMATICAL_OPERATORS));
    assertTrue(blocks.contains(Character.UnicodeBlock.EMOTICONS));
    // Scanning every code point instead took over a minute per font.
    assertTrue(candidates.length < 5_000, "candidates: " + candidates.length);
  }

  @Test
  void createSlotStrikesMeasuresEachCodePointAndPausesAfterEach() {
    Font font = new Font(Font.DIALOG, Font.PLAIN, 12);
    int[] codePoints = JdkWarmUp.oneCodePointPerSlot(font, JdkWarmUp.slotCandidateCodePoints());
    List<Thread> pauses = new ArrayList<>();
    for (AffineTransform transform :
        JdkWarmUp.glyphTransforms(AffineTransform.getScaleInstance(1.5, 1.5))) {
      JdkWarmUp.createSlotStrikes(
          font,
          Map.of(
              RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB),
          transform,
          codePoints,
          () -> pauses.add(Thread.currentThread()));
    }
    assertEquals(2 * codePoints.length, pauses.size());
  }

  @Test
  void theEarlyWindowTextAddsLatinDigitsAndPunctuation() {
    String ascii = JdkWarmUp.GLYPH_SAMPLE;
    assertEquals("Weiter >> " + ascii, JdkWarmUp.earlyWindowText(() -> "Weiter >>"));
    assertEquals(ascii, JdkWarmUp.earlyWindowText(() -> null));
    assertEquals(
        ascii,
        JdkWarmUp.earlyWindowText(
            () -> {
              throw new IllegalStateException("no translations");
            }));
    assertTrue(ascii.contains("0123456789"));
    for (char c : ".,:;!?()%".toCharArray()) {
      assertTrue(ascii.indexOf(c) >= 0, "missing " + c);
    }
  }

  @Test
  void distinctFontsOfEmptyDefaultsIsEmpty() {
    assertTrue(JdkWarmUp.distinctFonts(new UIDefaults()).isEmpty());
  }

  /**
   * The installed look and feel's own fonts must be warmed, not just the ones the app put in
   * UIManager. Warming only those left the composite "SansSerif" font every Nimbus label paints
   * with untouched, and the setup wizard's first HTML label initialized its fallback slots on the
   * EDT (Icebase #c9979532ec80, GitHub #1329).
   */
  @Test
  void distinctFontsOfInstalledLookAndFeelIncludeItsComponentFonts() throws Exception {
    LookAndFeel previous = UIManager.getLookAndFeel();
    UIManager.setLookAndFeel(new NimbusLookAndFeel());
    try {
      UIManager.put("Table.font.bold", new FontUIResource(Font.SANS_SERIF, Font.BOLD, 12));
      Font label = UIManager.getFont("Label.font");

      List<Font> fonts = JdkWarmUp.distinctFonts(UIManager.getDefaults());

      assertTrue(
          fonts.stream()
              .anyMatch(f -> f.getName().equals(label.getName()) && f.getStyle() == Font.PLAIN),
          fonts::toString);
      assertTrue(fonts.stream().anyMatch(f -> f.getStyle() == Font.BOLD), fonts::toString);
    } finally {
      UIManager.put("Table.font.bold", null);
      UIManager.setLookAndFeel(previous);
    }
  }

  /**
   * MigLayout's static setup (PlatformDefaults → UnitValue → Introspector.getBeanInfo) ran on the
   * EDT when the main window built its first MigLayout (Icebase #45e2b9508e6d).
   */
  @Test
  void migLayoutDefaultsAreInitializedByTheWarmUp() {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("net.miginfocom.layout.PlatformDefaults"));
  }

  /**
   * The first component added to a MigLayout container initializes SwingComponentWrapper, whose
   * static initializer looks methods up by reflection; it ran on the EDT while the main window's
   * header was built (Icebase #f0a59fd34e60, frostwire/frostwire#1527). Loading the package is not
   * enough: the class has to be initialized.
   */
  @Test
  void migLayoutComponentWrapperIsInitializedByTheWarmUp() throws Exception {
    String wrapper = "net.miginfocom.swing.SwingComponentWrapper";
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains(wrapper));
    // The name must be a real class, or the warm-up would skip it silently.
    Class.forName(wrapper, false, JdkWarmUpTest.class.getClassLoader());
  }

  /**
   * The first drag from a table creates a DragSourceContext; its static initializer ran on the EDT
   * (Icebase #e1c372ba0f4b) after DragSource itself was already warmed up.
   */
  @Test
  void dragSourceContextIsInitializedOffTheEdt() {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("java.awt.dnd.DragSourceContext"));
  }

  /**
   * The first tooltip ran PopupFactory's static initializer on the EDT
   * (ToolTipManager.showTipWindow, Icebase #5749af9dee1c).
   */
  @Test
  void popupFactoryIsInitializedByTheWarmUp() {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("javax.swing.PopupFactory"));
  }

  /**
   * The dark theme's first icon brightening (RescaleOp) loaded the native imaging library on the
   * EDT as the Library opened (Icebase #7150ddfe3582, frostwire/frostwire#1475).
   */
  @Test
  void theNativeImagingLibraryIsInitializedByTheWarmUp() {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("sun.awt.image.ImagingLib"));
  }

  /**
   * The main window's first text field initialized Swing's text classes (BasicTextUI and its
   * DefaultEditorKit) on the EDT (Icebase #a105a117d60a, frostwire/frostwire#1480).
   */
  @Test
  void theTextComponentUiIsInitializedByTheWarmUpAndItsNestedClassesLoaded() throws Exception {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("javax.swing.plaf.basic.BasicTextUI"));
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(source.contains("Class.forName(className).getDeclaredClasses();"));
  }

  /**
   * The first text field's highlighter loaded a nested JDK class on the EDT (Icebase
   * #aeedf97b8f8a). The warm-up loads each listed class's nested classes, so listing the outer
   * class covers them.
   */
  @Test
  void theHighlighterClassesAreLoadedByTheWarmUp() throws Exception {
    assertNestedClassIsWarmedUp("javax.swing.text.DefaultHighlighter", "SafeDamager");
  }

  /**
   * The splash window is the first root pane, and its UI's RootPaneInputMap was loaded on the EDT
   * (Icebase #2550522ba4dc). The background warm-up hadn't reached it on a 2-CPU machine (Icebase
   * #e6bb648dd725, frostwire/frostwire#1323), so the splash's own pre-step, which runs before the
   * splash is built, initializes BasicRootPaneUI and loads its nested classes.
   */
  @Test
  void theRootPaneInputMapIsLoadedBeforeTheSplash() throws Exception {
    assertTrue(
        JdkWarmUp.splashClassesToInitialize(true).contains("java.awt.event.KeyEvent"),
        "The first Windows root pane can load native libraries while resolving key bindings");
    assertTrue(
        JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.containsAll(
            List.of(
                "javax.swing.plaf.basic.BasicRootPaneUI",
                "javax.swing.plaf.synth.SynthRootPaneUI")));
    assertTrue(
        Arrays.stream(Class.forName("javax.swing.plaf.basic.BasicRootPaneUI").getDeclaredClasses())
            .anyMatch(c -> c.getSimpleName().equals("RootPaneInputMap")));
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    String splash = source.substring(source.indexOf("publicstaticvoidinitializeSplashClasses(){"));
    splash = splash.substring(0, splash.indexOf("}"));
    assertTrue(
        splash.contains("initializeClasses(splashClassesToInitialize(OSUtils.isWindows()));"),
        "the splash pre-step doesn't initialize the splash classes");
    String initialize =
        source.substring(source.indexOf("staticvoidinitializeClasses(List<String>classNames){"));
    initialize = initialize.substring(0, initialize.indexOf("LOG.warn"));
    assertTrue(
        initialize.contains("Class.forName(className).getDeclaredClasses();"),
        "initializeClasses doesn't load nested classes");
  }

  /**
   * The splash's StatusComponent lays out with a BoxLayout and calls GUIUtils, and the EDT loaded
   * BoxLayout from the JDK's module image and ran GUIUtils' static initializer while building the
   * splash on a 4-CPU machine (Icebase #9910992021ac, #977ae4aaf003, frostwire/frostwire#1563). The
   * splash's own pre-step initializes both before the splash is built.
   */
  @Test
  void theSplashStatusComponentsClassesAreInitializedBeforeTheSplash() {
    for (String className :
        List.of("javax.swing.BoxLayout", "com.limegroup.gnutella.gui.GUIUtils")) {
      assertTrue(
          JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized before the splash");
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  /**
   * The skin fills the splash's progress bar with a Path2D, and the first such fill ran
   * ProcessPath's static initializer on the EDT while the splash painted (Icebase #a2162b5a1cd2).
   * The background warm-up can't be relied on to get there first, so the splash's own pre-step
   * initializes it.
   */
  @Test
  void theSplashProgressBarsPathFillIsInitializedBeforeTheSplash() {
    String className = "sun.java2d.loops.ProcessPath";
    assertTrue(
        JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains(className),
        className + " is not initialized before the splash");
    assertDoesNotThrow(() -> Class.forName(className), className);
  }

  /**
   * The splash's JWindow is the first root pane, and creating it made UIManager build the default
   * LayoutFocusTraversalPolicy: SortingFocusTraversalPolicy's static initializer ran on the EDT
   * while the system was idle, waiting on the disk (Icebase #1aefbe184b7d, #4961cab0e5c8,
   * frostwire/frostwire#1563).
   */
  @Test
  void theSplashFocusTraversalPolicyIsInitializedBeforeTheSplash() {
    assertTrue(
        JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains("javax.swing.LayoutFocusTraversalPolicy"),
        "the splash's focus traversal policy is not initialized before the splash");
    assertDoesNotThrow(() -> Class.forName("javax.swing.LayoutFocusTraversalPolicy"));
  }

  /**
   * The first table built read its settings file in TableSettings' static initializer on the EDT
   * (Icebase #1811854a508b, frostwire/frostwire#1577), and the first shape a skin painted ran
   * ShapeSpanIterator's native field-ID lookup there (Icebase #a8c1a29e4560, #1563): the startup
   * thread initializes both once the splash shows.
   */
  @Test
  void theFirstTablesSettingsAndTheShapeSpanIteratorAreInitializedOffTheEdt() {
    for (String className :
        List.of(
            "com.limegroup.gnutella.gui.tables.TableSettings",
            "sun.java2d.pipe.ShapeSpanIterator")) {
      assertTrue(
          JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized by the startup thread");
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  /**
   * The menus' and the search field's UI classes, the HTML text views of the update popup and
   * TextLayout were first initialized on the EDT (frostwire/frostwire#1617).
   */
  @Test
  void theMenuTextFieldHtmlAndTextLayoutClassesAreInitializedOffTheEdt() {
    for (String className :
        List.of(
            "javax.swing.plaf.basic.BasicMenuUI",
            "javax.swing.plaf.synth.SynthMenuUI",
            "javax.swing.plaf.basic.BasicMenuBarUI",
            "javax.swing.plaf.synth.SynthMenuBarUI",
            "javax.swing.text.JTextComponent",
            "javax.swing.JTextField",
            "javax.swing.text.DefaultCaret",
            "javax.swing.plaf.synth.SynthTextFieldUI",
            "javax.swing.plaf.basic.BasicHTML",
            "javax.swing.text.html.StyleSheet",
            "javax.swing.text.html.BlockView",
            "javax.swing.text.html.CSSBorder",
            "java.awt.font.TextLayout")) {
      assertTrue(
          JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized by the startup thread");
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  /**
   * Path2D.getPathIterator constructs an iterator nested in Path2D.Double/Float: a skin painting a
   * gradient loaded it on the EDT (Icebase #c984d7010b0f, frostwire/frostwire#1619).
   */
  @Test
  void thePathIteratorClassesOfPath2DAreInitializedOffTheEdt() {
    for (String className : List.of("java.awt.geom.Path2D$Double", "java.awt.geom.Path2D$Float")) {
      assertTrue(
          JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized by the startup thread");
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  /**
   * JTable creates its default renderers from nested classes, which the first table's constructor
   * read from disk on the EDT as the Search tab was built (Icebase #a4760dcbbded,
   * frostwire/frostwire#1692).
   */
  @Test
  void theDefaultTableRenderersAreLoadedOffTheEdt() throws Exception {
    String table = "javax.swing.JTable";
    assertTrue(
        JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(table), table + " is not warmed up");
    assertTrue(
        Arrays.stream(Class.forName(table).getDeclaredClasses())
            .anyMatch(c -> c.getSimpleName().equals("BooleanRenderer")),
        "BooleanRenderer is not a nested class of " + table + " on this JDK");
  }

  /**
   * The search field's suggestions list was the first JList: BasicListUI's static initializer ran
   * on the EDT as the first suggestions popped up (Icebase #c0e323953897,
   * frostwire/frostwire#1501).
   */
  @Test
  void theListUiIsInitializedByTheWarmUp() throws Exception {
    assertNestedClassIsWarmedUp("javax.swing.plaf.basic.BasicListUI", "Handler");
  }

  /**
   * The setup wizard's MultiLineLabel was the first JTextArea, and wrapping its lines built a
   * WrappedPlainView: both initialized on the EDT as the wizard opened (Icebase #394182e705b5,
   * frostwire/frostwire#1505).
   */
  @Test
  void theWrappingTextAreaClassesAreInitializedByTheWarmUp() throws Exception {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("javax.swing.plaf.basic.BasicTextAreaUI"));
    assertNestedClassIsWarmedUp("javax.swing.text.WrappedPlainView", "WrappedLine");
  }

  /**
   * The Library's tree is the main window's first JTree, and its UI and default cell renderer were
   * initialized on the EDT (Icebase #8e40e9608fb0, frostwire/frostwire#1506).
   */
  @Test
  void theTreeClassesAreInitializedByTheWarmUp() throws Exception {
    assertTrue(
        JdkWarmUp.CLASSES_TO_INITIALIZE.containsAll(
            List.of(
                "javax.swing.plaf.basic.BasicTreeUI", "javax.swing.tree.DefaultTreeCellRenderer")));
    assertNestedClassIsWarmedUp("javax.swing.plaf.synth.SynthTreeUI", "SynthTreeCellRenderer");
  }

  /**
   * BasicTableUI's static initializer builds the TransferHandler every table shares, and ran on the
   * EDT in LimeJTable's constructor as the Library's file table was built (Icebase #750e1c9c3dc7,
   * frostwire/frostwire#1563). It is initialized once the splash is showing, not while the EDT
   * builds it (frostwire/frostwire#1534).
   */
  @Test
  void theTableUiIsInitializedByTheWarmUpAfterTheSplashIsShowing() throws Exception {
    String tableUi = "javax.swing.plaf.basic.BasicTableUI";
    assertTrue(
        JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(tableUi),
        tableUi + " is not warmed up");
    assertFalse(JdkWarmUp.CLASSES_TO_INITIALIZE.contains(tableUi), "warmed up before the splash");
    assertTrue(
        Arrays.stream(Class.forName(tableUi).getDeclaredClasses())
            .anyMatch(c -> c.getSimpleName().equals("TableTransferHandler")),
        "TableTransferHandler is not a nested class of " + tableUi + " on this JDK");

    String source = warmUpSource();
    int splashWait = source.indexOf("awaitSplashShown(SPLASH_SHOWN");
    int mainWindowClasses = source.indexOf("initializeClasses(MAIN_WINDOW_CLASSES_TO_INITIALIZE);");
    assertTrue(splashWait >= 0 && mainWindowClasses >= 0, "warmUp() lost a step");
    assertTrue(mainWindowClasses > splashWait, "initialized while the EDT may build the splash");
  }

  private static void assertNestedClassIsWarmedUp(String outer, String nested) throws Exception {
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains(outer), outer + " is not warmed up");
    assertTrue(
        Arrays.stream(Class.forName(outer).getDeclaredClasses())
            .anyMatch(c -> c.getSimpleName().equals(nested)),
        nested + " is not a nested class of " + outer + " on this JDK");
  }

  /**
   * The main window's root pane parsed the look and feel's key bindings on the EDT, looking up each
   * key code by reflection (Icebase #2aac34fbc637, frostwire/frostwire#1482).
   */
  @Test
  void theWarmUpBuildsTheLookAndFeelsKeyBindingMaps() throws Exception {
    UIDefaults defaults = new UIDefaults();
    defaults.put(
        "RootPane.ancestorInputMap",
        new UIDefaults.LazyInputMap(new Object[] {"ctrl C", "copy", "shift F10", "postPopup"}));
    defaults.put("Label.font", "not an input map");

    assertEquals(1, JdkWarmUp.resolveInputMaps(defaults));

    // The EDT builds its own map from the lazy value, now without reflecting.
    InputMap onEdt = assertInstanceOf(InputMap.class, defaults.get("RootPane.ancestorInputMap"));
    assertEquals("copy", onEdt.get(KeyStroke.getKeyStroke("ctrl C")));
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(
        source.contains("resolveInputMaps(UIManager.getLookAndFeelDefaults());"),
        "the startup warm-up calls it");
  }

  /**
   * While UIDefaults.get builds a lazy value it stores a PENDING marker under the key. Nimbus
   * copies the raw table into its per-component styles when the EDT styles its first component,
   * which it did while the warm-up built the key binding maps: the copy kept the marker, and the
   * EDT waited forever for it building the Library's split pane and table header and the setup
   * wizard's text area (Icebase #ff7daaf00779, #c11d7cbc82ac, #275c959430a5). The table must hold
   * the lazy value the whole time the warm-up builds from it.
   */
  @Test
  void buildingTheKeyBindingMapsNeverLeavesAPendingMarkerForTheEdt() throws Exception {
    CountDownLatch building = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    UIDefaults.LazyInputMap lazy =
        new UIDefaults.LazyInputMap(new Object[] {"ctrl C", "copy"}) {
          @Override
          public Object createValue(UIDefaults table) {
            if (Thread.currentThread().getName().equals("warm-up")) {
              building.countDown();
              try {
                release.await(10, TimeUnit.SECONDS);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            }
            return super.createValue(table);
          }
        };
    UIDefaults defaults = new UIDefaults();
    defaults.put("SplitPane.ancestorInputMap", lazy);
    Thread warmUp = new Thread(() -> JdkWarmUp.resolveInputMaps(defaults), "warm-up");
    warmUp.setDaemon(true);
    warmUp.start();
    UIDefaults style = new UIDefaults();
    try {
      assertTrue(building.await(10, TimeUnit.SECONDS), "the warm-up didn't build the map");
      // What Nimbus's getDefaultsForPrefix copies: the raw value, while the warm-up builds.
      Object raw =
          defaults.entrySet().stream()
              .filter(e -> e.getKey().equals("SplitPane.ancestorInputMap"))
              .findFirst()
              .orElseThrow()
              .getValue();
      style.put("ancestorInputMap", raw);
      assertSame(lazy, raw, "the table held UIDefaults' PENDING marker during the build");
    } finally {
      release.countDown();
      warmUp.join(10_000);
    }
    AtomicReference<Object> read = new AtomicReference<>();
    Thread edt =
        new Thread(() -> read.set(style.get("ancestorInputMap")), "style lookup on the EDT");
    edt.setDaemon(true);
    edt.start();
    edt.join(5_000);
    assertFalse(edt.isAlive(), "the style's lookup waits for a value no thread will store");
    assertInstanceOf(InputMap.class, read.get());
  }

  /**
   * The first right-click menu loaded the look and feel's lazy popup action map on the EDT when it
   * showed, through a reflective call whose accessor the JDK built there (Icebase #cc3d418ff162).
   * Loading it sets the look and feel's audio actions as its parent, so an unloaded map has none.
   */
  @Test
  void thePopupMenuActionMapIsLoadedByTheWarmUp() throws Exception {
    JdkWarmUp.warmUpPopupMenus();

    ActionMap popupActions =
        assertInstanceOf(
            ActionMap.class,
            UIManager.getLookAndFeelDefaults().get("PopupMenu.actionMap"),
            "no popup menu action map was installed");
    assertNotNull(popupActions.getParent(), "the popup menu action map was not loaded");
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(source.contains("warmUpPopupMenus();"), "the startup warm-up calls it");
  }

  /**
   * FrostWire's theme registers a popup menu UI that refuses to be created off the EDT, and the
   * warm-up runs on its own thread: the menu got no UI, so the action map was never installed and
   * every start printed a UiThreadingViolationException.
   */
  @Test
  void thePopupMenuWarmUpWorksOffTheEdtWithFrostWiresTheme() throws Exception {
    UIDefaults lookAndFeel = UIManager.getLookAndFeelDefaults();
    Object previousMap = lookAndFeel.remove("PopupMenu.actionMap");
    UIManager.put("PopupMenuUI", "com.frostwire.gui.theme.SkinPopupMenuUI");
    try {
      assertFalse(SwingUtilities.isEventDispatchThread());
      JdkWarmUp.warmUpPopupMenus();

      ActionMap popupActions =
          assertInstanceOf(
              ActionMap.class,
              lookAndFeel.get("PopupMenu.actionMap"),
              "no popup menu action map was installed");
      assertNotNull(popupActions.getParent(), "the popup menu action map was not loaded");
    } finally {
      UIManager.put("PopupMenuUI", null);
      if (previousMap != null) {
        lookAndFeel.put("PopupMenu.actionMap", previousMap);
      }
    }
  }

  /**
   * Building the warm-up's popup menu adds {@code PopupMenu.actionMap} (and two look and feel class
   * keys) to the UI tables. The first Nimbus style the EDT validates, the splash's first panel,
   * copies those tables once, and a key added meanwhile made the copy throw
   * ConcurrentModificationException: Nimbus's defaults were left half built, so every later
   * component failed too, FatalBugManager's dialog with a NullPointerException (Icebase
   * #721dc3021809, #90e72cf67632, Mac OS X 15.8, uptime 3 s). The popup menu step therefore runs
   * after the splash is showing.
   */
  @Test
  void thePopupMenuWarmUpRunsAfterTheSplashIsShowing() throws Exception {
    String source = warmUpSource();

    int popupMenus = source.indexOf("warmUpPopupMenus();");
    int splashWait = source.indexOf("awaitSplashShown(SPLASH_SHOWN");

    assertTrue(splashWait >= 0 && popupMenus >= 0, "warmUp() lost a step");
    assertTrue(
        popupMenus > splashWait, "it builds a JPopupMenu while the EDT may be building the splash");
  }

  /**
   * The Swing splash shows its image in an ImageIcon, whose static initializer ran on the EDT while
   * the splash was built (Icebase #e45e1beac54a, frostwire/frostwire#1323).
   */
  @Test
  void theSplashImageIconIsInitializedBeforeTheSplash() {
    assertTrue(JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains("javax.swing.ImageIcon"));
    // Packing the splash gives its first lightweight component a peer (Icebase #16351ea60cdb).
    assertTrue(
        JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains("sun.awt.LightweightPeerHolder"),
        "the lightweight peer holder is not initialized before the splash");
    for (String className : JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE) {
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
    assertDoesNotThrow(JdkWarmUp::initializeSplashClasses);
  }

  /**
   * The splash schedules its OS icon preload on BackgroundExecutorService, whose static initializer
   * starts a worker thread; the EDT first touching it made Thread.start wait (Icebase
   * #f9e369be3727). The splash pre-step initializes it on the startup thread instead.
   */
  @Test
  void theSplashsBackgroundQueueIsInitializedBeforeTheSplash() throws IOException {
    assertTrue(
        JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains(
            "com.limegroup.gnutella.gui.util.BackgroundExecutorService"),
        "the background queue's worker thread would be started on the EDT by the splash");
    // The reason for the entry still holds: the splash schedules on that queue.
    String splash =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/SplashWindow.java"),
            StandardCharsets.UTF_8);
    assertTrue(
        splash.contains("BackgroundExecutorService.schedule("),
        "SplashWindow no longer uses BackgroundExecutorService: drop the warm-up entry");
  }

  /** Icebase #ef148312442a: Lite reads the installed font list once, off the EDT. */
  @Test
  public void liteSweepReadsTheInstalledFontList() throws IOException {
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    String lite = source.substring(source.indexOf("privatestaticvoidsweepFallbackFontsLite(){"));
    lite = lite.substring(0, lite.indexOf("staticvoidreadInstalledFontList"));
    assertTrue(lite.contains("readInstalledFontList();"), "Lite doesn't read the font list");
    int priority = Thread.currentThread().getPriority();
    assertDoesNotThrow(JdkWarmUp::readInstalledFontList);
    assertEquals(priority, Thread.currentThread().getPriority(), "the priority was not restored");
  }

  /**
   * After the installed font list is read, the JDK has registered every font file: a later
   * Font.canDisplay does not read them on the EDT (Icebase #8e12d60730cc).
   */
  @Test
  void readingTheInstalledFontListRegistersEveryFontFile() throws Exception {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "--add-opens",
                "java.desktop/sun.font=ALL-UNNAMED",
                "-cp",
                System.getProperty("java.class.path"),
                FontFilesProbe.class.getName())
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(120, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    assertTrue(log.contains("registered=true"), log);
  }

  /** Runs in a fresh JVM: reads the font list the way the Lite warm-up does. */
  static final class FontFilesProbe {
    public static void main(String[] args) throws Exception {
      Object manager =
          Class.forName("sun.font.FontManagerFactory").getMethod("getInstance").invoke(null);
      Field registered = null;
      for (Class<?> c = manager.getClass();
          c != null && registered == null;
          c = c.getSuperclass()) {
        try {
          registered = c.getDeclaredField("loadedAllFontFiles");
        } catch (NoSuchFieldException ignored) {
        }
      }
      registered.setAccessible(true);
      JdkWarmUp.readInstalledFontList();
      System.out.println("registered=" + registered.getBoolean(manager));
    }
  }

  /** Icebase #163e75738185, #fff67e91c0fb, #ac1856c09d92: the AA shape pipeline's first use. */
  @Test
  public void startupInitializesTheAntiAliasedShapePipeline() {
    for (String name :
        List.of(
            "sun.java2d.pipe.PixelToParallelogramConverter",
            "sun.java2d.pipe.AAShapePipe",
            "sun.java2d.pipe.AlphaPaintPipe",
            "sun.java2d.loops.MaskBlit")) {
      assertTrue(
          JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE.contains(name), name + " is not warmed up");
    }
    assertDoesNotThrow(
        () -> JdkWarmUp.initializeOptionalClasses(JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE));
  }

  /** Icebase #692d1188f8b1: QuestionsHandler read its properties file on the EDT. */
  @Test
  public void mainWindowWarmUpInitializesTheSettingsGroupsThatReadFiles() throws IOException {
    for (String group :
        List.of("LimeProps", "InstallSettings", "QuestionsHandler", "TablesHandlerSettings")) {
      assertTrue(
          JdkWarmUp.SETTINGS_GROUPS_TO_INITIALIZE.contains(
              "com.limegroup.gnutella.settings." + group),
          group + " is not initialized off the EDT");
    }
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(
        source.contains("warmUpToolTipManager();initializeClasses(SETTINGS_GROUPS_TO_INITIALIZE);"),
        "the main-window warm-up skips the settings groups");
    // Every class that builds a settings file in its static initializer is listed.
    try (var files = Files.walk(Path.of("src/main/java/com/limegroup/gnutella/settings"))) {
      for (Path file :
          (Iterable<Path>) files.filter(f -> f.toString().endsWith(".java"))::iterator) {
        String text = Files.readString(file);
        if (text.contains("extends LimeWireSettings")) {
          String name = file.getFileName().toString().replace(".java", "");
          assertTrue(
              JdkWarmUp.SETTINGS_GROUPS_TO_INITIALIZE.contains(
                  "com.limegroup.gnutella.settings." + name),
              name + " reads a file in its static initializer and is not warmed up");
        }
      }
    }
  }

  /**
   * Icebase #362158dad9ae: SearchSettings' static initializer ran File.isDirectory/mkdirs on the
   * EDT (ApplicationHeader's schema listener). It is initialized off the EDT, by the startup thread
   * before the main window is built.
   */
  @Test
  public void searchSettingsAreInitializedByTheStartupThreadBeforeTheMainWindow()
      throws IOException {
    assertTrue(
        JdkWarmUp.SETTINGS_GROUPS_TO_INITIALIZE.contains(
            "com.limegroup.gnutella.settings.SearchSettings"));
    // SearchResultDisplayer needs the overlay settings before it can build its first tab.
    assertTrue(
        JdkWarmUp.SETTINGS_GROUPS_TO_INITIALIZE.contains(
            "com.limegroup.gnutella.settings.UpdateManagerSettings"));
    String init =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java"))
            .replaceAll("\\s+", "");
    int early = init.indexOf("privatevoidinitializeEarlyUI(){");
    int call = init.indexOf("JdkWarmUp.initializeSettingsGroups();");
    assertTrue(
        early > 0 && call > early, "initializeEarlyUI does not initialize the settings groups");
    int nextMethod = init.indexOf("privatevoidstartSetupManager(", early);
    assertTrue(call < nextMethod, "the settings groups are initialized outside initializeEarlyUI");
    // initializeEarlyUI runs before the main window's UI is loaded.
    assertTrue(
        init.indexOf("initializeEarlyUI();") < init.indexOf("loadUI();"),
        "the early UI step does not run before the main window is built");
  }

  /** Icebase #4c2a010a8600: the shared ToolTipManager was first built on the EDT by a menu. */
  @Test
  public void mainWindowWarmUpBuildsTheSharedToolTipManager() throws IOException {
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    String step =
        source.substring(source.indexOf("initializeClasses(MAIN_WINDOW_CLASSES_TO_INITIALIZE);"));
    step = step.substring(0, step.indexOf("rasterizeGlyphs"));
    assertTrue(step.contains("warmUpToolTipManager();"), "the main-window step skips the tooltips");
    assertDoesNotThrow(JdkWarmUp::warmUpToolTipManager);
    assertNotNull(javax.swing.ToolTipManager.sharedInstance());
  }

  /**
   * Icebase #33dcf3f555cc: with FlatLaf installed on Windows the splash's root pane asked
   * FlatNativeWindowBorder whether native borders are supported, which extracted and loaded
   * FlatLaf's DLL on the EDT. The splash pre-step does that off the EDT.
   */
  @Test
  public void splashPreStepLoadsFlatLafNativeWindowBorderOffTheEdt() throws IOException {
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    String splash = source.substring(source.indexOf("publicstaticvoidinitializeSplashClasses(){"));
    splash = splash.substring(0, splash.indexOf("staticvoidwarmFlatLafNativeWindowBorder"));
    assertTrue(
        splash.contains("warmFlatLafNativeWindowBorder(UIManager.getLookAndFeel())"),
        "the splash pre-step doesn't warm FlatLaf's native window border");
    assertTrue(
        source.contains("FlatNativeWindowBorder.isSupported();"),
        "the warm-up doesn't ask FlatNativeWindowBorder");
    assertDoesNotThrow(() -> JdkWarmUp.warmFlatLafNativeWindowBorder(null));
    assertDoesNotThrow(
        () ->
            JdkWarmUp.warmFlatLafNativeWindowBorder(new javax.swing.plaf.metal.MetalLookAndFeel()));
    assertDoesNotThrow(
        () -> JdkWarmUp.warmFlatLafNativeWindowBorder(new com.formdev.flatlaf.FlatLightLaf()));
  }

  /**
   * The splash is FrostWire's first native window, and creating its screen surface registered
   * Java2D's rendering loops (GraphicsPrimitiveMgr) and, on Windows, the GDI blit loops
   * (GDIWindowSurfaceData) on the EDT (Icebase #709822685cbb, frostwire/frostwire#1323).
   */
  @Test
  void theFirstWindowsRenderingLoopsAreInitializedBeforeTheSplash() {
    List<String> classes = JdkWarmUp.splashClassesToInitialize(false);
    assertTrue(classes.contains("sun.java2d.loops.GraphicsPrimitiveMgr"), classes.toString());
    assertTrue(
        classes.indexOf("javax.swing.ImageIcon")
            < classes.indexOf("sun.java2d.loops.GraphicsPrimitiveMgr"),
        "ImageIcon's Toolkit loads the native library the loops need: " + classes);
    assertDoesNotThrow(() -> Class.forName("sun.java2d.loops.GraphicsPrimitiveMgr"));

    List<String> windows = JdkWarmUp.splashClassesToInitialize(true);
    assertTrue(windows.contains("sun.java2d.windows.GDIWindowSurfaceData"), windows.toString());
    assertEquals(classes, windows.subList(0, classes.size()));
    assertFalse(classes.contains("sun.java2d.windows.GDIWindowSurfaceData"));
  }

  /** First-use Swing/JDK class init folded into frostwire/frostwire#1563 (many Icebase ids). */
  @Test
  void theFirstUseSwingAndJdkClassesAreInitializedAfterTheSplash() {
    for (String className :
        List.of(
            "javax.swing.plaf.basic.BasicTableHeaderUI",
            "javax.swing.plaf.basic.BasicSliderUI",
            "javax.swing.plaf.synth.SynthSliderUI",
            "javax.swing.plaf.synth.SynthCheckBoxUI",
            "javax.swing.ClientPropertyKey",
            "javax.swing.JMenuBar",
            "javax.swing.JMenu",
            "javax.swing.JPopupMenu",
            "javax.swing.JMenuItem",
            "javax.swing.JCheckBoxMenuItem",
            "javax.swing.plaf.basic.BasicPopupMenuUI",
            "javax.swing.ToolTipManager",
            "java.util.concurrent.DelayQueue",
            "javax.swing.JSlider",
            "java.awt.MultipleGradientPaint",
            "java.awt.LinearGradientPaint",
            "java.awt.geom.Area",
            "com.frostwire.search.PerformersHelper")) {
      assertTrue(
          JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized by the startup thread");
    }
  }

  @Test
  void searchRankingPatternsAreInitializedAfterTheSplash() throws ClassNotFoundException {
    Class<?> patterns = Class.forName("com.frostwire.util.StringUtils$HtmlPatterns");
    assertTrue(JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE.contains(patterns.getName()));
  }

  @Test
  void theSplashProgressBarClassesAreInitializedBeforeTheSplash() {
    for (String className :
        List.of(
            "javax.swing.JProgressBar",
            "javax.swing.plaf.basic.BasicProgressBarUI",
            "javax.swing.plaf.synth.SynthProgressBarUI",
            "javax.swing.DefaultBoundedRangeModel",
            "javax.swing.Box")) {
      assertTrue(
          JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE.contains(className),
          className + " is not initialized before the splash");
    }
  }

  @Test
  void theSearchTabsSlideshowAndTheGuiPackageAreLoadedWithTheAppClasses() {
    for (String pkg :
        List.of(
            "com.frostwire.gui",
            "com.frostwire.gui.components.slides",
            "com.frostwire.gui.filters")) {
      assertTrue(JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(pkg), pkg + " is not preloaded");
    }
  }

  /**
   * SearchTableColumns names DisplayKarma as a class literal when the first Search tab is built, so
   * its package must be preloaded (Icebase #e7c5d0da4e70).
   */
  @Test
  void theKarmaColumnValueClassIsInAPreloadedPackage() throws Exception {
    Class<?> c =
        Class.forName(
            "com.frostwire.search.relay.DisplayKarma", false, getClass().getClassLoader());
    assertTrue(JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(c.getPackageName()));
  }

  /**
   * Building a Swing component reflects over its methods (Component.isCoalesceEventsOverriden) and
   * loads every type they name, so the FrostWire types in the method signatures of every component
   * in a preloaded package must be in a preloaded package too (Icebase #3f32f957188e:
   * BTDownloadItem and TransferItem, named by the Transfers tab's renderers, were read from the jar
   * on the EDT). The jlibtorrent classes live in their own jar, which the preload does not scan.
   */
  @Test
  void typesInEveryPreloadedComponentsMethodSignaturesAreInPreloadedPackages() throws Exception {
    java.nio.file.Path root =
        java.nio.file.Path.of(
            JdkWarmUp.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    java.util.Set<String> missing = new java.util.TreeSet<>();
    try (var walk = java.nio.file.Files.walk(root)) {
      for (java.nio.file.Path p :
          (Iterable<java.nio.file.Path>)
              walk.filter(x -> x.toString().endsWith(".class"))::iterator) {
        String n = root.relativize(p).toString().replace('/', '.').replaceAll("\\.class$", "");
        if (!JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(
            n.substring(0, Math.max(0, n.lastIndexOf('.'))))) {
          continue;
        }
        Class<?> c;
        try {
          c = Class.forName(n, false, getClass().getClassLoader());
        } catch (Throwable e) {
          continue;
        }
        if (!java.awt.Component.class.isAssignableFrom(c)) {
          continue;
        }
        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
          java.util.List<Class<?>> types =
              new java.util.ArrayList<>(java.util.List.of(m.getParameterTypes()));
          types.add(m.getReturnType());
          for (Class<?> t : types) {
            while (t.isArray()) {
              t = t.getComponentType();
            }
            String pkg = t.getPackageName();
            if ((pkg.startsWith("com.frostwire") || pkg.startsWith("com.limegroup"))
                && !pkg.startsWith("com.frostwire.jlibtorrent")
                && !JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(pkg)) {
              missing.add(pkg + " (named by " + c.getName() + "." + m.getName() + ")");
            }
          }
        }
      }
    }
    assertTrue(missing.isEmpty(), "not preloaded: " + missing);
  }

  /**
   * SearchSettings' static initializer names MediaType, and the header initializes SearchSettings
   * on the EDT, so both packages must be preloaded (Icebase #d1a34438fab9).
   */
  @Test
  void searchSettingsAndMediaTypeAreInPreloadedPackages() throws Exception {
    for (String name :
        new String[] {
          "com.limegroup.gnutella.MediaType", "com.limegroup.gnutella.settings.SearchSettings"
        }) {
      Class<?> c = Class.forName(name, false, getClass().getClassLoader());
      assertTrue(JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(c.getPackageName()), name);
    }
  }

  /**
   * SearchEngines' constructor names each web engine (YTSearchPattern...) and the first results are
   * ranked with PerformersHelper; none of their packages was listed, so a slow disk made the EDT
   * read them from the jar (Icebase #c8c6c219d279, #438732e6a1f0, #6034b4c025f0).
   */
  @Test
  void theSearchEnginesAndTheirPerformerBaseAreInAPreloadedPackage() throws Exception {
    for (String className :
        List.of(
            "com.frostwire.search.PerformersHelper",
            "com.frostwire.search.yt.YTSearchPattern",
            "com.frostwire.search.soundcloud.SoundcloudSearchPattern",
            "com.frostwire.search.internetarchive.InternetArchiveSearchPattern",
            "com.frostwire.search.torrentscsv.TorrentsCSVSearchPattern")) {
      Class<?> c = Class.forName(className, false, getClass().getClassLoader());
      assertTrue(
          JdkWarmUp.APP_PACKAGES_TO_LOAD.contains(c.getPackageName()),
          className + " is not preloaded");
    }
  }

  @Test
  void theAppClassesTheEdtLoadedOnFirstUseAreInAPreloadedPackage() throws Exception {
    List<String> packages = new ArrayList<>(JdkWarmUp.APP_PACKAGES_TO_LOAD);
    packages.addAll(JdkWarmUp.SPLASH_PACKAGES_TO_LOAD);
    for (String className :
        List.of(
            "com.limegroup.gnutella.gui.search.SearchMediator",
            "com.limegroup.gnutella.gui.search.SearchResultDisplayer",
            "com.limegroup.gnutella.gui.search.SearchResultDataLine",
            "com.limegroup.gnutella.gui.ResourceManager",
            "org.limewire.collection.FixedsizeForgetfulHashMap",
            "com.frostwire.gui.theme.DisabledIcons",
            "com.frostwire.gui.components.slides.MultimediaSlideshowPanel",
            "com.frostwire.gui.library.LibraryExplorer",
            "com.frostwire.gui.updates.UpdateManager",
            "com.frostwire.gui.searchfield.SearchField",
            "com.frostwire.gui.searchfield.MatchHighlightingCellRenderer",
            "com.limegroup.gnutella.gui.StatusLine")) {
      Class<?> c = Class.forName(className, false, getClass().getClassLoader());
      assertTrue(packages.contains(c.getPackageName()), className + " is not preloaded");
    }
  }

  @Test
  void everyListedFirstUseClassExistsOrIsOptional() {
    for (String className : JdkWarmUp.SPLASH_CLASSES_TO_INITIALIZE) {
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
    // Optional JDK-internal classes are skipped safely, present or not, and never throw.
    assertDoesNotThrow(
        () ->
            JdkWarmUp.initializeOptionalClasses(
                List.of("no.such.Clazz", "sun.java2d.marlin.RendererContext")));
    assertDoesNotThrow(
        () -> JdkWarmUp.initializeOptionalClasses(JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE));
    assertTrue(
        JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE.contains("sun.java2d.marlin.RendererContext"));
  }

  @Test
  void splashPreloadsTheClassesFirstUsedInsideRootPaneAndBoxLayout() {
    for (String name :
        List.of(
            "javax.swing.LayoutComparator",
            "javax.swing.plaf.basic.LazyActionMap",
            "javax.swing.SizeRequirements")) {
      assertTrue(JdkWarmUp.splashClassesToInitialize(true).contains(name), name);
    }
  }

  @Test
  void mainWindowHelpersAreReadyBeforeTheEdtBuildsTheMainWindow(@TempDir Path dir)
      throws Exception {
    String source =
        Files.readString(Path.of("src/main/java/com/limegroup/gnutella/gui/Initializer.java"))
            .replaceAll("\\s+", "");
    int load = source.indexOf("privatevoidloadUI(){");
    int helpers = source.indexOf("JdkWarmUp.initializeMainWindowHelpers();", load);
    int build = source.indexOf("GUIMediator.safeInvokeAndWait(GUIMediator::instance);", load);
    assertTrue(load >= 0 && helpers > load && helpers < build);
    List<String> log = initializationLog(dir, WindowProbe.class);
    assertInitializedOnStartupThread(
        log,
        List.of(
            "javax/swing/LayoutComparator",
            "javax/swing/plaf/basic/LazyActionMap",
            "javax/swing/SizeRequirements",
            "com/limegroup/gnutella/gui/ApplicationHeader$SchemaListener",
            "javax/swing/JToggleButton$ToggleButtonModel",
            "javax/swing/plaf/synth/SynthComboBoxUI$SynthComboBoxRenderer",
            "sun/swing/MenuItemLayoutHelper",
            "javax/swing/plaf/basic/BasicPopupMenuUI$MenuKeyboardHelper$1",
            "javax/swing/plaf/basic/BasicGraphicsUtils"));
    // Loading the Java class alone leaves the first tab focus outline to link the native loop.
    assertEquals(
        initializingThread(log, "com/frostwire/util/JdkWarmUp"),
        loggingThread(log, "sun.java2d.loops.DrawRect.DrawRect"),
        "The first header paint should not have to link the native DrawRect method");
  }

  static final class WindowProbe {
    public static void main(String[] args) {
      // Run only the synchronous steps. Background warm-up may not reach these classes in time.
      JdkWarmUp.initializeSplashClasses();
      JdkWarmUp.initializeMainWindowHelpers();
    }
  }

  @Test
  void startupPreparesFirstPaintAndSetupControlsBeforeBackgroundWork(@TempDir Path dir)
      throws Exception {
    assertInitializedOnStartupThread(
        initializationLog(dir, StartupProbe.class),
        List.of(
            "sun/java2d/marlin/MarlinCache",
            "sun/java2d/marlin/TransformingPathConsumer2D$PathTracer",
            "sun/java2d/marlin/CollinearSimplifier",
            "javax/swing/plaf/nimbus/NimbusStyle$Values",
            "javax/swing/JRootPane$RootLayout",
            "javax/swing/FocusManager",
            "javax/swing/JScrollBar$ModelListener",
            "javax/swing/plaf/basic/BasicScrollBarUI$Handler"));
  }

  private static void assertInitializedOnStartupThread(
      List<String> lines, List<String> classNames) {
    String startup = initializingThread(lines, "com/frostwire/util/JdkWarmUp");
    assertAll(
        classNames.stream()
            .map(name -> () -> assertEquals(startup, initializingThread(lines, name), name)));
  }

  private static List<String> initializationLog(Path dir, Class<?> probeClass) throws Exception {
    // Another test may already have painted. Observe actual class initialization in a cold JVM.
    Path output = dir.resolve("startup.txt");
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "-Xlog:class+init=info,jni+resolve=debug:stdout:tid",
                "-cp",
                System.getProperty("java.class.path"),
                probeClass.getName())
            .redirectErrorStream(true)
            .redirectOutput(output.toFile())
            .start();
    try {
      assertTrue(probe.waitFor(30, TimeUnit.SECONDS));
      assertEquals(0, probe.exitValue());
      return Files.readAllLines(output);
    } finally {
      probe.destroyForcibly();
    }
  }

  private static String initializingThread(List<String> lines, String name) {
    return loggingThread(lines, "Initializing '" + name + "'");
  }

  private static String loggingThread(List<String> lines, String marker) {
    String line =
        lines.stream()
            .filter(s -> s.contains(marker))
            .findFirst()
            .orElseThrow(() -> new AssertionError("Missing JVM log entry for " + marker));
    // Unified logging pads the thread ID when a wider ID appears during startup.
    return line.substring(1, line.indexOf(']')).trim();
  }

  public static final class StartupProbe {
    public static void main(String[] args) {
      JdkWarmUp.startInBackground(() -> "test", elapsed -> {}, false);
      System.exit(0);
    }
  }

  @Test
  void theOptionalJdkClassesAreInitializedRightAfterTheMainWindowClasses() throws Exception {
    String source = methodSource("private static void warmUp(").replaceAll("\\s+", "");
    assertTrue(
        source.contains(
            "initializeClasses(MAIN_WINDOW_CLASSES_TO_INITIALIZE);"
                + "initializeOptionalClasses(OPTIONAL_JDK_CLASSES_TO_INITIALIZE);"));
  }

  @Test
  void everyClassToInitializeExistsAndLoads() {
    for (String className : JdkWarmUp.CLASSES_TO_INITIALIZE) {
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
    for (String className : JdkWarmUp.MAIN_WINDOW_CLASSES_TO_INITIALIZE) {
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  /**
   * The first right-click on the Windows tray icon created the AWT popup menu's peer, whose static
   * initializers (WPopupMenuPeer, WMenuPeer, WMenuItemPeer) looked up AWT's localization bundle on
   * the EDT (Icebase #4be674f95823, frostwire/frostwire#1469).
   */
  @Test
  void theWindowsTrayMenuPeerIsInitializedOnlyOnWindows() {
    assertTrue(
        JdkWarmUp.classesToInitialize(true).contains("sun.awt.windows.WPopupMenuPeer"),
        "the tray menu's peer is not warmed up on Windows");
    assertTrue(JdkWarmUp.classesToInitialize(true).containsAll(JdkWarmUp.CLASSES_TO_INITIALIZE));
    assertEquals(JdkWarmUp.CLASSES_TO_INITIALIZE, JdkWarmUp.classesToInitialize(false));
  }

  @Test
  void everyWindowsClassToInitializeExistsAndLoadsOnWindows() {
    assumeTrue(OSUtils.isWindows(), "sun.awt.windows exists only in Windows JDKs");
    for (String className : JdkWarmUp.classesToInitialize(true)) {
      assertDoesNotThrow(() -> Class.forName(className), className);
    }
  }

  @Test
  void uiDelegateClassNamesTakesSkinClassesAndDerivesSynthDelegates() {
    Map<Object, Object> defaults = new LinkedHashMap<>();
    // The delegate whose first load stalled the EDT building the File menu (GitHub #1311).
    defaults.put("PopupMenuSeparatorUI", "com.frostwire.gui.theme.SkinPopupMenuSeparatorUI");
    defaults.put("ButtonUI", "javax.swing.plaf.synth.SynthLookAndFeel");
    defaults.put("Button.font", new Font(Font.DIALOG, Font.PLAIN, 12));
    defaults.put("Button.textForegroundUI", Color.BLACK);
    defaults.put("Button.contentMargins", "not a delegate");

    assertEquals(
        Set.of(
            "com.frostwire.gui.theme.SkinPopupMenuSeparatorUI",
            "javax.swing.plaf.synth.SynthButtonUI"),
        JdkWarmUp.uiDelegateClassNames(defaults));
  }

  @Test
  void nimbusDelegatesResolveToLoadableSynthClasses() {
    Set<String> classNames = JdkWarmUp.uiDelegateClassNames(new NimbusLookAndFeel().getDefaults());

    assertTrue(classNames.contains("javax.swing.plaf.synth.SynthButtonUI"), classNames::toString);
    assertTrue(classNames.contains("javax.swing.plaf.synth.SynthTableUI"), classNames::toString);
    long loadable = classNames.stream().filter(JdkWarmUpTest::isLoadable).count();
    // A handful of keys map to differently named delegates (e.g. separators); the rest must load.
    assertTrue(loadable >= classNames.size() - 5, loadable + " of " + classNames);
  }

  @Test
  void loadWithoutInitializingLoadsButSkipsStaticInitializersAndMissingClasses() {
    String fixture = UninitializedFixture.class.getName();
    List<String> requested = new ArrayList<>();
    ClassLoader recording =
        new ClassLoader(JdkWarmUpTest.class.getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            requested.add(name);
            return super.loadClass(name, resolve);
          }
        };

    assertDoesNotThrow(
        () -> JdkWarmUp.loadWithoutInitializing(List.of("no.such.DelegateUI", fixture), recording));

    assertEquals(List.of("no.such.DelegateUI", fixture), requested.subList(0, 2));
    // Static initializers may touch Swing state, so they must keep running on the EDT.
    assertFalse(FIXTURE_INITIALIZED.get());
  }

  /**
   * The JVM checks a class's code on its first use, and that check loads classes the code names.
   * The first disabled button of the Nimbus look read FlatLaf's gray filter from the jar on the EDT
   * for five seconds, after the warm-up had finished (Icebase #def3d758ee0a, #298b89905d0f).
   */
  @Test
  void preloadingAClassAlsoLoadsWhatTheCheckOfItsCodeNeeds() {
    String preloaded = "com.frostwire.gui.theme.DisabledIcons";
    Set<String> requested = new HashSet<>();
    ClassLoader ownCopy =
        new ClassLoader(JdkWarmUpTest.class.getClassLoader()) {
          @Override
          protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            requested.add(name);
            return name.equals(preloaded) ? findClass(name) : super.loadClass(name, resolve);
          }

          @Override
          protected Class<?> findClass(String name) throws ClassNotFoundException {
            String file = name.replace('.', '/') + ".class";
            try (InputStream in = getParent().getResourceAsStream(file)) {
              byte[] code = in.readAllBytes();
              return defineClass(name, code, 0, code.length);
            } catch (IOException e) {
              throw new ClassNotFoundException(name, e);
            }
          }
        };

    JdkWarmUp.loadWithoutInitializing(List.of(preloaded), ownCopy);

    assertTrue(requested.contains("com.formdev.flatlaf.util.GrayFilter"), requested.toString());
  }

  @Test
  void everyAppPackageToLoadHasClasses() throws Exception {
    Path build = JdkWarmUp.codeSourceOf(JdkWarmUp.class);
    assertNotNull(build);
    for (String pkg : JdkWarmUp.APP_PACKAGES_TO_LOAD) {
      // A renamed or moved package would otherwise silently drop out of the warm-up.
      assertFalse(JdkWarmUp.classNamesIn(build, List.of(pkg)).isEmpty(), pkg);
    }
  }

  /**
   * The app preload loads only classes directly in each listed package. A component's constructor
   * reflects over its methods, so a class it names in a signature from an unlisted subpackage was
   * read from the jar on the EDT: the Library's cover art panel and TagsReader (Icebase
   * #56dff5196bea, frostwire/frostwire#1489). The subpackages the preloaded screens use are listed
   * too, and the search field's dictionary classes from org.limewire.collection (#1492).
   */
  @Test
  void theAppPreloadCoversTheSubpackagesThePreloadedScreensUse() throws Exception {
    List<String> classNames =
        JdkWarmUp.classNamesIn(
            JdkWarmUp.codeSourceOf(JdkWarmUp.class), JdkWarmUp.APP_PACKAGES_TO_LOAD);
    for (String className :
        List.of(
            "com.frostwire.gui.library.tags.TagsReader",
            "com.limegroup.gnutella.gui.trees.FilteredTreeModel",
            "com.limegroup.gnutella.gui.options.panes.ipfilter.IPRange",
            "com.limegroup.gnutella.gui.icebridge.PeerCatalogWindow",
            "com.limegroup.gnutella.gui.util.BackgroundQueuedExecutorService",
            // The search field's dictionary (frostwire/frostwire#1492).
            "org.limewire.collection.StringTrieSet",
            "org.limewire.collection.StringTrie",
            "org.limewire.collection.TrieNode")) {
      assertTrue(classNames.contains(className), className + " is not preloaded");
    }
  }

  @Test
  void everySplashPackageToLoadHasClasses() throws Exception {
    Path build = JdkWarmUp.codeSourceOf(JdkWarmUp.class);
    assertNotNull(build);
    for (String pkg : JdkWarmUp.SPLASH_PACKAGES_TO_LOAD) {
      assertFalse(JdkWarmUp.classNamesIn(build, List.of(pkg)).isEmpty(), pkg);
    }
  }

  /**
   * The splash window's progress bar paints with the skin's SkinProgressBarPainter, whose first
   * paint loaded ShapeGenerator from the jar on the EDT (Icebase #75b997df1b51, GitHub #1341).
   */
  @Test
  void splashClassWarmUpCoversTheSkinPainterClassesAndRunsBeforeTheSplashWait() throws Exception {
    List<String> classNames =
        JdkWarmUp.classNamesIn(
            JdkWarmUp.codeSourceOf(JdkWarmUp.class), JdkWarmUp.SPLASH_PACKAGES_TO_LOAD);
    for (String className :
        List.of(
            "com.frostwire.gui.theme.SkinProgressBarPainter",
            "com.frostwire.gui.theme.ShapeGenerator",
            "com.frostwire.gui.theme.ShapeGenerator$CornerStyle")) {
      assertTrue(classNames.contains(className), className);
      assertTrue(isLoadable(className), className);
    }

    String source = warmUpSource();
    int splashClasses = source.indexOf("SPLASH_PACKAGES_TO_LOAD");
    assertTrue(splashClasses >= 0, "splash classes not loaded by warmUp");
    assertTrue(
        splashClasses < source.indexOf("awaitSplashShown(SPLASH_SHOWN"),
        "splash classes wait for the splash they are needed by");
  }

  @Test
  void appClassWarmUpCoversTheClassesTheEdtLoadedInIcebaseReports() throws Exception {
    List<String> classNames =
        JdkWarmUp.classNamesIn(
            JdkWarmUp.codeSourceOf(JdkWarmUp.class), JdkWarmUp.APP_PACKAGES_TO_LOAD);

    for (String className :
        List.of(
            "net.miginfocom.swing.MigLayout", // MainFrame.<init> (#311ada154787)
            "net.miginfocom.layout.UnitValue",
            // MainFrame.buildTabs (#5a45d8b5bd73) and the rest of MainFrame.<init>.
            "com.frostwire.gui.tabs.SearchTab",
            "com.frostwire.gui.tabs.LibraryTab",
            "com.frostwire.gui.tabs.AbstractTab",
            "com.limegroup.gnutella.gui.MainFrame",
            "com.limegroup.gnutella.gui.ApplicationHeader",
            "com.limegroup.gnutella.gui.StatusLine",
            "com.frostwire.gui.searchfield.GoogleSearchField",
            // First-run setup wizard.
            "com.limegroup.gnutella.gui.init.SetupManager",
            "com.limegroup.gnutella.gui.menu.FileMenu", // MainFrame menus (#b5afbd896e23)
            "com.limegroup.gnutella.gui.menu.AbstractMenu", // (#067474346501)
            "com.limegroup.gnutella.gui.tables.LimeJTable", // (#e84c15a648fd)
            "com.limegroup.gnutella.gui.tables.AbstractTableMediator",
            "com.frostwire.gui.bittorrent.BTDownloadMediator", // (#3b22ab60fc43)
            "com.frostwire.gui.bittorrent.TransferActionsRenderer",
            "com.frostwire.search.engines.SearchEngines", // (#48a6b825e96e)
            "com.frostwire.search.engines.SearchEngine",
            "com.limegroup.gnutella.gui.search.DesktopSearchEngines",
            "com.limegroup.gnutella.gui.search.SearchOptionsPanel",
            "com.limegroup.gnutella.gui.search.SearchResultMediator", // (#bcd3f2f6fee1)
            "com.frostwire.gui.library.LibraryMediator", // (#9ea38cf3577b)
            "com.frostwire.gui.library.LibraryFilesTableMediator",
            // First Options open (#ea3f1006d1d3): the dialog's listeners and every pane item
            // class the options tree names.
            "com.limegroup.gnutella.gui.options.OptionsConstructor$1",
            "com.limegroup.gnutella.gui.options.OptionsTreeManager",
            "com.limegroup.gnutella.gui.options.panes.AbstractPaneItem",
            "com.limegroup.gnutella.gui.options.panes.TorrentSaveFolderPaneItem",
            "com.limegroup.gnutella.gui.options.panes.SharedTorrentsDatabasePaneItem",
            // First drag out of a table (#3315b9f6e6e7).
            "com.limegroup.gnutella.gui.dnd.FileTransferable",
            "com.limegroup.gnutella.gui.dnd.LimeTransferHandler")) {
      assertTrue(classNames.contains(className), className);
      assertTrue(isLoadable(className), className);
    }
  }

  @Test
  void classNamesInAJarFollowThePackageOrderAndSkipSubpackagesAndResources(@TempDir Path dir)
      throws Exception {
    Path jar = dir.resolve("app.jar");
    try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
      for (String entry :
          List.of(
              "a/",
              "a/A.class",
              "a/A$1.class",
              "a/sub/Deep.class",
              "a/icon.png",
              "a/package-info.class",
              "b/B.class",
              "Top.class",
              "module-info.class")) {
        out.putNextEntry(new JarEntry(entry));
        out.closeEntry();
      }
    }

    assertEquals(List.of("b.B", "a.A", "a.A$1"), JdkWarmUp.classNamesIn(jar, List.of("b", "a")));
  }

  @Test
  void classNamesInAClassDirectoryFollowThePackageOrderAndSkipSubpackages(@TempDir Path dir)
      throws Exception {
    for (String file : List.of("a/A.class", "a/A$Inner.class", "a/sub/Deep.class", "b/B.class")) {
      Files.createDirectories(dir.resolve(file).getParent());
      Files.createFile(dir.resolve(file));
    }

    assertEquals(
        List.of("b.B", "a.A", "a.A$Inner"), JdkWarmUp.classNamesIn(dir, List.of("b", "a", "c")));
  }

  @Test
  void rasterizeGlyphsWorksWithAndWithoutDesktopHints() {
    Font font = new Font(Font.DIALOG, Font.PLAIN, 12);
    Map<RenderingHints.Key, Object> lcd =
        Map.of(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);

    assertDoesNotThrow(() -> JdkWarmUp.rasterizeGlyphs(font, null));
    assertDoesNotThrow(() -> JdkWarmUp.rasterizeGlyphs(font.deriveFont(Font.BOLD), lcd));
  }

  @Test
  void formatWarmUpsWorkForAnyLocale() {
    for (Locale locale : List.of(Locale.getDefault(), Locale.ENGLISH, Locale.JAPAN, Locale.ROOT)) {
      assertDoesNotThrow(() -> JdkWarmUp.warmUpNumberFormat(locale), locale::toString);
      assertDoesNotThrow(
          () -> JdkWarmUp.warmUpDateFormatAndCollation(locale, locale), locale::toString);
    }
  }

  @Test
  void createPaintersBuildsOnlyThePrefixedLazyPaintersOnTheCallingThread() throws Exception {
    List<String> built = new ArrayList<>();
    List<Boolean> builtOnEdt = new ArrayList<>();
    UIDefaults defaults = new UIDefaults();
    for (String key :
        List.of(
            "ProgressBar[Enabled].foregroundPainter",
            "ProgressBar[Disabled].backgroundPainter",
            "Button[Enabled].backgroundPainter",
            "ProgressBar[Enabled].cycleTime")) {
      defaults.put(key, recordingLazyValue(key, built, builtOnEdt));
    }
    defaults.put("ProgressBar[Enabled+Finished].foregroundPainter", "not lazy");

    int[] created = new int[1];
    Thread warmUp =
        new Thread(
            () ->
                created[0] =
                    JdkWarmUp.createPainters(defaults, JdkWarmUp.SPLASH_PAINTER_KEY_PREFIX));
    warmUp.start();
    warmUp.join();

    assertEquals(2, created[0]);
    assertEquals(
        Set.of("ProgressBar[Enabled].foregroundPainter", "ProgressBar[Disabled].backgroundPainter"),
        Set.copyOf(built));
    assertEquals(List.of(false, false), builtOnEdt);
    // The table keeps its lazy values: the warm-up does not change what the EDT later resolves.
    assertTrue(
        Proxy.isProxyClass(
            defaults.entrySet().stream()
                .filter(e -> "ProgressBar[Enabled].foregroundPainter".equals(e.getKey()))
                .findFirst()
                .orElseThrow()
                .getValue()
                .getClass()));
  }

  /**
   * The first tooltip built Nimbus's ToolTip painters by reflection on the EDT (Icebase
   * #68ba98469e57, GitHub #1341).
   */
  @Test
  void warmUpCreatesNimbusToolTipPainters() throws Exception {
    assertTrue(
        JdkWarmUp.createPainters(
                new NimbusLookAndFeel().getDefaults(), JdkWarmUp.TOOLTIP_PAINTER_KEY_PREFIX)
            > 0);
    assertTrue(
        warmUpSource()
            .replaceAll("\\s+", "")
            .contains("createPainters(UIManager.getDefaults(),TOOLTIP_PAINTER_KEY_PREFIX)"),
        "not called by warmUp");
  }

  /**
   * Building the main window's menu bar loaded each menu item's Nimbus painter class by reflection
   * on the EDT (Icebase #c8a58fd2e059, frostwire/frostwire#1483).
   */
  @Test
  void warmUpCreatesTheMenusNimbusPainters() throws Exception {
    javax.swing.UIDefaults nimbus = new NimbusLookAndFeel().getDefaults();
    for (String prefix : JdkWarmUp.MENU_PAINTER_KEY_PREFIXES) {
      assertTrue(JdkWarmUp.createPainters(nimbus, prefix) > 0, prefix);
    }
    assertTrue(JdkWarmUp.MENU_PAINTER_KEY_PREFIXES.contains("RadioButtonMenuItem"));
    assertTrue(
        warmUpSource()
            .replaceAll("\\s+", "")
            .contains(
                "for(Stringprefix:MENU_PAINTER_KEY_PREFIXES){createPainters(UIManager.getDefaults(),prefix);}"),
        "not called by warmUp");
  }

  /**
   * Each component type loaded its Nimbus painter class by reflection on the EDT the first time it
   * was styled: after the menus, the Library's scroll pane (Icebase #a4b1ace3e68c,
   * frostwire/frostwire#1483). The warm-up creates every lazy painter, not only the families a
   * report named.
   */
  @Test
  void warmUpCreatesEveryLazyNimbusPainter() throws Exception {
    javax.swing.UIDefaults nimbus = new NimbusLookAndFeel().getDefaults();
    long lazyPainters =
        nimbus.entrySet().stream()
            .filter(
                e ->
                    e.getKey() instanceof String key
                        && key.endsWith("Painter")
                        && e.getValue() instanceof javax.swing.UIDefaults.LazyValue)
            .count();
    assertTrue(lazyPainters > 100, "Nimbus lists " + lazyPainters + " lazy painters");
    assertEquals(lazyPainters, JdkWarmUp.createPainters(nimbus, JdkWarmUp.ALL_PAINTER_KEYS));
    assertTrue(JdkWarmUp.createPainters(nimbus, "ScrollPane[") > 0, "no ScrollPane painters");
    assertTrue(
        warmUpSource()
            .replaceAll("\\s+", "")
            .contains("createPainters(UIManager.getDefaults(),ALL_PAINTER_KEYS);"),
        "not called by warmUp");
  }

  /**
   * The first search built Nimbus's Slider painters by reflection on the EDT, for the search
   * options panel's range sliders (Icebase #8a8cc233ad87, GitHub #1419). The same panel shows a
   * checkbox per search engine.
   */
  @Test
  void warmUpInitializesTheStatusBarsLayoutClasses() throws Exception {
    // StatusLine builds its panel with a GridBagLayout inside MainFrame's constructor, so the JDK
    // read the class from its module image on the EDT (Icebase #5309675dbc2c, GitHub #1538).
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("java.awt.GridBagLayout"));
    assertTrue(JdkWarmUp.CLASSES_TO_INITIALIZE.contains("java.awt.GridBagConstraints"));
    for (String name : List.of("java.awt.GridBagLayout", "java.awt.GridBagConstraints")) {
      Class.forName(name, true, JdkWarmUp.class.getClassLoader());
    }
    String statusLine =
        java.nio.file.Files.readString(
            java.nio.file.Path.of("src/main/java/com/limegroup/gnutella/gui/StatusLine.java"));
    assertTrue(
        statusLine.contains("new GridBagLayout()"),
        "the warm-up entry exists because the status bar builds one on the EDT");
  }

  @Test
  void warmUpCreatesTheSearchOptionsPanelsNimbusPainters() throws Exception {
    javax.swing.UIDefaults nimbus = new NimbusLookAndFeel().getDefaults();
    for (String prefix : JdkWarmUp.SEARCH_OPTIONS_PAINTER_KEY_PREFIXES) {
      assertTrue(JdkWarmUp.createPainters(nimbus, prefix) > 0, prefix);
    }
    assertTrue(JdkWarmUp.SEARCH_OPTIONS_PAINTER_KEY_PREFIXES.contains("Slider"));
    assertTrue(JdkWarmUp.SEARCH_OPTIONS_PAINTER_KEY_PREFIXES.contains("CheckBox["));
    // The separator next to the file type buttons (Icebase #60a32635447a).
    assertTrue(JdkWarmUp.SEARCH_OPTIONS_PAINTER_KEY_PREFIXES.contains("Separator["));
    assertTrue(
        warmUpSource()
            .replaceAll("\\s+", "")
            .contains("createPainters(UIManager.getDefaults(),prefix)"),
        "not called by warmUp");
  }

  /**
   * The header's tab buttons paint with PlatformFonts.sansSerif(BOLD, 10), a strike of its own
   * whose glyphs the main window's first paint rasterized on the EDT (Icebase #a06500b144a5, GitHub
   * #1341).
   */
  @Test
  void warmUpRasterizesTheMainWindowPlatformFonts() throws Exception {
    List<Font> fonts = JdkWarmUp.mainWindowPlatformFonts();
    assertTrue(
        fonts.stream().anyMatch(f -> f.getStyle() == Font.BOLD && f.getSize() == 10),
        fonts::toString);
    // The tab buttons paint in 12 pt now, which no step loaded (Icebase #55eda4fe93bd, #1733).
    assertTrue(fonts.contains(PlatformFonts.sansSerif(Font.BOLD, 12)), fonts::toString);
    assertTrue(
        warmUpSource().replaceAll("\\s+", "").contains("(Fontfont:mainWindowPlatformFonts())"),
        "not rasterized by warmUp");
  }

  @Test
  void warmUpRasterizesTheTransferDetailLinkFont() throws Exception {
    // Plain 13 pt, used only by that link: building the transfer details the first time
    // rasterized it through GDI on the EDT (Icebase #b89319ed13f7, GitHub #1537).
    assertTrue(
        JdkWarmUp.mainWindowPlatformFonts().contains(PlatformFonts.TRANSFER_DETAIL_LINK),
        JdkWarmUp.mainWindowPlatformFonts()::toString);
    assertTrue(PlatformFonts.TRANSFER_DETAIL_LINK.getSize() == 13);
    String component =
        java.nio.file.Files.readString(
            java.nio.file.Path.of(
                "src/main/java/com/frostwire/gui/components/transfers/TransferDetailComponent.java"));
    assertTrue(
        component.contains("hideLink.setFont(PlatformFonts.TRANSFER_DETAIL_LINK)"),
        "the link and the warm-up share one constant");
  }

  /**
   * Search suggestions in the UI language and file names in any script are drawn from fallback slot
   * fonts, whose first glyph read the font file on the EDT (Icebase #61abd02df47d, #475a8918f3b8,
   * #81509d7f5ce6, GitHub #1346).
   */
  @Test
  void scriptGlyphSampleCoversTheScriptsDrawnFromFallbackFonts() {
    Set<Character.UnicodeScript> scripts = new HashSet<>();
    boolean latinExtended = false;
    for (int cp : JdkWarmUp.SCRIPT_GLYPH_SAMPLE.codePoints().toArray()) {
      if (Character.isLetter(cp)) {
        scripts.add(Character.UnicodeScript.of(cp));
        latinExtended |=
            cp >= 0x100 && Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN;
      }
    }
    assertTrue(latinExtended, "no Latin letters past Latin-1");
    for (Character.UnicodeScript script :
        List.of(
            Character.UnicodeScript.GREEK,
            Character.UnicodeScript.CYRILLIC,
            Character.UnicodeScript.ARABIC,
            Character.UnicodeScript.HEBREW,
            Character.UnicodeScript.DEVANAGARI,
            Character.UnicodeScript.THAI,
            Character.UnicodeScript.HANGUL,
            Character.UnicodeScript.HIRAGANA,
            Character.UnicodeScript.KATAKANA,
            Character.UnicodeScript.HAN)) {
      assertTrue(scripts.contains(script), "missing " + script);
    }
    Font font = new Font(Font.DIALOG, Font.PLAIN, 12);
    assertDoesNotThrow(() -> JdkWarmUp.rasterizeGlyphs(font, null, JdkWarmUp.SCRIPT_GLYPH_SAMPLE));
  }

  /**
   * Table cells paint with Table.font, its own strike when the user picked a table font size, and
   * the search suggestions on Windows with a plain 12 pt Dialog: both are warmed, besides the label
   * font, and each strike once.
   */
  @Test
  void textFontsAreTheLabelTheTableAndTheSuggestionsFonts() throws Exception {
    UIDefaults defaults = new UIDefaults();
    Font label = new FontUIResource(Font.SANS_SERIF, Font.PLAIN, 13);
    defaults.put("Label.font", label);
    defaults.put("Table.font", new FontUIResource(label.deriveFont(16f)));
    Set<Font> fonts = JdkWarmUp.textFonts(defaults);
    assertTrue(fonts.contains(label), fonts::toString);
    assertTrue(fonts.stream().anyMatch(f -> f.getSize() == 16), fonts::toString);
    assertTrue(fonts.contains(new Font(Font.DIALOG, Font.PLAIN, 12)), fonts::toString);

    defaults.put("Table.font", label);
    assertEquals(2, JdkWarmUp.textFonts(defaults).size(), "the same strike twice");

    String warmUp = warmUpSource().replaceAll("\\s+", "");
    assertTrue(
        warmUp.contains("(Fontfont:textFonts(UIManager.getDefaults()))")
            && warmUp.contains("rasterizeGlyphs(font,desktopHints,GLYPH_SAMPLE)"),
        "text font glyphs not rasterized by warmUp");
    // The other scripts' glyphs, once their fallback fonts load after the main window shows.
    String sweep =
        methodSource("private static void sweepFallbackFonts() {").replaceAll("\\s+", "");
    assertTrue(
        sweep.contains("(Fontfont:textFonts(UIManager.getDefaults()))")
            && sweep.contains("rasterizeGlyphs(font,desktopHints,SCRIPT_GLYPH_SAMPLE)"),
        "script glyphs not rasterized by the fallback font sweep");
  }

  /**
   * The search fields paint with the text field font 2 pt larger, a strike of its own: its first
   * glyphs were rasterized on the EDT on Windows when a search field was built (Icebase
   * #442d120878b5, frostwire/frostwire#1490). The warm-up covers the very font a field paints with.
   */
  @Test
  void textFontsIncludeTheSearchFieldFont() throws Exception {
    UIDefaults defaults = new UIDefaults();
    defaults.put("TextField.font", new FontUIResource(Font.SANS_SERIF, Font.PLAIN, 13));
    assertTrue(
        JdkWarmUp.textFonts(defaults).stream().anyMatch(f -> f.getSize2D() == 15f),
        "the search field font is not warmed");

    // GoogleSearchField can't be built headless (UISettings needs a screen), so check that it
    // derives its font where the warm-up does.
    String field =
        Files.readString(
                Path.of("src/main/java/com/frostwire/gui/searchfield/GoogleSearchField.java"),
                StandardCharsets.UTF_8)
            .replaceAll("\\s+", "");
    assertTrue(
        field.contains("setFont(PlatformFonts.searchField(cloudSearchField.getFont()))"),
        "GoogleSearchField no longer derives its font with PlatformFonts.searchField");
  }

  /**
   * Clipping a table cell's complex text measured it with no font, so the JDK ran the bidi
   * algorithm and asked every installed font for the characters the default font lacks, reading
   * each font's character map from disk, on the EDT (Icebase #3e80aae69c6e, #624cbfa1c9da,
   * #09b427973a88, #14587f62871d, GitHub #1341). Fonts and the bidi data load once per JVM, so each
   * case runs in a fresh one.
   */
  @Test
  void warmUpTextLayoutReadsEveryFontsCharacterMapAndLoadsBidi() throws Exception {
    String before = runTextLayoutProbe(TextLayoutProbe.INITIALIZE_ONLY);
    String after = runTextLayoutProbe(TextLayoutProbe.LAYOUT);

    assertFalse(before.lines().anyMatch("unread=0"::equals), before);
    assertFalse(before.contains(BIDI_DATA_CLASS), "probe itself runs bidi");
    assertTrue(after.lines().anyMatch("unread=0"::equals), after);
    assertTrue(after.contains(BIDI_DATA_CLASS), "bidi data not loaded");
    // It asks every slot of the default font, so it runs with the fallback font sweep (#1544).
    assertTrue(
        methodSource("private static void sweepFallbackFonts() {").contains("warmUpTextLayout();"),
        "not called by the fallback font sweep");
  }

  private static final String BIDI_DATA_CLASS = "jdk.internal.icu.impl.UBiDiProps ";

  /**
   * The first multi-line tooltip wraps its text with a line BreakIterator, which loaded the JDK's
   * line-break rules on the EDT (Icebase #7c1eec7b21f2). They load once per JVM, so each case runs
   * in a fresh one.
   */
  @Test
  void warmUpLineBreaksLoadsTheLineBreakRules() throws Exception {
    String before = runLineBreakProbe(false);
    String after = runLineBreakProbe(true);
    assertFalse(before.contains(LINE_BREAK_RULES_CLASS), "loaded before the warm-up");
    assertTrue(after.contains(LINE_BREAK_RULES_CLASS), "line-break rules not loaded");
    assertTrue(warmUpSource().contains("warmUpLineBreaks();"), "not called by warmUp");
  }

  private static final String LINE_BREAK_RULES_CLASS = "sun.text.RuleBasedBreakIterator ";

  private static String runLineBreakProbe(boolean warmUp) throws IOException, InterruptedException {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+load=info",
                "-Djava.awt.headless=true",
                "-cp",
                System.getProperty("java.class.path"),
                LineBreakProbe.class.getName(),
                String.valueOf(warmUp))
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(120, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    return log;
  }

  /** Runs in a fresh JVM: initializes JdkWarmUp and, if asked, runs the line-break warm-up. */
  static final class LineBreakProbe {
    public static void main(String[] args) throws Exception {
      Class.forName(JdkWarmUp.class.getName());
      if (Boolean.parseBoolean(args[0])) {
        JdkWarmUp.warmUpLineBreaks();
      }
    }
  }

  /**
   * The main window's first DropTarget looked up the JDK's data-transfer service on the EDT
   * (frostwire/frostwire#1370): a ServiceLoader scan that loads the provider class. It loads once
   * per JVM, so each case runs in a fresh one.
   */
  @Test
  void warmUpDataTransferLoadsTheDataTransferService() throws Exception {
    String before = runDataTransferProbe(false);
    String after = runDataTransferProbe(true);
    assertFalse(before.contains(DATA_TRANSFER_SERVICE_CLASS), "loaded before the warm-up");
    assertTrue(after.contains(DATA_TRANSFER_SERVICE_CLASS), "data-transfer service not loaded");
    assertTrue(warmUpSource().contains("warmUpDataTransfer();"), "not called by warmUp");
  }

  /**
   * The flavor map reads its native table and builds the standard text encodings lazily, on its
   * first lookup; the first drag out of a table did that on the EDT (Icebase #fe1c073c0ca2,
   * frostwire/frostwire#1370). The warm-up must fill it, not just create it.
   */
  @Test
  void warmUpDataTransferFillsTheFlavorMap() throws Exception {
    String before = runDataTransferProbe(false);
    String after = runDataTransferProbe(true);
    assertFalse(before.contains(FLAVOR_MAP_FILLED_CLASS), "filled before the warm-up");
    assertTrue(after.contains(FLAVOR_MAP_FILLED_CLASS), "the warm-up left the flavor map empty");
  }

  private static final String DATA_TRANSFER_SERVICE_CLASS =
      "sun.awt.datatransfer.DesktopDatatransferServiceImpl ";

  /** Loaded by SystemFlavorMap.initSystemFlavorMap as it converts the table's text MIME types. */
  private static final String FLAVOR_MAP_FILLED_CLASS =
      "sun.datatransfer.DataFlavorUtil$StandardEncodingsHolder ";

  private static String runDataTransferProbe(boolean warmUp)
      throws IOException, InterruptedException {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+load=info",
                "-Djava.awt.headless=true",
                "-cp",
                System.getProperty("java.class.path"),
                DataTransferProbe.class.getName(),
                String.valueOf(warmUp))
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(120, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    return log;
  }

  /** Runs in a fresh JVM: initializes JdkWarmUp and, if asked, runs the data-transfer warm-up. */
  static final class DataTransferProbe {
    public static void main(String[] args) throws Exception {
      Class.forName(JdkWarmUp.class.getName());
      if (Boolean.parseBoolean(args[0])) {
        JdkWarmUp.warmUpDataTransfer();
      }
    }
  }

  private static String runTextLayoutProbe(String mode) throws IOException, InterruptedException {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+load=info",
                "-Djava.awt.headless=true",
                "--add-opens",
                "java.desktop/sun.font=ALL-UNNAMED",
                "-cp",
                System.getProperty("java.class.path"),
                TextLayoutProbe.class.getName(),
                mode)
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(120, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    return log;
  }

  /**
   * Runs in a fresh JVM and prints how many installed fonts have not read their character map yet.
   */
  static final class TextLayoutProbe {
    static final String INITIALIZE_ONLY = "initialize";
    static final String LAYOUT = "layout";

    public static void main(String[] args) throws Exception {
      Class.forName(JdkWarmUp.class.getName());
      if (LAYOUT.equals(args[0])) {
        JdkWarmUp.warmUpTextLayout();
      }
      Field mapper = Class.forName("sun.font.Font2D").getDeclaredField("mapper");
      mapper.setAccessible(true);
      Method font2D = Class.forName("sun.font.FontUtilities").getMethod("getFont2D", Font.class);
      int unread = 0;
      for (Font font : GraphicsEnvironment.getLocalGraphicsEnvironment().getAllFonts()) {
        if (mapper.get(font2D.invoke(null, font)) == null) {
          unread++;
        }
      }
      System.out.println("unread=" + unread);
    }
  }

  @Test
  void nimbusHasProgressBarPaintersToCreate() {
    assertTrue(
        JdkWarmUp.createPainters(
                new NimbusLookAndFeel().getDefaults(), JdkWarmUp.SPLASH_PAINTER_KEY_PREFIX)
            > 0);
  }

  private static UIDefaults.LazyValue recordingLazyValue(
      String key, List<String> built, List<Boolean> builtOnEdt) {
    return (UIDefaults.LazyValue)
        Proxy.newProxyInstance(
            JdkWarmUpTest.class.getClassLoader(),
            new Class<?>[] {UIDefaults.LazyValue.class},
            (proxy, method, args) -> {
              if (method.getName().equals("createValue")) {
                built.add(key);
                builtOnEdt.add(EventQueue.isDispatchThread());
                return new Object();
              }
              return switch (method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                default -> key;
              };
            });
  }

  @Test
  void loadHtmlEngineParsesTheDtdOffTheEdt() throws Exception {
    AtomicBoolean onEdt = new AtomicBoolean(true);
    Thread startup =
        new Thread(
            () -> {
              onEdt.set(EventQueue.isDispatchThread());
              JdkWarmUp.loadHtmlEngine();
            });
    startup.start();
    startup.join();

    assertFalse(onEdt.get());
    // ParserDelegator fills the shared "html32" DTD once per JVM; later HTML labels reuse it.
    assertTrue(DTD.getDTD("html32").elementHash.containsKey("body"));
  }

  /**
   * The JVM's first string concatenation that needs a generated class loads the class-file API;
   * StatusLine.updateBandwidth paid that on the EDT (Icebase #ce4392e7bb9a, GitHub #1328). This JVM
   * linked its own concatenations long ago, so each case runs in a fresh one.
   */
  @Test
  void linkStringConcatGeneratesTheFirstConcatClassOfAFreshJvm() throws Exception {
    assertFalse(
        loadsConcatClassGenerator(ConcatProbe.INITIALIZE_ONLY), "probe itself concatenates");
    assertTrue(
        loadsConcatClassGenerator(ConcatProbe.LINK), "concatenation folded or not generated");
  }

  @Test
  void warmUpLinksStringConcat() throws Exception {
    String source =
        Files.readString(
            Path.of(System.getProperty("user.dir"))
                .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"));
    int warmUp = source.indexOf("private static void warmUp(Supplier<String> earlyWindowText) {");
    int end = source.indexOf("\n  }\n", warmUp);

    assertTrue(warmUp >= 0 && end > warmUp, "warmUp() not found");
    assertTrue(source.substring(warmUp, end).contains("linkStringConcat("), "not called by warmUp");
  }

  /**
   * Bulk app class loading competed with the EDT building the splash on 2-CPU machines (GitHub
   * #1323), so it waits until the splash is showing.
   */
  @Test
  void awaitSplashShownBlocksUntilTheSplashIsShowing() throws Exception {
    CountDownLatch splashShown = new CountDownLatch(1);
    CountDownLatch returned = new CountDownLatch(1);
    Thread waiter =
        new Thread(
            () -> {
              try {
                JdkWarmUp.awaitSplashShown(splashShown, TimeUnit.MINUTES.toMillis(1));
                returned.countDown();
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
              }
            });
    waiter.start();

    assertFalse(returned.await(300, TimeUnit.MILLISECONDS), "returned before the splash showed");
    splashShown.countDown();
    assertTrue(returned.await(5, TimeUnit.SECONDS), "still waiting after the splash showed");
    waiter.join();
  }

  @Test
  void awaitSplashShownGivesUpWhenNoSplashShows() throws Exception {
    long start = System.nanoTime();
    JdkWarmUp.awaitSplashShown(new CountDownLatch(1), 50);
    assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) >= 50);
  }

  @Test
  void warmUpWaitsForTheSplashAfterItsSplashSteps() throws Exception {
    String source = warmUpSource();
    int painters = source.indexOf("createPainters(");
    int glyphs = source.indexOf("rasterizeGlyphs(");
    int await = source.indexOf("awaitSplashShown(SPLASH_SHOWN");

    assertTrue(painters >= 0 && glyphs >= 0, "splash steps not found");
    assertTrue(await > painters && await > glyphs, "splash steps wait for the splash");
  }

  /**
   * The app class preload ran on the warm-up thread after every JDK step; on a slow Mac those steps
   * were still running when the EDT built the main window, and the EDT read the Search tab's
   * classes from the jar itself (Icebase #fd2a47a7c8e4, frostwire/frostwire#1489). It now runs on
   * its own thread, as soon as the splash is showing.
   */
  @Test
  void appClassesLoadOnTheirOwnThreadAsSoonAsTheSplashShows() throws Exception {
    CountDownLatch splashShown = new CountDownLatch(1);
    CountDownLatch loaded = new CountDownLatch(1);
    AtomicReference<String> loadingThread = new AtomicReference<>();

    Thread preload =
        JdkWarmUp.startAppClassPreload(
            splashShown,
            TimeUnit.MINUTES.toMillis(1),
            () -> {
              loadingThread.set(Thread.currentThread().getName());
              loaded.countDown();
            });

    assertTrue(preload.isDaemon());
    assertFalse(loaded.await(300, TimeUnit.MILLISECONDS), "loaded before the splash showed");
    splashShown.countDown();
    assertTrue(loaded.await(5, TimeUnit.SECONDS), "not loaded after the splash showed");
    assertEquals("JdkWarmUp-AppClasses", loadingThread.get());

    String source = warmUpSource();
    assertFalse(
        source.contains("APP_PACKAGES_TO_LOAD"), "warmUp() still loads the app classes itself");
    String all =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    String start =
        all.substring(
            all.indexOf(
                "publicstaticvoidstartInBackground(Supplier<String>earlyWindowText,LongConsumerjdkStepsDone,booleanfontSweep){"));
    start = start.substring(0, start.indexOf("}") + 1);
    assertTrue(
        start.contains("startAppClassPreload(SPLASH_SHOWN,SPLASH_WAIT_MS,"),
        "startInBackground doesn't start the app class preload");
  }

  /**
   * MainFrame's constructor creates its DropTarget with the dnd package's classes almost first; as
   * the last package in the list, the preload hadn't reached it when the EDT built the window on a
   * slow Mac (Icebase #628f10bffe90, frostwire/frostwire#1489).
   */
  @Test
  void theDragAndDropClassesPreloadRightAfterTheMainWindowsOwnPackage() {
    List<String> packages = JdkWarmUp.APP_PACKAGES_TO_LOAD;
    assertEquals(
        packages.indexOf("com.limegroup.gnutella.gui") + 1,
        packages.indexOf("com.limegroup.gnutella.gui.dnd"));
  }

  @Test
  void theSearchTabsClassesPreloadBeforeTheDeferredTransfersTabs() {
    List<String> packages = JdkWarmUp.APP_PACKAGES_TO_LOAD;
    assertTrue(
        packages.indexOf("com.limegroup.gnutella.gui.search")
            < packages.indexOf("com.frostwire.gui.bittorrent"),
        "MainFrame builds Search first and defers Transfers");
  }

  @Test
  void switchSplashesReleasesTheWarmUpEvenIfTheSplashFails() throws Exception {
    String source =
        Files.readString(
                Path.of(System.getProperty("user.dir"))
                    .resolve("src/main/java/com/limegroup/gnutella/gui/Initializer.java"))
            .replaceAll("\\s+", "");
    int switchSplashes = source.indexOf("privatevoidswitchSplashes(");
    int end = source.indexOf("privatevoid", switchSplashes + 1);
    String body = source.substring(switchSplashes, end);

    assertTrue(switchSplashes >= 0, "switchSplashes() not found");
    assertTrue(body.contains("}finally{") && body.contains("JdkWarmUp.splashShown();"), body);
    assertTrue(
        body.indexOf("JdkWarmUp.splashShown();") > body.indexOf("}finally{"),
        "not released in a finally block");
  }

  /** The source of JdkWarmUp's method with this signature line, up to its closing brace. */
  private static String methodSource(String signature) throws IOException {
    String source =
        Files.readString(
            Path.of(System.getProperty("user.dir"))
                .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"));
    int start = source.indexOf(signature);
    int end = source.indexOf("\n  }\n", start);
    assertTrue(start >= 0 && end > start, signature + " not found");
    return source.substring(start, end);
  }

  private static String warmUpSource() throws IOException {
    String source =
        Files.readString(
            Path.of(System.getProperty("user.dir"))
                .resolve("src/main/java/com/frostwire/util/JdkWarmUp.java"));
    int warmUp = source.indexOf("private static void warmUp(Supplier<String> earlyWindowText) {");
    int end = source.indexOf("\n  }\n", warmUp);
    assertTrue(warmUp >= 0 && end > warmUp, "warmUp() not found");
    return source.substring(warmUp, end);
  }

  private static boolean loadsConcatClassGenerator(String mode)
      throws IOException, InterruptedException {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+load=info",
                "-Djava.awt.headless=true",
                "-cp",
                System.getProperty("java.class.path"),
                ConcatProbe.class.getName(),
                mode)
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(60, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    return log.contains("java.lang.invoke.StringConcatFactory$InlineHiddenClassStrategy ");
  }

  /** Runs in a fresh JVM; must not concatenate strings itself. */
  static final class ConcatProbe {
    static final String INITIALIZE_ONLY = "initialize";
    static final String LINK = "link";

    public static void main(String[] args) throws Exception {
      Class.forName(JdkWarmUp.class.getName());
      if (LINK.equals(args[0])) {
        JdkWarmUp.linkStringConcat(args.length, args[0]);
      }
    }
  }

  private static final AtomicBoolean FIXTURE_INITIALIZED = new AtomicBoolean();

  private static final class UninitializedFixture {
    static {
      FIXTURE_INITIALIZED.set(true);
    }
  }

  private static boolean isLoadable(String className) {
    try {
      Class.forName(className, false, JdkWarmUpTest.class.getClassLoader());
      return true;
    } catch (ClassNotFoundException e) {
      return false;
    }
  }

  /**
   * Formatters made without a locale use the FORMAT category locale, which differs from the default
   * when region formats differ from the display language; warming the default left the first
   * transfer menu's DecimalFormat loading number data on the EDT (Icebase #83c5be368599).
   */
  @Test
  void numberAndDateWarmUpsUseTheFormatLocale() throws Exception {
    Locale previous = Locale.getDefault(Locale.Category.FORMAT);
    try {
      Locale.setDefault(Locale.Category.FORMAT, Locale.of("es", "AR"));
      assertEquals(Locale.of("es", "AR"), JdkWarmUp.formatLocale());
    } finally {
      Locale.setDefault(Locale.Category.FORMAT, previous);
    }
    String source =
        java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(source.contains("warmUpNumberFormat(formatLocale());"));
    assertTrue(
        source.contains("warmUpDateFormatAndCollation(formatLocale(),Locale.getDefault());"));
  }

  /**
   * Date.toString's time zone field loaded the JDK's time zone names on the EDT, for the first
   * Library date cell (Icebase #b310fd108906, frostwire/frostwire#1472).
   */
  @Test
  void theWarmUpFormatsADateWithItsTimeZoneName() throws Exception {
    String text = JdkWarmUp.warmUpDateToString();
    assertFalse(text.isBlank());
    assertTrue(text.contains("19"), "Date(0) is in 1969 or 1970: " + text);
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(source.contains("warmUpDateToString();"), "the startup warm-up calls it");
  }

  /**
   * SafeText normalizes table cell text that isn't plain ASCII, and the first normalization loaded
   * the JDK's ICU data on the EDT (Icebase #a2fec79d2180, frostwire/frostwire#1477).
   */
  @Test
  void theWarmUpNormalizesNonAsciiText() throws Exception {
    assertEquals("caf\u00E9", JdkWarmUp.warmUpNormalizer());
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(source.contains("warmUpNormalizer();"), "the startup warm-up calls it");
  }

  /**
   * frostwire/frostwire#1488 (Icebase #e05de8f17909): with a FlatLaf theme, building the Library's
   * buttons read FlatLaf helper classes (here MigLayoutVisualPadding, which FlatButtonUI installs)
   * from the jar on the EDT, because the startup warm-up loaded only the delegates the defaults
   * name. In a fresh JVM with FlatLaf installed, the look-and-feel step loads that helper; without
   * the step it stays unloaded.
   */
  @Test
  void withFlatLafTheLookAndFeelStepLoadsFlatLafsHelperClasses() throws Exception {
    String helper = "com.formdev.flatlaf.ui.MigLayoutVisualPadding ";
    assertFalse(
        flatLafProbe(false).contains(helper), "installing FlatLaf alone already loads the helper");
    assertTrue(flatLafProbe(true).contains(helper), "the warm-up step did not load the helper");
  }

  @Test
  void theLookAndFeelStepLoadsNothingForOtherLooksAndFeels() {
    assertDoesNotThrow(() -> JdkWarmUp.loadLookAndFeelPackages(null));
    assertDoesNotThrow(
        () -> JdkWarmUp.loadLookAndFeelPackages(new javax.swing.plaf.metal.MetalLookAndFeel()));
  }

  @Test
  void theStartupWarmUpRunsTheLookAndFeelStep() throws IOException {
    String source =
        Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"))
            .replaceAll("\\s+", "");
    assertTrue(
        source.contains("loadLookAndFeelPackages(UIManager.getLookAndFeel());"),
        "the startup warm-up does not load the look and feel's packages");
  }

  /** Runs {@link FlatLafProbe} in a fresh JVM with class-load logging and returns its output. */
  private static String flatLafProbe(boolean warmUp) throws Exception {
    Process probe =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xlog:class+load=info",
                "-Djava.awt.headless=true",
                "-cp",
                System.getProperty("java.class.path"),
                FlatLafProbe.class.getName(),
                Boolean.toString(warmUp))
            .redirectErrorStream(true)
            .start();
    String log = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(probe.waitFor(120, TimeUnit.SECONDS), "probe timed out");
    assertEquals(0, probe.exitValue(), log);
    return log;
  }

  /** Installs FlatLaf Dark and, when asked, runs the warm-up's look-and-feel step. */
  static final class FlatLafProbe {
    public static void main(String[] args) throws Exception {
      UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatDarkLaf());
      if (Boolean.parseBoolean(args[0])) {
        JdkWarmUp.loadLookAndFeelPackages(UIManager.getLookAndFeel());
      }
    }
  }

  @Test
  void theOptionalListHasTheShutdownHelperAndTheD3DPaints() {
    assertTrue(
        JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE.contains("sun.reflect.misc.MethodUtil"));
    assertTrue(JdkWarmUp.OPTIONAL_JDK_CLASSES_TO_INITIALIZE.contains("sun.java2d.d3d.D3DPaints"));
    assertDoesNotThrow(
        () ->
            JdkWarmUp.initializeOptionalClasses(
                List.of("sun.java2d.d3d.D3DPaints", "sun.no.Such.Class")));
  }
}
