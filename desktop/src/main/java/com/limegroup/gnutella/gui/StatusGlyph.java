/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.limegroup.gnutella.gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.EventQueue;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.BufferedImage;
import javax.swing.Icon;

/**
 * The status bar's indicator icons: original 16-unit line glyphs, each in a light-theme and a
 * dark-theme color, rasterized at 1x and 2x so high-DPI screens get sharp edges.
 *
 * <p>Nothing is drawn when the class loads. {@link #rasterize()} draws every variant once, off the
 * EDT, and caches them; the status bar keeps its preloaded theme images until the result reaches
 * it.
 */
enum StatusGlyph {
  CONNECTED(0x007C64, 0x55DAB3),
  DISCONNECTED(0xB74651, 0xFF9299),
  DOWNLOAD(0x236597, 0x80D5F7),
  UPLOAD(0x007C64, 0x55DAB3),
  SEEDING(0x007C64, 0x55DAB3),
  NOT_SEEDING(0x6B7782, 0xA9B4BE),
  FIREWALLED(0xA86400, 0xFFC266),
  NOT_FIREWALLED(0x007C64, 0x55DAB3);

  /** Logical size in pixels, the size of the theme images these glyphs replace. */
  static final int SIZE = 16;

  private final int lightRgb;
  private final int darkRgb;

  StatusGlyph(int lightRgb, int darkRgb) {
    this.lightRgb = lightRgb;
    this.darkRgb = darkRgb;
  }

  /** Every variant once drawn, see {@link #rasterize()}; guarded by the class lock. */
  private static Icon[][] drawn;

  /**
   * Draws every glyph for both themes the first time it is called and returns the same icons from
   * then on, so a theme switch or a second status bar never draws them again. Never on the EDT.
   *
   * @return icons indexed by {@code [dark ? 1 : 0][glyph.ordinal()]}, shared: do not modify
   * @throws IllegalStateException on the EDT
   */
  static synchronized Icon[][] rasterize() {
    if (EventQueue.isDispatchThread()) {
      throw new IllegalStateException("Draw the status bar glyphs off the EDT");
    }
    if (drawn == null) {
      drawn = draw();
    }
    return drawn;
  }

  private static Icon[][] draw() {
    StatusGlyph[] glyphs = values();
    Icon[][] icons = new Icon[2][glyphs.length];
    for (StatusGlyph glyph : glyphs) {
      icons[0][glyph.ordinal()] = glyph.raster(glyph.lightRgb);
      icons[1][glyph.ordinal()] = glyph.raster(glyph.darkRgb);
    }
    return icons;
  }

  /** The color this glyph is drawn in for the given theme, as 0xRRGGBB. */
  int rgb(boolean dark) {
    return dark ? darkRgb : lightRgb;
  }

  private Icon raster(int rgb) {
    return new Raster(new BaseMultiResolutionImage(render(SIZE, rgb), render(2 * SIZE, rgb)));
  }

  private record Raster(Image image) implements Icon {
    public int getIconWidth() {
      return SIZE;
    }

    public int getIconHeight() {
      return SIZE;
    }

    public void paintIcon(Component c, Graphics g, int x, int y) {
      g.drawImage(image, x, y, SIZE, SIZE, null);
    }
  }

  BufferedImage render(int pixels, int rgb) {
    BufferedImage img = new BufferedImage(pixels, pixels, BufferedImage.TYPE_INT_ARGB_PRE);
    Graphics2D g = img.createGraphics();
    try {
      g.scale(pixels / (double) SIZE, pixels / (double) SIZE);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      g.setColor(new Color(rgb));
      g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      switch (this) {
        case CONNECTED -> {
          for (int i = 0; i < 4; i++) g.fill(bar(i));
        }
        case DISCONNECTED -> {
          g.fill(bar(0));
          g.setStroke(new BasicStroke(1f));
          for (int i = 1; i < 4; i++) g.draw(bar(i));
          g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
          line(g, 1.5, 1.5, 5.5, 5.5);
          line(g, 5.5, 1.5, 1.5, 5.5);
        }
        case DOWNLOAD -> {
          line(g, 8, 2, 8, 10.5);
          line(g, 4.5, 7, 8, 10.5, 11.5, 7);
          line(g, 3, 14, 13, 14);
        }
        case UPLOAD -> {
          line(g, 8, 10.5, 8, 2);
          line(g, 4.5, 5.5, 8, 2, 11.5, 5.5);
          line(g, 3, 14, 13, 14);
        }
        case SEEDING -> {
          sprout(g, true);
        }
        case NOT_SEEDING -> {
          sprout(g, false);
          line(g, 2, 2, 14, 14);
        }
        case FIREWALLED -> {
          g.draw(shield());
          line(g, 8, 4.5, 8, 8.5);
          g.fill(new Ellipse2D.Double(7.1, 10.1, 1.8, 1.8));
        }
        case NOT_FIREWALLED -> {
          g.draw(shield());
          line(g, 5.2, 8.2, 7.2, 10.2, 10.8, 6.2);
        }
      }
    } finally {
      g.dispose();
    }
    return img;
  }

  /** Signal-strength bar {@code index} (0 shortest), standing on the glyph's baseline. */
  private static RoundRectangle2D bar(int index) {
    double height = 3 + 3.5 * index;
    return new RoundRectangle2D.Double(1.5 + 3.5 * index, 14.5 - height, 2.5, height, 1, 1);
  }

  private static Path2D shield() {
    Path2D shield = new Path2D.Double();
    shield.moveTo(8, 1.5);
    shield.lineTo(13.5, 3.5);
    shield.lineTo(13.5, 8);
    shield.quadTo(13.5, 12.5, 8, 14.5);
    shield.quadTo(2.5, 12.5, 2.5, 8);
    shield.lineTo(2.5, 3.5);
    shield.closePath();
    return shield;
  }

  /** A seedling: stem, two leaves and ground; filled leaves when {@code growing}. */
  private static void sprout(Graphics2D g, boolean growing) {
    line(g, 8, 14, 8, 6.5);
    line(g, 4, 14, 12, 14);
    for (Path2D leaf : new Path2D[] {leaf(8, 10, -4.5), leaf(8, 7.5, 4.5)}) {
      if (growing) g.fill(leaf);
      g.draw(leaf);
    }
  }

  /** A leaf from the stem at ({@code x}, {@code y}) reaching {@code reach} units sideways. */
  private static Path2D leaf(double x, double y, double reach) {
    Path2D leaf = new Path2D.Double();
    leaf.moveTo(x, y);
    leaf.quadTo(x + reach, y, x + reach, y - 4.5);
    leaf.quadTo(x, y - 4.5, x, y);
    leaf.closePath();
    return leaf;
  }

  private static void line(Graphics2D g, double... points) {
    Path2D line = new Path2D.Double();
    line.moveTo(points[0], points[1]);
    for (int i = 2; i < points.length; i += 2) line.lineTo(points[i], points[i + 1]);
    g.draw(line);
  }
}
