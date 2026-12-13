/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import com.frostwire.transfers.speed.SpeedWindow;
import com.limegroup.gnutella.gui.I18n;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

/**
 * The pure math of {@link SpeedGraph}: mapping times and speeds to pixels of the plot area and
 * back, building the line and area paths of a {@link SpeedWindow} (broken at gaps), the scale top,
 * where the hover box goes and the "12 min ago" text. No painting, so it is unit tested.
 */
final class SpeedGraphGeometry {
  private final Rectangle plot;
  private final long startMillis;
  private final long endMillis;
  private final double maxValue;

  /**
   * @param plot the plot area in component pixels
   * @param startMillis time at the left edge
   * @param endMillis time at the right edge, after the start
   * @param maxValue speed at the top edge, positive
   */
  SpeedGraphGeometry(Rectangle plot, long startMillis, long endMillis, double maxValue) {
    this.plot = new Rectangle(plot);
    this.startMillis = startMillis;
    this.endMillis = Math.max(startMillis + 1, endMillis);
    this.maxValue = maxValue > 0 ? maxValue : 1;
  }

  Rectangle plot() {
    return new Rectangle(plot);
  }

  long startMillis() {
    return startMillis;
  }

  long endMillis() {
    return endMillis;
  }

  double maxValue() {
    return maxValue;
  }

  /** Horizontal pixel of a time; times outside the window fall outside the plot. */
  double x(long timeMillis) {
    double fraction = (timeMillis - startMillis) / (double) (endMillis - startMillis);
    return plot.x + fraction * plot.width;
  }

  /** Vertical pixel of a speed, clamped to the plot: 0 at the bottom edge, the max at the top. */
  double y(double bytesPerSecond) {
    double v = Math.max(0, Math.min(maxValue, bytesPerSecond));
    return plot.y + plot.height - (v / maxValue) * plot.height;
  }

  /** Time under a horizontal pixel. */
  long timeAt(int x) {
    double fraction = (x - plot.x) / (double) Math.max(1, plot.width);
    return startMillis + Math.round(fraction * (endMillis - startMillis));
  }

  /** Where a pixel is across the plot, 0 (left edge) to 1 (right edge), clamped. */
  double fractionAt(int x) {
    double fraction = (x - plot.x) / (double) Math.max(1, plot.width);
    return Math.max(0, Math.min(1, fraction));
  }

  /** Where a point of the window is drawn: the middle of the time it covers. */
  static long pointTime(SpeedWindow window, int i) {
    return window.timeMillis(i) + window.pointMillis() / 2;
  }

  /**
   * The polylines of one series, one per run of measured points: a gap breaks the line.
   *
   * @param download true for the download series, false for upload
   * @param peak true for the peaks, false for the averages
   */
  List<Path2D> lines(SpeedWindow window, boolean download, boolean peak) {
    List<Path2D> lines = new ArrayList<>();
    Path2D current = null;
    for (int i = 0; i < window.size(); i++) {
      if (!window.hasData(i)) {
        current = null;
        continue;
      }
      double px = x(pointTime(window, i));
      double py = y(value(window, i, download, peak));
      if (current == null) {
        current = new Path2D.Double();
        current.moveTo(px, py);
        lines.add(current);
      } else {
        current.lineTo(px, py);
      }
    }
    return lines;
  }

  /** The filled areas under one series, closed down to the bottom edge, one per run of points. */
  List<Path2D> areas(SpeedWindow window, boolean download) {
    List<Path2D> areas = new ArrayList<>();
    double bottom = plot.y + plot.height;
    int runStart = -1;
    for (int i = 0; i <= window.size(); i++) {
      boolean measured = i < window.size() && window.hasData(i);
      if (measured && runStart < 0) {
        runStart = i;
      } else if (!measured && runStart >= 0) {
        Path2D area = new Path2D.Double();
        area.moveTo(x(pointTime(window, runStart)), bottom);
        for (int k = runStart; k < i; k++) {
          area.lineTo(x(pointTime(window, k)), y(value(window, k, download, false)));
        }
        area.lineTo(x(pointTime(window, i - 1)), bottom);
        area.closePath();
        areas.add(area);
        runStart = -1;
      }
    }
    return areas;
  }

  /**
   * The bands between the average and the peak of one series, one per run of points: the faint band
   * that shows how bursty each sample was.
   */
  List<Path2D> peakBands(SpeedWindow window, boolean download) {
    List<Path2D> bands = new ArrayList<>();
    int runStart = -1;
    for (int i = 0; i <= window.size(); i++) {
      boolean measured = i < window.size() && window.hasData(i);
      if (measured && runStart < 0) {
        runStart = i;
      } else if (!measured && runStart >= 0) {
        Path2D band = new Path2D.Double();
        for (int k = runStart; k < i; k++) {
          double px = x(pointTime(window, k));
          double py = y(value(window, k, download, true));
          if (k == runStart) {
            band.moveTo(px, py);
          } else {
            band.lineTo(px, py);
          }
        }
        for (int k = i - 1; k >= runStart; k--) {
          band.lineTo(x(pointTime(window, k)), y(value(window, k, download, false)));
        }
        band.closePath();
        bands.add(band);
        runStart = -1;
      }
    }
    return bands;
  }

  private static int value(SpeedWindow w, int i, boolean download, boolean peak) {
    if (download) {
      return peak ? w.peakDown(i) : w.down(i);
    }
    return peak ? w.peakUp(i) : w.up(i);
  }

  /**
   * The largest speed the scale must fit: the window's highest peak, and a speed limit too when it
   * is not so far above the data that it would flatten it (at most 4 times the peak).
   *
   * @param dataMax the window's highest value
   * @param downLimit the download limit in bytes per second, 0 or less for none
   * @param upLimit the upload limit, 0 or less for none
   */
  static double scaleMax(double dataMax, long downLimit, long upLimit) {
    double max = Math.max(0, dataMax);
    for (long limit : new long[] {downLimit, upLimit}) {
      if (limit > 0 && (max <= 0 || limit <= 4 * max)) {
        max = Math.max(max, limit);
      }
    }
    return max;
  }

  /**
   * Left edge of a hover box of a given width next to the pointer: to its right, or to its left
   * when it would leave the plot, and never past the plot's left edge.
   */
  static int hoverBoxX(int pointerX, int boxWidth, Rectangle plot) {
    int gap = 12;
    int x = pointerX + gap;
    if (x + boxWidth > plot.x + plot.width) {
      x = pointerX - gap - boxWidth;
    }
    return Math.max(plot.x, x);
  }

  /**
   * How long ago a time was, in the largest whole unit that fits: "45 s ago", "12 min ago", "5 h
   * ago", "3 d ago". A future or present time reads "0 s ago".
   */
  static String ago(long ageMillis) {
    long seconds = Math.max(0, ageMillis / 1000);
    if (seconds < 60) {
      return I18n.tr("{0} s ago", seconds);
    }
    long minutes = seconds / 60;
    if (minutes < 60) {
      return I18n.tr("{0} min ago", minutes);
    }
    long hours = minutes / 60;
    if (hours < 48) {
      return I18n.tr("{0} h ago", hours);
    }
    return I18n.tr("{0} d ago", hours / 24);
  }

  /** Whether a color is dark, so the graph picks its dark theme colors. */
  static boolean isDark(Color background) {
    if (background == null) {
      return false;
    }
    double luminance =
        0.2126 * background.getRed()
            + 0.7152 * background.getGreen()
            + 0.0722 * background.getBlue();
    return luminance < 128;
  }
}
