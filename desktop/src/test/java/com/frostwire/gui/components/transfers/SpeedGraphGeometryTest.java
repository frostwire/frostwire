/*
 *     Created by Angel Leon (@gubatron)
 *     Copyright (c) 2011-2026, FrostWire(R). All rights reserved.
 *
 *     Licensed under GPL v3. See LICENSE file.
 */

package com.frostwire.gui.components.transfers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.frostwire.transfers.TransferState;
import com.frostwire.transfers.speed.SpeedUnits;
import com.frostwire.transfers.speed.SpeedWindow;
import com.frostwire.transfers.speed.TransferSpeedHistory;
import java.awt.Color;
import java.awt.Rectangle;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.List;
import org.junit.jupiter.api.Test;

class SpeedGraphGeometryTest {
  private static final long SLOT = TransferSpeedHistory.SAMPLE_MILLIS;
  private static final long T0 = 1_800_000_000_000L - (1_800_000_000_000L % SLOT);
  private final Rectangle plot = new Rectangle(50, 20, 600, 200);

  @Test
  void timesAndSpeedsMapToThePlot() {
    SpeedGraphGeometry g = new SpeedGraphGeometry(plot, T0, T0 + 600_000, 1000);
    assertEquals(50, g.x(T0), 1e-9);
    assertEquals(650, g.x(T0 + 600_000), 1e-9);
    assertEquals(350, g.x(T0 + 300_000), 1e-9);
    assertEquals(220, g.y(0), 1e-9);
    assertEquals(20, g.y(1000), 1e-9);
    assertEquals(120, g.y(500), 1e-9);
    assertEquals(20, g.y(5000), 1e-9, "above the top is clamped");
    assertEquals(220, g.y(-5), 1e-9, "below zero is clamped");
    assertEquals(T0 + 300_000, g.timeAt(350));
    assertEquals(0.5, g.fractionAt(350), 1e-9);
    assertEquals(0, g.fractionAt(-100), 1e-9);
    assertEquals(1, g.fractionAt(5000), 1e-9);
  }

  @Test
  void degenerateInputsStayFinite() {
    SpeedGraphGeometry g = new SpeedGraphGeometry(plot, T0, T0, 0);
    assertTrue(g.endMillis() > g.startMillis());
    assertEquals(1, g.maxValue(), 0);
    assertTrue(Double.isFinite(g.x(T0 + 5)));
    assertEquals(plot, g.plot());
  }

  private static SpeedWindow windowWithGap() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    long t = T0;
    long total = 0;
    h.observe(t, 0, 0, -1, -1, TransferState.DOWNLOADING);
    for (int i = 0; i < 4; i++) {
      t += SLOT;
      total += 30_000;
      h.observe(t, total, total / 2, 2000, 1000, TransferState.DOWNLOADING);
    }
    t += 10 * SLOT; // asleep
    h.observe(t, total, total / 2, -1, -1, TransferState.DOWNLOADING);
    for (int i = 0; i < 3; i++) {
      t += SLOT;
      total += 30_000;
      h.observe(t, total, total / 2, 2000, 1000, TransferState.DOWNLOADING);
    }
    return h.window(T0, t, 1000);
  }

  @Test
  void gapsBreakLinesAndAreas() {
    SpeedWindow w = windowWithGap();
    SpeedGraphGeometry g = new SpeedGraphGeometry(plot, w.fromMillis(), w.toMillis(), 4000);
    List<Path2D> lines = g.lines(w, true, false);
    assertEquals(2, lines.size());
    assertEquals(2, g.areas(w, true).size());
    assertEquals(2, g.peakBands(w, false).size());
    assertEquals(2, g.lines(w, false, true).size());
    for (Path2D area : g.areas(w, true)) {
      Rectangle2D b = area.getBounds2D();
      assertEquals(plot.y + plot.height, b.getMaxY(), 1e-9, "areas reach the bottom edge");
      assertTrue(b.getMinX() >= plot.x && b.getMaxX() <= plot.x + plot.width);
    }
    // 1000 B/s average at the middle of a 0..4000 scale: three quarters down
    Rectangle2D line = lines.get(0).getBounds2D();
    assertEquals(plot.y + 150, line.getMinY(), 1e-6);
  }

  @Test
  void pointsSitInTheMiddleOfTheirTime() {
    SpeedWindow w = windowWithGap();
    assertEquals(T0 + SLOT / 2, SpeedGraphGeometry.pointTime(w, 0));
  }

  @Test
  void scaleMaxIncludesNearbyLimitsOnly() {
    assertEquals(1000, SpeedGraphGeometry.scaleMax(1000, 0, 0), 0);
    assertEquals(3000, SpeedGraphGeometry.scaleMax(1000, 3000, 0), 0);
    assertEquals(1000, SpeedGraphGeometry.scaleMax(1000, 50_000, -1), 0, "far limit ignored");
    assertEquals(4000, SpeedGraphGeometry.scaleMax(1000, 2000, 4000), 0);
    assertEquals(5000, SpeedGraphGeometry.scaleMax(0, 5000, 0), 0, "no data: limit sets scale");
    assertEquals(0, SpeedGraphGeometry.scaleMax(-1, 0, 0), 0);
  }

  @Test
  void hoverBoxStaysInsideThePlot() {
    assertEquals(112, SpeedGraphGeometry.hoverBoxX(100, 120, plot));
    assertEquals(600 - 12 - 120, SpeedGraphGeometry.hoverBoxX(600, 120, plot));
    assertEquals(plot.x, SpeedGraphGeometry.hoverBoxX(60, 700, plot));
  }

  @Test
  void agoUsesTheLargestWholeUnit() {
    assertEquals("0 s ago", SpeedGraphGeometry.ago(-5_000));
    assertEquals("45 s ago", SpeedGraphGeometry.ago(45_000));
    assertEquals("12 min ago", SpeedGraphGeometry.ago(12 * 60_000 + 30_000));
    assertEquals("5 h ago", SpeedGraphGeometry.ago(5 * 3_600_000L + 59 * 60_000));
    assertEquals("47 h ago", SpeedGraphGeometry.ago(47 * 3_600_000L));
    assertEquals("3 d ago", SpeedGraphGeometry.ago(3 * 86_400_000L + 1));
  }

  @Test
  void darknessFollowsLuminance() {
    assertTrue(SpeedGraphGeometry.isDark(new Color(0x202225)));
    assertFalse(SpeedGraphGeometry.isDark(Color.WHITE));
    assertFalse(SpeedGraphGeometry.isDark(null));
  }

  @Test
  void legendShowsAveragePeakAndTotalPerDirection() {
    SpeedWindow w = windowWithGap();
    String[] rows = SpeedGraph.legendRows(w, SpeedUnits.english());
    assertEquals(2, rows.length);
    assertTrue(rows[0].startsWith("↓"), rows[0]);
    assertTrue(rows[0].contains("Average 1,000 B/s"), rows[0]);
    assertTrue(rows[0].contains("Peak 2.0 KB/s"), rows[0]);
    assertTrue(rows[0].contains("Total 205 KB"), rows[0]);
    assertTrue(rows[1].startsWith("↑") && rows[1].contains("Average 500 B/s"), rows[1]);
    String[] empty = SpeedGraph.legendRows(null, SpeedUnits.english());
    assertTrue(empty[0].contains("Average 0 B/s"), empty[0]);
  }
}
