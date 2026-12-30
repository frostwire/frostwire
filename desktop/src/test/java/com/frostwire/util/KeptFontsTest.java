/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.gui.theme.PlatformFonts;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsDevice;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import javax.swing.JLabel;
import javax.swing.UIDefaults;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

/**
 * The garbage collector dropped the loaded letters of fonts not used for a while, and the next
 * paint read them from the font file again on the EDT (Icebase #55eda4fe93bd,
 * frostwire/frostwire#1733). {@link Fixture} runs in a child JVM whose garbage collector clears
 * every soft reference, as a long idle time does, and checks the metrics real components get.
 */
class KeptFontsTest {

  @Test
  void theGarbageCollectorDropsTheMetricsOfIdleFonts() throws Exception {
    assertEquals("kept 0 of 24", runFixture("unkept"), "the setup no longer reproduces the drop");
  }

  @Test
  void keptUiFontsKeepTheMetricsComponentsUse() throws Exception {
    assertEquals("kept 24 of 24", runFixture("kept"));
  }

  /** The I2P badge, status badges and speed graph force grayscale text (Icebase #6be0f5142bab). */
  @Test
  void keptUiFontsKeepTheMetricsGrayscaleTextIsPaintedWith() throws Exception {
    assertEquals("kept 15 of 15", runFixture("painted"));
  }

  @Test
  void anotherThemeLetsThePreviousThemesFontsGo() throws Exception {
    assertEquals("kept 0 of 6", runFixture("replaced"));
  }

  @Test
  void theFontsAreKeptAtStartupAndAfterTheThemeOrTableFontChanges() throws Exception {
    String warmUp = Files.readString(Path.of("src/main/java/com/frostwire/util/JdkWarmUp.java"));
    int kept = warmUp.indexOf("FontWarmUps.keepUiFonts();");
    int start = warmUp.indexOf("private static void warmUp(Supplier<String> earlyWindowText)");
    assertTrue(start > 0 && kept > start, "not kept by warmUp, which Lite runs too");
    assertTrue(kept < warmUp.indexOf("FontWarmUps.rasterizeVariants("), "kept too late");
    String theme =
        Files.readString(Path.of("src/main/java/com/frostwire/gui/theme/ThemeMediator.java"));
    String call = "BackgroundQueuedExecutorService.schedule(FontWarmUps::keepUiFonts);";
    assertTrue(methodSource(theme, "private static void applyTheme(").contains(call), "theme");
    assertTrue(
        methodSource(theme, "public static void modifyTablesFont(").contains(call),
        "table font size");
  }

  private static String methodSource(String source, String signature) {
    int start = source.indexOf(signature);
    assertTrue(start >= 0, signature + " not found");
    return source.substring(start, source.indexOf("\n  }\n", start));
  }

  private static String runFixture(String mode) throws Exception {
    Process fixture =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Djava.awt.headless=true",
                "-Duser.home=" + System.getProperty("user.home"),
                "-XX:SoftRefLRUPolicyMSPerMB=0",
                "-cp",
                System.getProperty("java.class.path"),
                Fixture.class.getName(),
                mode)
            .redirectErrorStream(true)
            .start();
    String log = new String(fixture.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
    assertTrue(fixture.waitFor(120, TimeUnit.SECONDS), "fixture timed out");
    assertEquals(0, fixture.exitValue(), log);
    return log.lines().filter(line -> line.startsWith("kept ")).findFirst().orElse(log);
  }

  /** Runs in a fresh JVM: prints how many components still get the metrics they had. */
  static final class Fixture {
    private static final List<AffineTransform> TRANSFORMS =
        List.of(
            new AffineTransform(),
            AffineTransform.getScaleInstance(1.25, 1.25),
            AffineTransform.getScaleInstance(1.5, 1.5));

    public static void main(String[] args) {
      if ("replaced".equals(args[0])) {
        // A size no FrostWire font has, so only the first theme's defaults ask for it.
        UIDefaults previous = theme(41);
        FontWarmUps.keepUiFonts(previous, TRANSFORMS);
        Map<JLabel, WeakReference<FontMetrics>> before =
            measured(List.of(previous.getFont("Label.font"), previous.getFont("Table.font")));
        if (countKept(before) != before.size()) {
          throw new AssertionError("the first theme's fonts were not kept");
        }
        FontWarmUps.keepUiFonts(theme(12), TRANSFORMS);
        printKept(before);
        return;
      }
      if ("painted".equals(args[0])) {
        UIDefaults defaults = theme(12);
        FontWarmUps.keepUiFonts(defaults, TRANSFORMS);
        printGrayscaleKept(defaults);
        return;
      }
      UIDefaults defaults = theme(12);
      if ("kept".equals(args[0])) {
        FontWarmUps.keepUiFonts(defaults, TRANSFORMS);
      }
      printKept(
          measured(
              List.of(
                  defaults.getFont("Label.font"),
                  defaults.getFont("Table.font"),
                  defaults.getFont("Label.font").deriveFont(Font.BOLD),
                  defaults.getFont("Label.font").deriveFont(Font.BOLD, 15f),
                  PlatformFonts.sansSerif(Font.PLAIN, 12),
                  PlatformFonts.sansSerif(Font.BOLD, 12),
                  PlatformFonts.searchField(defaults.getFont("TextField.font")),
                  PlatformFonts.dialog(Font.BOLD, 18))));
    }

    /** ClearType, as Windows; components read the hint from the UI defaults. */
    private static UIDefaults theme(int size) {
      UIManager.put(
          RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_LCD_HRGB);
      UIManager.put("Label.font", new Font(Font.DIALOG, Font.PLAIN, size));
      UIManager.put("Table.font", new Font(Font.DIALOG, Font.PLAIN, size + 1));
      UIManager.put("Button.font", new Font(Font.DIALOG, Font.PLAIN, size));
      UIManager.put("TextField.font", new Font(Font.DIALOG, Font.PLAIN, size));
      return UIManager.getDefaults();
    }

    private static Map<JLabel, WeakReference<FontMetrics>> measured(List<Font> fonts) {
      Map<JLabel, WeakReference<FontMetrics>> metrics = new LinkedHashMap<>();
      for (AffineTransform transform : TRANSFORMS) {
        for (Font font : fonts) {
          JLabel label = labelOnScreen(font, transform);
          metrics.put(label, new WeakReference<>(label.getFontMetrics(font)));
        }
      }
      return metrics;
    }

    private static void printKept(Map<JLabel, WeakReference<FontMetrics>> before) {
      System.out.println("kept " + countKept(before) + " of " + before.size());
    }

    /** What {@code g2.getFontMetrics()} gives a component that turned grayscale text on. */
    private static void printGrayscaleKept(UIDefaults defaults) {
      Font label = defaults.getFont("Label.font");
      List<Font> fonts =
          List.of(
              defaults.getFont("Table.font"),
              label,
              label.deriveFont(Font.BOLD), // StatusPill paints the transfer state in bold.
              label.deriveFont(10f),
              defaults.getFont("Button.font").deriveFont(Font.BOLD, 10f));
      List<WeakReference<FontMetrics>> before = new ArrayList<>();
      for (AffineTransform transform : TRANSFORMS) {
        for (Font font : fonts) {
          before.add(new WeakReference<>(painted(font, transform)));
        }
      }
      countKept(Map.of());
      int kept = 0;
      int i = 0;
      for (AffineTransform transform : TRANSFORMS) {
        for (Font font : fonts) {
          FontMetrics metrics = before.get(i++).get();
          if (metrics != null && metrics == painted(font, transform)) {
            kept++;
          }
        }
      }
      System.out.println("kept " + kept + " of " + before.size());
    }

    private static FontMetrics painted(Font font, AffineTransform transform) {
      Graphics2D g = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
      try {
        g.transform(transform);
        g.setRenderingHint(
            RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setFont(font);
        return g.getFontMetrics();
      } finally {
        g.dispose();
      }
    }

    private static int countKept(Map<JLabel, WeakReference<FontMetrics>> before) {
      // The JDK itself holds the 5 metrics used last.
      for (int size = 60; size < 66; size++) {
        new JLabel().getFontMetrics(new Font(Font.SERIF, Font.PLAIN, size));
      }
      System.gc();
      System.gc();
      int kept = 0;
      for (Map.Entry<JLabel, WeakReference<FontMetrics>> entry : before.entrySet()) {
        FontMetrics metrics = entry.getValue().get();
        JLabel label = entry.getKey();
        if (metrics != null && metrics == label.getFontMetrics(label.getFont())) {
          kept++;
        }
      }
      return kept;
    }

    private static JLabel labelOnScreen(Font font, AffineTransform transform) {
      JLabel label =
          new JLabel() {
            @Override
            public GraphicsConfiguration getGraphicsConfiguration() {
              return new ScaledScreen(transform);
            }
          };
      label.setFont(font);
      return label;
    }
  }

  /** A display at the given scale. */
  private static final class ScaledScreen extends GraphicsConfiguration {
    private final AffineTransform transform;

    ScaledScreen(AffineTransform transform) {
      this.transform = transform;
    }

    @Override
    public AffineTransform getDefaultTransform() {
      return new AffineTransform(transform);
    }

    @Override
    public AffineTransform getNormalizingTransform() {
      return new AffineTransform();
    }

    @Override
    public GraphicsDevice getDevice() {
      return null;
    }

    @Override
    public ColorModel getColorModel() {
      return ColorModel.getRGBdefault();
    }

    @Override
    public ColorModel getColorModel(int transparency) {
      return ColorModel.getRGBdefault();
    }

    @Override
    public Rectangle getBounds() {
      return new Rectangle(1920, 1080);
    }
  }
}
