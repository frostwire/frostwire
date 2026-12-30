/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import com.frostwire.gui.theme.PlatformFonts;
import com.limegroup.gnutella.gui.LanguageUtils;
import com.limegroup.gnutella.settings.ApplicationSettings;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.text.AttributedString;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.swing.UIDefaults;
import javax.swing.UIManager;

/**
 * Font work the EDT still did on first use after {@link JdkWarmUp}'s text steps
 * (frostwire/frostwire #1562): the derived fonts the UI creates (bold captions, the splash status
 * label, the slide overlay), their font faces and strikes at the sizes the app really uses,
 * clipping text with supplementary characters, and the language names the setup wizard lists in
 * their own scripts. Each step is best effort and runs off the EDT, from {@link JdkWarmUp}.
 */
public final class FontWarmUps {
  private static final Logger LOG = Logger.getLogger(FontWarmUps.class);

  /** Printable text with supplementary characters: an emoji, a CJK extension B ideograph. */
  static final String SUPPLEMENTARY_SAMPLE =
      "FrostWire "
          + new String(Character.toChars(0x1F600))
          + " "
          + new String(Character.toChars(0x20000))
          + " "
          + new String(Character.toChars(0x1D538));

  /** Short sample for pre-shaping the autocomplete list's plain and bold runs via HBShaper. */
  static final String SUGGESTION_LAYOUT_SAMPLE = "FrostWire";

  /** What the app derives from a UI font: bold (captions, matches), italic, and both. */
  static final int[] DERIVED_STYLES = {Font.BOLD, Font.ITALIC, Font.BOLD | Font.ITALIC};

  /** The UI defaults, besides the text fonts, whose fonts components paint text with. */
  private static final String[] EXTRA_FONT_KEYS = {
    "TableHeader.font", "List.font", "Button.font", "ToggleButton.font"
  };

  private record CachedFont(Font base, Font derived) {}

  private static volatile CachedFont optionsHeading;
  private static volatile CachedFont boldLabel;

  // Prepare on the startup thread before the splash, even if background warm-up is still busy.
  // Changing style can rebuild a CompositeFont under the font manager lock on Windows.
  static void prepareBoldLabel(Font base) {
    boldLabel = base == null ? null : new CachedFont(base, boldLabelFont(base));
  }

  /** Reuse only the exact UI font. Equal-looking fonts can have different fallback faces. */
  public static Font boldLabelFont(Font base) {
    CachedFont cached = boldLabel;
    return cached != null && cached.base() == base ? cached.derived() : base.deriveFont(Font.BOLD);
  }

  /** See {@link #keepUiFonts()}. Replaced as a whole, so the previous theme's fonts can go. */
  private static volatile List<FontMetrics> keptMetrics = List.of();

  private FontWarmUps() {}

  /**
   * Returns {@code base} derived as bold at {@code base.getSize2D() + 6f} for {@code
   * OptionsPaneManager}'s heading label. Reuses the instance cached during {@link
   * #loadDerivedFaces(UIDefaults)} so opening Options does not call {@code Font.deriveFont} (which
   * creates a {@code CompositeFont} under {@code SunFontManager}'s global lock) on the EDT. On a
   * cache miss (before warm-up finishes or after a theme change), derives and caches it immediately
   * without blocking.
   */
  public static Font optionsHeadingFont(Font base) {
    CachedFont cached = optionsHeading;
    if (cached != null && cached.base().equals(base)) {
      return cached.derived();
    }
    Font derived = base.deriveFont(Font.BOLD, base.getSize2D() + 6f);
    optionsHeading = new CachedFont(base, derived);
    return derived;
  }

  /**
   * Fonts the app derives from the UI's text fonts: bold and italic of each ({@code
   * GUIUtils.setBoldText}, {@code MatchHighlightingCellRenderer}, {@code CheckBoxList}), the splash
   * status label's bold 9 pt ({@code StatusComponent}), the slide overlay's sizes ({@code
   * SlideControlsOverlay}: -3, +3 and bold +6) and the library search field's +2.
   */
  static Set<Font> derivedUiFonts(UIDefaults defaults) {
    Set<Font> fonts = new LinkedHashSet<>();
    // TransferDetailGeneral measures the torrent name and transfer rates at a fixed 15 pt
    // when SizeStableLabel revalidates, regardless of the skin's label size.
    Font label = defaults.getFont("Label.font");
    if (label != null) {
      fonts.add(label.deriveFont(Font.BOLD, 15f));
    }
    for (Font base : uiFonts(defaults)) {
      for (int style : DERIVED_STYLES) {
        fonts.add(base.deriveFont(style));
      }
      float size = base.getSize2D();
      fonts.add(base.deriveFont(Font.BOLD).deriveFont(9f));
      fonts.add(base.deriveFont(size - 3f));
      fonts.add(base.deriveFont(size + 2f));
      fonts.add(base.deriveFont(size + 3f));
      fonts.add(base.deriveFont(Font.BOLD).deriveFont(size + 6f));
    }
    return fonts;
  }

  /**
   * The {@link PlatformFonts} the app sets directly, in the styles and sizes of its call sites
   * (dialog titles and text, the language pickers, the share and partial files dialogs, the
   * Transfers tab, the options panes), besides {@link JdkWarmUp#mainWindowPlatformFonts()}.
   */
  static List<Font> platformFontSizes() {
    List<Font> fonts = new ArrayList<>();
    for (int size : new int[] {11, 14, 16}) {
      fonts.add(PlatformFonts.dialog(Font.PLAIN, size));
    }
    for (int size : new int[] {13, 14, 16, 18}) {
      fonts.add(PlatformFonts.dialog(Font.BOLD, size));
    }
    fonts.add(PlatformFonts.sansSerif(Font.PLAIN, 11));
    fonts.add(PlatformFonts.sansSerif(Font.BOLD, 14));
    fonts.add(PlatformFonts.sansSerif(Font.BOLD, 16));
    return fonts;
  }

  /**
   * Creates the derived fonts and loads each one's face: {@code Font.deriveFont} of a logical font
   * builds a new composite font in the font manager, and measuring bold text opens the bold font
   * file, both on the EDT before (Icebase #c8a8c0cef552, #6beb0df3f63c, #a659e9bf11b5). Cheap: no
   * glyphs are rasterized. Returns how many fonts it loaded.
   */
  static int loadDerivedFaces(UIDefaults defaults) {
    Set<Font> fonts = derivedUiFonts(defaults);
    fonts.addAll(platformFontSizes());
    Font label = defaults.getFont("Label.font");
    if (label != null) {
      fonts.add(optionsHeadingFont(label));
    }
    Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
    try {
      for (Font font : fonts) {
        g.getFontMetrics(font).getAscent();
      }
    } finally {
      g.dispose();
    }
    return fonts.size();
  }

  /**
   * Rasterizes printable ASCII in every font of {@link #derivedUiFonts} and {@link
   * #platformFontSizes} that {@link JdkWarmUp}'s other steps do not, so a bold match, a dialog
   * title or the donation button's first paint finds its glyphs (Icebase #7fbda408ad3e,
   * #339923b2cb0e, #e57a4792eb60). Returns how many fonts it rasterized.
   */
  static int rasterizeVariants(UIDefaults defaults, Map<?, ?> desktopHints) {
    Set<Font> fonts = new LinkedHashSet<>(derivedUiFonts(defaults));
    fonts.addAll(platformFontSizes());
    fonts.removeAll(JdkWarmUp.textFonts(defaults));
    fonts.removeAll(JdkWarmUp.mainWindowPlatformFonts());
    for (Font font : fonts) {
      JdkWarmUp.rasterizeGlyphs(font, desktopHints, JdkWarmUp.GLYPH_SAMPLE);
    }
    return fonts.size();
  }

  /**
   * Keeps the letters of the current theme's fonts loaded. The JDK holds only the 5 font metrics
   * used last; the others, and through them the strikes with every loaded letter, are soft
   * references the garbage collector drops after about a second without use per free MB of heap.
   * The next paint then read each letter from the font file again on the EDT, hours after the
   * warm-up (Icebase #55eda4fe93bd, #169b3efcc1ff, frostwire/frostwire#1733).
   *
   * <p>Loads no letters itself. Call off the EDT, again after the theme or a font size changes.
   */
  public static void keepUiFonts() {
    try {
      keepUiFonts(UIManager.getDefaults(), JdkWarmUp.glyphTransforms(JdkWarmUp.screenTransform()));
    } catch (Throwable t) {
      LOG.warn("Could not keep the UI fonts: " + t.getMessage(), t);
    }
  }

  static void keepUiFonts(UIDefaults defaults, List<AffineTransform> transforms) {
    prepareBoldLabel(defaults.getFont("Label.font"));
    // What JComponent.getFontMetrics uses: the look and feel's hint, or none.
    Object componentHint = componentHint(defaults);
    List<FontMetrics> metrics = new ArrayList<>();
    for (AffineTransform transform : transforms) {
      for (Font font : keptFonts(defaults)) {
        // Fractional metrics as components ask for them. A Graphics says off, another cache entry.
        metrics.add(
            metrics(
                font, transform, componentHint, RenderingHints.VALUE_FRACTIONALMETRICS_DEFAULT));
      }
      for (Font font : grayscaleFonts(defaults)) {
        metrics.add(
            metrics(
                font,
                transform,
                RenderingHints.VALUE_TEXT_ANTIALIAS_ON,
                RenderingHints.VALUE_FRACTIONALMETRICS_OFF));
      }
    }
    keptMetrics = List.copyOf(metrics);
  }

  private static Object componentHint(UIDefaults defaults) {
    Object hint = defaults.get(RenderingHints.KEY_TEXT_ANTIALIASING);
    return hint == null ? RenderingHints.VALUE_TEXT_ANTIALIAS_OFF : hint;
  }

  // WelcomeWindow's MultiLineLabel derives the skin's label, which need not be Dialog.
  // Measure while the splash is loading, before the much later variant rasterization.
  static void warmUpWelcome(UIDefaults defaults, String text) {
    Font label = defaults.getFont("Label.font");
    if (label == null || ApplicationSettings.INSTALLED.getValue()) {
      return;
    }
    for (AffineTransform transform : JdkWarmUp.glyphTransforms(JdkWarmUp.screenTransform())) {
      metrics(
              label.deriveFont(16f),
              transform,
              componentHint(defaults),
              RenderingHints.VALUE_FRACTIONALMETRICS_DEFAULT)
          .stringWidth(text);
    }
  }

  /**
   * Called on the torrent reader's thread. Lite samples only a few letters per script and only in
   * the first two text fonts. Measure the actual title and bounded width candidates in the metrics
   * Swing will use. Never retain the strings or log a font failure containing them.
   */
  public static void warmUpFileNames(Font titleFont, String title, String[] candidates) {
    try {
      Font table = UIManager.getFont("Table.font");
      for (FontMetrics fm : keptMetrics) {
        if (fm.getFontRenderContext().getFractionalMetricsHint()
            != RenderingHints.VALUE_FRACTIONALMETRICS_DEFAULT) {
          continue;
        }
        if (fm.getFont().equals(titleFont)) {
          measureName(fm, title);
        }
        if (fm.getFont().equals(table)) {
          for (String candidate : candidates) {
            measureName(fm, candidate);
          }
        }
      }
    } catch (RuntimeException | LinkageError ignored) {
      // A font failure must not prevent opening the torrent.
    }
  }

  static void measureName(FontMetrics fm, String name) {
    if (name == null) {
      return;
    }
    // Printable ASCII is already loaded. Bound the work even for pathological torrent paths.
    // Ask for advances directly, without laying out each path or splitting a surrogate pair.
    for (int i = 0; i < Math.min(128, name.length()); ) {
      int cp = name.codePointAt(i);
      if (Character.isSupplementaryCodePoint(cp)) {
        fm.charWidth(cp);
      } else if (cp > '~') {
        // Only the char overload fills FontDesignMetrics' Latin-1 advance cache.
        fm.charWidth((char) cp);
      }
      i += Character.charCount(cp);
    }
  }

  /** The JDK's shared metrics for this font, transform and hints. */
  private static FontMetrics metrics(
      Font font, AffineTransform transform, Object textHint, Object fractionalHint) {
    Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
    try {
      g.transform(transform);
      g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, textHint);
      g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, fractionalHint);
      return g.getFontMetrics(font);
    } finally {
      g.dispose();
    }
  }

  /**
   * Every font the warm-up loads letters of, plus the few on screen in the main window that it does
   * not: the progress bars', the speed graph's (1 and 2 pt smaller) and the I2P badge's.
   */
  static Set<Font> keptFonts(UIDefaults defaults) {
    Set<Font> fonts = uiFonts(defaults);
    fonts.addAll(derivedUiFonts(defaults));
    fonts.addAll(platformFontSizes());
    fonts.addAll(JdkWarmUp.mainWindowPlatformFonts());
    Font progressBar = defaults.getFont("ProgressBar.font");
    if (progressBar != null) {
      fonts.add(progressBar);
    }
    Font label = defaults.getFont("Label.font");
    if (label != null) {
      if (!ApplicationSettings.INSTALLED.getValue()) {
        fonts.add(label.deriveFont(16f));
      }
      float size = label.getSize2D();
      fonts.add(label.deriveFont(Math.max(9f, size - 1f)));
      fonts.add(label.deriveFont(Math.max(9f, size - 2f)));
      fonts.add(label.deriveFont(Font.BOLD, Math.max(9f, size - 2f)));
    }
    Font suggestions = suggestionFont(defaults, OSUtils.isWindows());
    fonts.add(suggestions);
    fonts.add(suggestions.deriveFont(Font.BOLD));
    return fonts;
  }

  /**
   * The fonts painted with grayscale antialiasing whatever the desktop's hint, so with ClearType
   * their letters are not the ones {@link #keptFonts} holds: table cells ({@link
   * #grayscaleTextHints}), the transfer status badges, the speed graph's small text and the I2P
   * badge (Icebase #6be0f5142bab).
   */
  static Set<Font> grayscaleFonts(UIDefaults defaults) {
    Set<Font> fonts = new LinkedHashSet<>();
    Font table = defaults.getFont("Table.font");
    if (table != null) {
      fonts.add(table);
    }
    // Some badges inherit the panel font.
    Font panel = defaults.getFont("Panel.font");
    if (panel != null) {
      fonts.add(panel);
    }
    Font label = defaults.getFont("Label.font");
    if (label != null) {
      fonts.add(label);
      // StatusPill draws the transfer state with grayscale text even under ClearType.
      fonts.add(boldLabelFont(label));
      fonts.add(label.deriveFont(Math.max(9f, label.getSize2D() - 2f)));
    }
    Font button = defaults.getFont("Button.font");
    if (button != null) {
      fonts.add(button.deriveFont(Font.BOLD, Math.max(9f, button.getSize2D() - 2f)));
    }
    return fonts;
  }

  /**
   * Returns a copy of {@code desktopHints} requesting grayscale text antialiasing ({@link
   * RenderingHints#VALUE_TEXT_ANTIALIAS_ON}), or {@code null} when {@code desktopHints} already
   * uses that hint. {@code LimeJTable.paint()} forces this hint on {@code Graphics}, which only
   * renderers calling {@code g.getFontMetrics()} directly see (such as {@code
   * TransferStatusRenderer} and {@code ProgressBarRenderer}), not {@code SynthLabelUI} / {@code
   * SwingUtilities2} paths.
   */
  static Map<Object, Object> grayscaleTextHints(Map<?, ?> desktopHints) {
    if (desktopHints != null
        && RenderingHints.VALUE_TEXT_ANTIALIAS_ON.equals(
            desktopHints.get(RenderingHints.KEY_TEXT_ANTIALIASING))) {
      return null;
    }
    Map<Object, Object> hints =
        desktopHints == null ? new HashMap<>() : new HashMap<>(desktopHints);
    hints.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    return hints;
  }

  /**
   * Rasterizes printable ASCII in {@code Table.font} with {@link
   * RenderingHints#VALUE_TEXT_ANTIALIAS_ON} when {@code desktopHints} uses a different hint (such
   * as Windows ClearType LCD). Returns whether it rasterized.
   */
  static boolean rasterizeGrayscaleTableFont(UIDefaults defaults, Map<?, ?> desktopHints) {
    Font tableFont = defaults.getFont("Table.font");
    if (tableFont == null) {
      return false;
    }
    Map<Object, Object> hints = grayscaleTextHints(desktopHints);
    if (hints == null) {
      return false;
    }
    JdkWarmUp.rasterizeGlyphs(tableFont, hints, JdkWarmUp.GLYPH_SAMPLE);
    return true;
  }

  /**
   * The font {@code SearchField.AutoCompleteList} uses: {@link PlatformFonts#dialog} plain 12 pt on
   * Windows, {@code List.font} elsewhere (falling back to plain 12 pt Dialog if absent).
   */
  static Font suggestionFont(UIDefaults defaults, boolean windows) {
    if (windows) {
      return PlatformFonts.dialog(Font.PLAIN, 12);
    }
    Font listFont = defaults.getFont("List.font");
    return listFont != null ? listFont : PlatformFonts.dialog(Font.PLAIN, 12);
  }

  /**
   * Lays out one short {@link TextLayout} with plain and bold runs in {@code suggestionFont}, as
   * {@code MatchHighlightingCellRenderer} does, so {@code HBShaper} loads the primary plain and
   * bold fonts' OpenType tables before the first suggestion popup. Does not sweep fallback slots or
   * rasterize glyphs; shaping tables of fallback scripts outside the primary font are not touched.
   */
  static TextLayout warmUpSuggestionLayout(Font suggestionFont) {
    AttributedString styled = new AttributedString(SUGGESTION_LAYOUT_SAMPLE);
    styled.addAttribute(TextAttribute.FONT, suggestionFont);
    styled.addAttribute(TextAttribute.FONT, suggestionFont.deriveFont(Font.BOLD), 5, 9);
    return new TextLayout(styled.getIterator(), new FontRenderContext(null, true, true));
  }

  /**
   * Rasterizes printable ASCII in {@code suggestionFont}, plain and bold. {@code
   * MatchHighlightingCellRenderer} measures both for every suggestion, and the first popup read the
   * bold letters from the font file on the EDT (Icebase #859c5f1fa106, frostwire/frostwire#1733).
   * About 25 ms and under 0.6 MB per style on a 4-CPU Windows machine, so Lite runs it too.
   */
  static void rasterizeSuggestionFont(Font suggestionFont, Map<?, ?> desktopHints) {
    JdkWarmUp.rasterizeGlyphs(suggestionFont, desktopHints);
    JdkWarmUp.rasterizeGlyphs(suggestionFont.deriveFont(Font.BOLD), desktopHints);
  }

  /**
   * Clips text with supplementary characters the way Swing clips a table cell
   * (SwingUtilities2.clipString), and asks each UI font whether it can display it and the scripts'
   * sample ({@code ThemeMediator.canDisplayMessage}). A supplementary character no UI font maps
   * makes the JDK's FontResolver open every installed font to see which has supplementary
   * characters (TrueTypeFont.hasSupplementaryChars, CMap.initialize), which the Partial Files
   * dialog's first clipped label did on the EDT (Icebase #f38712501364, #db6adc722046), and
   * checking a message opens deferred composite font slots (Icebase #9b2f277b99e5).
   */
  static void warmUpClipping(UIDefaults defaults) {
    new LineBreakMeasurer(
            new AttributedString(SUPPLEMENTARY_SAMPLE).getIterator(),
            BreakIterator.getCharacterInstance(),
            new FontRenderContext(null, true, true))
        .nextOffset(50);
    Set<Font> fonts = new LinkedHashSet<>(JdkWarmUp.textFonts(defaults));
    fonts.addAll(derivedUiFonts(defaults));
    for (Font font : fonts) {
      font.canDisplayUpTo(SUPPLEMENTARY_SAMPLE);
      font.canDisplayUpTo(JdkWarmUp.SCRIPT_GLYPH_SAMPLE);
    }
  }

  /** What the wizard's language list shows for a locale: its name, in its language. */
  static String languageName(Locale locale) {
    String name = locale.getDisplayName(locale);
    return name.isEmpty()
        ? name
        : name.substring(0, 1).toUpperCase() + name.substring(1).toLowerCase();
  }

  /**
   * Lays out, checks and rasterizes each language name in each font: the setup wizard's list
   * (LanguageFlagFactory.LocaleRenderer) shows every name in its own script, which needs text
   * layout (TextLayout.paragraphInit) and the fallback fonts' strikes (Icebase #0fe29c35f82e,
   * #d96d01bc3b44, #0cc3790765c3).
   */
  static void warmUpLanguageNames(
      List<String> names, Iterable<Font> fonts, Map<?, ?> desktopHints) {
    FontRenderContext frc = new FontRenderContext(null, true, true);
    String all = String.join(" ", names);
    for (Font font : fonts) {
      for (String name : names) {
        if (!name.isEmpty()) {
          new TextLayout(name, font, frc);
        }
        font.canDisplayUpTo(name);
      }
      JdkWarmUp.rasterizeGlyphs(font, desktopHints, all);
    }
  }

  /** The wizard's list fonts: the list's, the label's and the picker's. */
  static Set<Font> languageListFonts(UIDefaults defaults) {
    Set<Font> fonts = new LinkedHashSet<>();
    for (String key : new String[] {"List.font", "Label.font"}) {
      Font font = defaults.getFont(key);
      if (font != null) {
        fonts.add(font);
      }
    }
    fonts.add(LanguageUtils.LANGUAGE_PICKER_FONT);
    return fonts;
  }

  /**
   * The wizard's language names on a first run (nothing installed yet), none otherwise: it is the
   * only time the list shows, so later launches skip the work.
   */
  static List<String> languageNamesOnFirstRun() {
    if (ApplicationSettings.INSTALLED.getValue()) {
      return List.of();
    }
    LanguageUtils.preloadLocales();
    List<String> names = new ArrayList<>();
    for (Locale locale : LanguageUtils.getLocales(null)) {
      names.add(languageName(locale));
    }
    return names;
  }

  private static Set<Font> uiFonts(UIDefaults defaults) {
    Set<Font> fonts = new LinkedHashSet<>(JdkWarmUp.textFonts(defaults));
    for (String key : EXTRA_FONT_KEYS) {
      Font font = defaults.getFont(key);
      if (font != null) {
        fonts.add(font);
      }
    }
    return fonts;
  }
}
