/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.theme.PlatformFonts;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.RenderingHints;
import java.awt.font.TextLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.SwingUtilities;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

class FontWarmUpsTest {
  @Test
  void splashAndSearchReuseThePreparedBoldLabelOnTheEdt() throws Exception {
    AtomicInteger edtCalls = new AtomicInteger();
    Font recording =
        new Font(Font.DIALOG, Font.PLAIN, 17) {
          @Override
          public Font deriveFont(int style) {
            if (style == Font.BOLD && SwingUtilities.isEventDispatchThread()) {
              edtCalls.incrementAndGet();
            }
            return super.deriveFont(style);
          }
        };
    Object previous = UIManager.put("Label.font", recording);
    try {
      JdkWarmUp.initializeSplashClasses();
      String gui = "com.limegroup.gnutella.gui.";
      var splash = Class.forName(gui + "StatusComponent").getDeclaredConstructor(int.class);
      var search =
          Class.forName(gui + "search.SearchOptionsPanel")
              .getDeclaredConstructor(Class.forName(gui + "search.SearchResultMediator"));
      splash.setAccessible(true);
      search.setAccessible(true);
      SwingUtilities.invokeAndWait(
          () -> {
            assertDoesNotThrow(
                () -> {
                  assertBoldLabel(splash.newInstance(10), 9);
                  assertBoldLabel(search.newInstance((Object) null), 17);
                });
          });
      assertEquals(0, edtCalls.get());
      Font prepared = FontWarmUps.boldLabelFont(recording);
      Font other = new Font(Font.DIALOG, Font.PLAIN, 17);
      assertNotSame(prepared, FontWarmUps.boldLabelFont(other));
      assertSame(prepared, FontWarmUps.boldLabelFont(recording));
    } finally {
      UIManager.put("Label.font", previous);
      FontWarmUps.prepareBoldLabel(UIManager.getFont("Label.font"));
    }
  }

  private static void assertBoldLabel(Object panel, int size) {
    for (var child : ((java.awt.Container) panel).getComponents()) {
      if (child instanceof javax.swing.JLabel label) {
        assertTrue(label.getFont().isBold());
        assertEquals(size, label.getFont().getSize());
        return;
      }
    }
    throw new AssertionError("Missing label");
  }

  private static UIDefaults defaults() {
    UIDefaults defaults = new UIDefaults();
    defaults.put("Label.font", new Font(Font.DIALOG, Font.PLAIN, 12));
    defaults.put("Table.font", new Font(Font.DIALOG, Font.PLAIN, 13));
    defaults.put("TextField.font", new Font(Font.DIALOG, Font.PLAIN, 12));
    return defaults;
  }

  @Test
  void derivedUiFontsHaveTheVariantsTheAppDerives() {
    Set<Font> fonts = FontWarmUps.derivedUiFonts(defaults());
    Font label = new Font(Font.DIALOG, Font.PLAIN, 12);
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD)), "bold captions and matches");
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD).deriveFont(9f)), "splash status label");
    assertTrue(fonts.contains(label.deriveFont(9f)), "slide overlay size - 3");
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD).deriveFont(18f)), "slide title");
    assertTrue(fonts.contains(label.deriveFont(Font.BOLD | Font.ITALIC)), "CheckBoxList");
  }

  @Test
  void transferDetailTitlesUseFixedSizeEvenWithACustomLabelFont() {
    UIDefaults defaults = defaults();
    Font label = new Font(Font.SERIF, Font.PLAIN, 14);
    defaults.put("Label.font", label);
    assertTrue(FontWarmUps.derivedUiFonts(defaults).contains(label.deriveFont(Font.BOLD, 15f)));
  }

  @Test
  void fileNamesMeasureUnsampledLettersAndWholeSupplementaryCharactersWithinTheBound() {
    List<Integer> measured = new ArrayList<>();
    FontMetrics metrics =
        new FontMetrics(PlatformFonts.dialog(Font.BOLD, 18)) {
          @Override
          public int charWidth(char c) {
            return charWidth((int) c);
          }

          @Override
          public int charWidth(int codePoint) {
            measured.add(codePoint);
            return 1;
          }
        };
    String extra = "東" + Character.toString(0x20000);
    FontWarmUps.measureName(metrics, "a".repeat(126) + extra + "月".repeat(2000));
    assertEquals(List.of((int) '東', 0x20000), measured);
  }

  @Test
  void platformFontSizesHaveTheDialogTitlesAndLanguagePicker() {
    List<Font> fonts = FontWarmUps.platformFontSizes();
    assertTrue(fonts.contains(PlatformFonts.dialog(Font.BOLD, 18)), "PartialFilesDialog title");
    assertTrue(fonts.contains(PlatformFonts.dialog(Font.PLAIN, 11)), "language picker");
  }

  @Test
  void loadDerivedFacesLoadsEveryVariant() {
    int loaded = FontWarmUps.loadDerivedFaces(defaults());
    assertTrue(loaded >= FontWarmUps.derivedUiFonts(defaults()).size());
  }

  @Test
  void rasterizeVariantsSkipsTheFontsOtherStepsRasterize() {
    UIDefaults defaults = defaults();
    int rasterized = FontWarmUps.rasterizeVariants(defaults, null);
    Set<Font> all = FontWarmUps.derivedUiFonts(defaults);
    all.addAll(FontWarmUps.platformFontSizes());
    all.removeAll(JdkWarmUp.textFonts(defaults));
    all.removeAll(JdkWarmUp.mainWindowPlatformFonts());
    assertEquals(all.size(), rasterized);
    assertTrue(rasterized > 0);
  }

  @Test
  void clippingWarmUpHandlesSupplementaryCharacters() {
    assertTrue(
        FontWarmUps.SUPPLEMENTARY_SAMPLE
            .codePoints()
            .anyMatch(Character::isSupplementaryCodePoint));
    assertDoesNotThrow(() -> FontWarmUps.warmUpClipping(defaults()));
  }

  @Test
  void languageNamesStartWithAnUppercaseLetterLikeTheWizardList() {
    assertEquals("Deutsch", FontWarmUps.languageName(Locale.GERMAN));
    assertFalse(FontWarmUps.languageName(Locale.JAPANESE).isEmpty());
  }

  @Test
  void languageNamesWarmUpLaysOutEveryName() {
    List<String> names =
        List.of(
            FontWarmUps.languageName(Locale.GERMAN),
            FontWarmUps.languageName(Locale.JAPANESE),
            FontWarmUps.languageName(Locale.forLanguageTag("ar")));
    assertDoesNotThrow(
        () -> FontWarmUps.warmUpLanguageNames(names, FontWarmUps.derivedUiFonts(defaults()), null));
  }

  @Test
  void grayscaleTextHintsOverridesLcdAndPreservesOtherHintsButSkipsAlreadyGrayscale() {
    Map<Object, Object> lcd =
        Map.of(
            RenderingHints.KEY_TEXT_ANTIALIASING,
            RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB,
            RenderingHints.KEY_FRACTIONALMETRICS,
            RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    Map<Object, Object> result = FontWarmUps.grayscaleTextHints(lcd);
    assertNotNull(result);
    assertEquals(
        RenderingHints.VALUE_TEXT_ANTIALIAS_ON, result.get(RenderingHints.KEY_TEXT_ANTIALIASING));
    assertEquals(
        RenderingHints.VALUE_FRACTIONALMETRICS_ON,
        result.get(RenderingHints.KEY_FRACTIONALMETRICS));

    Map<Object, Object> fromNull = FontWarmUps.grayscaleTextHints(null);
    assertNotNull(fromNull);
    assertEquals(
        RenderingHints.VALUE_TEXT_ANTIALIAS_ON, fromNull.get(RenderingHints.KEY_TEXT_ANTIALIASING));

    assertNull(
        FontWarmUps.grayscaleTextHints(
            Map.of(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)));
  }

  @Test
  void rasterizeGrayscaleTableFontRunsOnlyWhenTableFontExistsAndHintDiffers() {
    Map<Object, Object> lcd =
        Map.of(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
    Map<Object, Object> gray =
        Map.of(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

    assertTrue(FontWarmUps.rasterizeGrayscaleTableFont(defaults(), lcd));
    assertTrue(FontWarmUps.rasterizeGrayscaleTableFont(defaults(), null));
    assertFalse(FontWarmUps.rasterizeGrayscaleTableFont(defaults(), gray));
    assertFalse(FontWarmUps.rasterizeGrayscaleTableFont(new UIDefaults(), lcd));
  }

  @Test
  void suggestionFontMatchesAutoCompleteListSelection() {
    UIDefaults defaults = defaults();
    Font listFont = new Font(Font.SANS_SERIF, Font.PLAIN, 15);
    defaults.put("List.font", listFont);

    assertEquals(PlatformFonts.dialog(Font.PLAIN, 12), FontWarmUps.suggestionFont(defaults, true));
    assertEquals(listFont, FontWarmUps.suggestionFont(defaults, false));
    assertEquals(
        PlatformFonts.dialog(Font.PLAIN, 12), FontWarmUps.suggestionFont(new UIDefaults(), false));
  }

  @Test
  void warmUpSuggestionLayoutBuildsPlainAndBoldTextLayout() {
    TextLayout layout = FontWarmUps.warmUpSuggestionLayout(PlatformFonts.dialog(Font.PLAIN, 12));
    assertNotNull(layout);
    assertEquals(FontWarmUps.SUGGESTION_LAYOUT_SAMPLE.length(), layout.getCharacterCount());
    assertTrue(layout.getAdvance() > 0f);
  }

  /** Lite never loaded the bold letters of the search suggestions (frostwire/frostwire#1733). */
  @Test
  void rasterizeSuggestionFontLoadsPlainAndBold() {
    List<Integer> styles = new ArrayList<>();
    Font recording =
        new Font(Font.DIALOG, Font.PLAIN, 12) {
          @Override
          public Font deriveFont(int style) {
            styles.add(style);
            return super.deriveFont(style);
          }
        };

    FontWarmUps.rasterizeSuggestionFont(recording, Map.of());

    assertEquals(List.of(Font.BOLD), styles);
  }

  @Test
  void jdkWarmUpRunsTheFontWarmUps() throws Exception {
    String source = Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"));
    assertTrue(source.contains("FontWarmUps.loadDerivedFaces("), "derived faces before the splash");
    assertTrue(source.contains("FontWarmUps.rasterizeVariants("), "variant strikes");
    assertTrue(source.contains("FontWarmUps.warmUpLanguageNames("), "wizard language names");
    assertTrue(source.contains("FontWarmUps.warmUpClipping("), "clipping in the font sweep");
    assertTrue(
        source.contains("FontWarmUps.rasterizeGrayscaleTableFont("),
        "grayscale Table.font for direct-Graphics renderers inside LimeJTable");
    int sweep = source.indexOf("private static void sweepFallbackFonts()");
    assertTrue(
        source.indexOf("FontWarmUps.warmUpClipping(") > sweep, "clipping stays in the sweep");
    int lite = source.indexOf("private static void sweepFallbackFontsLite()");
    int readFontList = source.indexOf("readInstalledFontList();", lite);
    int suggestionLayout = source.indexOf("FontWarmUps.warmUpSuggestionLayout(", lite);
    assertTrue(
        suggestionLayout > readFontList && readFontList > lite,
        "Lite shapes a plain+bold suggestion layout after the existing Lite steps");
    assertTrue(
        source.indexOf("FontWarmUps.rasterizeSuggestionFont(", lite) > suggestionLayout,
        "Lite loads the suggestions' plain and bold letters");
  }

  @Test
  void optionsHeadingFontCachesPerBaseAndUpdatesOnChange() {
    Font base12 = new Font(Font.DIALOG, Font.PLAIN, 12);
    Font first = FontWarmUps.optionsHeadingFont(base12);
    Font second = FontWarmUps.optionsHeadingFont(base12);
    assertSame(first, second);
    assertEquals(Font.BOLD, first.getStyle());
    assertEquals(18f, first.getSize2D());

    Font base14 = new Font(Font.DIALOG, Font.PLAIN, 14);
    Font updated = FontWarmUps.optionsHeadingFont(base14);
    assertNotSame(first, updated);
    assertEquals(20f, updated.getSize2D());
  }

  @Test
  void loadDerivedFacesPrimesOptionsHeadingFont() {
    AtomicInteger deriveCalls = new AtomicInteger();
    Font recording =
        new Font(Font.DIALOG, Font.PLAIN, 12) {
          @Override
          public Font deriveFont(int style, float size) {
            deriveCalls.incrementAndGet();
            return super.deriveFont(style, size);
          }
        };
    UIDefaults defaults = defaults();
    defaults.put("Label.font", recording);

    FontWarmUps.loadDerivedFaces(defaults);
    deriveCalls.set(0);

    Font cached = FontWarmUps.optionsHeadingFont(recording);
    assertEquals(0, deriveCalls.get(), "cached during loadDerivedFaces");
    assertEquals(Font.BOLD, cached.getStyle());
    assertEquals(18f, cached.getSize2D());
  }

  @Test
  void optionsPaneManagerUsesCachedHeadingFont() throws Exception {
    String options =
        Files.readString(
            Path.of("src/main/java/com/limegroup/gnutella/gui/options/OptionsPaneManager.java"));
    assertTrue(
        options.contains("FontWarmUps.optionsHeadingFont("),
        "OptionsPaneManager still derives its heading font on the EDT");
    assertFalse(
        options.contains(".deriveFont(Font.BOLD"),
        "OptionsPaneManager still calls deriveFont directly");
  }
}
