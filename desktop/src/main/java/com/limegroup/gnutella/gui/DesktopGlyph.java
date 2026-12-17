package com.limegroup.gnutella.gui;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BaseMultiResolutionImage;
import java.awt.image.BufferedImage;
import javax.swing.Icon;

/** Original 24-unit line icons. Rasterize once on the startup thread, never while painting. */
enum DesktopGlyph {
  SEARCH,
  TRANSFERS,
  LIBRARY,
  RESUME,
  PAUSE,
  RETRY,
  FOLDER,
  REMOVE,
  LAUNCH,
  SEND,
  CLEAR,
  DOWNLOAD,
  DETAILS,
  STOP;

  private final Icon[] navigation = new Icon[2];
  private final Icon[] toolbar = new Icon[6];

  static {
    for (DesktopGlyph glyph : values()) {
      if (glyph == SEARCH || glyph == TRANSFERS || glyph == LIBRARY) {
        glyph.navigation[0] = glyph.raster(24, 0xE4F2FF);
        glyph.navigation[1] = glyph.raster(24, 0x77DFFF);
      }
      if (glyph != SEARCH && glyph != TRANSFERS) {
        int[] colors =
            switch (glyph) {
              case RESUME, LAUNCH, DOWNLOAD -> new int[] {0x007C64, 0x55DAB3};
              case REMOVE, STOP -> new int[] {0xB74651, 0xFF9299};
              default -> new int[] {0x236597, 0x80D5F7};
            };
        for (int i = 0; i < 6; i++) {
          glyph.toolbar[i] = glyph.raster(i < 3 ? 16 : 24, i % 3 == 2 ? 0x86939E : colors[i % 3]);
        }
      }
    }
  }

  static void preload() {
    // Invoking this method initializes the enum, including its image variants.
  }

  Icon navigation(boolean active) {
    return navigation[active ? 1 : 0];
  }

  Icon toolbar(boolean small, boolean dark, boolean disabled) {
    return toolbar[(small ? 0 : 3) + (disabled ? 2 : dark ? 1 : 0)];
  }

  static DesktopGlyph transferAction(String key) {
    if (key == null) return null;
    return switch (key) {
      case "DOWNLOAD_FILE_MORE_SOURCES" -> RESUME;
      case "DOWNLOAD_PAUSE" -> PAUSE;
      case "MAGNET" -> RETRY;
      case "DOWNLOAD_SHOW_IN_LIBRARY" -> LIBRARY;
      case "LIBRARY_EXPLORE" -> FOLDER;
      case "DOWNLOAD_KILL" -> REMOVE;
      case "DOWNLOAD_CLEAR_INACTIVE" -> CLEAR;
      default -> null;
    };
  }

  static DesktopGlyph libraryAction(String key) {
    if (key == null) return null;
    return switch (key) {
      case "LIBRARY_LAUNCH" -> LAUNCH;
      case "LIBRARY_EXPLORE" -> FOLDER;
      case "LIBRARY_SEND" -> SEND;
      case "LIBRARY_DELETE" -> REMOVE;
      default -> null;
    };
  }

  static DesktopGlyph searchAction(String key) {
    if (key == null) return null;
    return switch (key) {
      case "SEARCH_DOWNLOAD" -> DOWNLOAD;
      case "TORRENT_DETAILS" -> DETAILS;
      case "SEARCH_STOP" -> STOP;
      default -> null;
    };
  }

  private Icon raster(int size, int rgb) {
    return new Raster(size, new BaseMultiResolutionImage(render(size, rgb), render(2 * size, rgb)));
  }

  private record Raster(int size, Image image) implements Icon {
    public int getIconWidth() {
      return size;
    }

    public int getIconHeight() {
      return size;
    }

    public void paintIcon(Component c, Graphics g, int x, int y) {
      g.drawImage(image, x, y, size, size, null);
    }
  }

  private BufferedImage render(int size, int rgb) {
    BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB_PRE);
    Graphics2D g = img.createGraphics();
    try {
      g.scale(size / 24d, size / 24d);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
      g.setColor(new Color(rgb));
      g.setStroke(new BasicStroke(2, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      switch (this) {
        case SEARCH -> {
          g.drawOval(3, 3, 14, 14);
          g.drawLine(15, 15, 21, 21);
        }
        case TRANSFERS -> {
          line(g, 2, 14, 7, 19, 12, 14);
          g.drawLine(7, 4, 7, 19);
          line(g, 12, 10, 17, 5, 22, 10);
          g.drawLine(17, 5, 17, 20);
        }
        case LIBRARY -> {
          g.drawRoundRect(3, 4, 4, 16, 1, 1);
          g.drawRoundRect(10, 4, 3, 16, 1, 1);
          line(g, 16, 6, 19, 5, 22, 19, 19, 20, 16, 6);
        }
        case RESUME -> {
          g.drawOval(2, 2, 20, 20);
          g.fillPolygon(new int[] {10, 17, 10}, new int[] {7, 12, 17}, 3);
        }
        case PAUSE -> {
          g.drawOval(2, 2, 20, 20);
          g.drawLine(10, 8, 10, 16);
          g.drawLine(14, 8, 14, 16);
        }
        case RETRY -> {
          g.draw(new Arc2D.Double(3, 3, 18, 18, 140, 310, Arc2D.OPEN));
          line(g, 3, 2, 3, 8, 9, 8);
        }
        case LAUNCH -> {
          line(g, 10, 5, 4, 5, 4, 20, 19, 20, 19, 14);
          line(g, 13, 4, 20, 4, 20, 11);
          g.drawLine(10, 14, 20, 4);
        }
        case SEND -> {
          line(g, 3, 11, 21, 3, 14, 21, 11, 13, 3, 11);
          g.drawLine(11, 13, 21, 3);
        }
        case FOLDER -> {
          line(g, 2, 18, 2, 5, 9, 5, 11, 7, 20, 7, 20, 10);
          line(g, 2, 19, 5, 10, 22, 10, 19, 19, 2, 19);
        }
        case REMOVE -> {
          line(g, 3, 6, 21, 6);
          line(g, 9, 6, 9, 3, 15, 3, 15, 6);
          line(g, 5, 6, 6, 21, 18, 21, 19, 6);
          g.drawLine(10, 10, 10, 17);
          g.drawLine(14, 10, 14, 17);
        }
        case CLEAR -> {
          line(g, 3, 5, 20, 5);
          line(g, 3, 11, 13, 11);
          line(g, 3, 17, 9, 17);
          line(g, 13, 17, 16, 20, 22, 13);
        }
        case DOWNLOAD -> {
          g.drawLine(12, 3, 12, 15);
          line(g, 7, 10, 12, 15, 17, 10);
          line(g, 4, 16, 4, 20, 20, 20, 20, 16);
        }
        case DETAILS -> {
          g.drawOval(2, 2, 20, 20);
          g.drawLine(12, 11, 12, 17);
          g.fill(new Ellipse2D.Float(10.75f, 6.25f, 2.5f, 2.5f));
        }
        case STOP -> {
          g.drawOval(2, 2, 20, 20);
          g.fillRoundRect(8, 8, 8, 8, 2, 2);
        }
      }
    } finally {
      g.dispose();
    }
    return img;
  }

  private static void line(Graphics2D g, int... points) {
    Path2D line = new Path2D.Float();
    line.moveTo(points[0], points[1]);
    for (int i = 2; i < points.length; i += 2) line.lineTo(points[i], points[i + 1]);
    g.draw(line);
  }
}
