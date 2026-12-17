/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import javax.swing.Icon;
import org.junit.jupiter.api.Test;

/** The status bar glyphs: drawn once per theme, at 1x and 2x, each one distinct and in color. */
class StatusGlyphTest {

  @Test
  void everyGlyphHasALightAndADarkIconOfTheStatusIconSize() {
    Icon[][] icons = StatusGlyph.rasterize();
    assertEquals(2, icons.length);
    for (Icon[] theme : icons) {
      assertEquals(StatusGlyph.values().length, theme.length);
      for (Icon icon : theme) {
        assertNotNull(icon);
        assertEquals(StatusGlyph.SIZE, icon.getIconWidth());
        assertEquals(StatusGlyph.SIZE, icon.getIconHeight());
      }
    }
    assertNotSame(icons[0][0], icons[1][0]);
  }

  @Test
  void anIconPaintsItsGlyph() {
    Icon icon = StatusGlyph.rasterize()[0][StatusGlyph.DOWNLOAD.ordinal()];
    BufferedImage target =
        new BufferedImage(StatusGlyph.SIZE, StatusGlyph.SIZE, BufferedImage.TYPE_INT_ARGB);
    Graphics2D g = target.createGraphics();
    try {
      icon.paintIcon(null, g, 0, 0);
    } finally {
      g.dispose();
    }
    assertTrue(paintedPixels(target) > 0, "the icon painted nothing");
  }

  /**
   * Each theme's variant is drawn in that theme's color: the most opaque pixel of the 2x image,
   * where a stroke is three pixels wide, has it (within the rounding of premultiplied alpha).
   */
  @Test
  void eachThemeVariantIsDrawnInItsColor() {
    for (StatusGlyph glyph : StatusGlyph.values()) {
      for (boolean dark : new boolean[] {false, true}) {
        int rgb = glyph.rgb(dark);
        int drawn = mostOpaquePixel(glyph.render(2 * StatusGlyph.SIZE, rgb));
        for (int shift = 0; shift <= 16; shift += 8) {
          int expected = (rgb >> shift) & 0xFF;
          int actual = (drawn >> shift) & 0xFF;
          assertTrue(
              Math.abs(expected - actual) <= 3,
              glyph + (dark ? " dark" : " light") + ": " + Integer.toHexString(drawn));
        }
      }
      assertNotEquals(glyph.rgb(false), glyph.rgb(true), glyph + " has one color for both themes");
    }
  }

  /** The 2x variant is drawn at twice the resolution, over about four times the pixels. */
  @Test
  void theHighDpiVariantIsDrawnAtTwiceTheResolution() {
    for (StatusGlyph glyph : StatusGlyph.values()) {
      int rgb = glyph.rgb(false);
      BufferedImage single = glyph.render(StatusGlyph.SIZE, rgb);
      BufferedImage twice = glyph.render(2 * StatusGlyph.SIZE, rgb);
      assertEquals(2 * StatusGlyph.SIZE, twice.getWidth());
      assertEquals(2 * StatusGlyph.SIZE, twice.getHeight());
      int painted = paintedPixels(single);
      assertTrue(painted > 0, glyph + " painted nothing");
      assertTrue(paintedPixels(twice) > 2 * painted, glyph + " is not drawn at 2x");
    }
  }

  /** States that share a color (connected, upload, seeding, no firewall) must differ in shape. */
  @Test
  void everyGlyphHasItsOwnShape() {
    StatusGlyph[] glyphs = StatusGlyph.values();
    int[][] alphas = new int[glyphs.length][];
    for (StatusGlyph glyph : glyphs) {
      alphas[glyph.ordinal()] = alphaMask(glyph.render(StatusGlyph.SIZE, 0x000000));
    }
    for (int a = 0; a < glyphs.length; a++) {
      for (int b = a + 1; b < glyphs.length; b++) {
        assertFalse(Arrays.equals(alphas[a], alphas[b]), glyphs[a] + " looks like " + glyphs[b]);
      }
    }
  }

  private static int paintedPixels(BufferedImage image) {
    int painted = 0;
    for (int alpha : alphaMask(image)) {
      if (alpha > 0) painted++;
    }
    return painted;
  }

  private static int[] alphaMask(BufferedImage image) {
    int[] argb = image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    for (int i = 0; i < argb.length; i++) argb[i] >>>= 24;
    return argb;
  }

  private static int mostOpaquePixel(BufferedImage image) {
    int best = 0;
    for (int argb :
        image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) {
      if ((argb >>> 24) > (best >>> 24)) best = argb;
    }
    return best;
  }
}
