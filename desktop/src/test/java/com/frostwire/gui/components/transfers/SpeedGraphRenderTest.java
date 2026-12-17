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
import com.frostwire.transfers.speed.SpeedViewport;
import com.frostwire.transfers.speed.TransferSpeedHistory;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.TimeZone;
import javax.imageio.ImageIO;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Renders the speed graph offscreen over seven days of synthetic history (no window, so no drop
 * targets), checks it draws its series, and saves PNGs under {@code build/reports/speed-graph} (or
 * the {@code speedGraph.pngDir} system property) for a visual check of the 7 day view.
 */
class SpeedGraphRenderTest {
  @Test
  void hiddenDetailCardStopsItsRefreshTimer() throws Exception {
    SwingUtilities.invokeAndWait(
        () -> {
          JPanel card = new JPanel();
          SpeedGraph graph = new SpeedGraph();
          card.add(graph);
          card.addNotify();
          try {
            assertTrue(graph.isRefreshRunning());
            card.setVisible(false);
            assertFalse(graph.isRefreshRunning());
            card.setVisible(true);
            assertTrue(graph.isRefreshRunning());
          } finally {
            card.removeNotify();
          }
          assertFalse(graph.isRefreshRunning());
        });
  }

  private static final long SLOT = TransferSpeedHistory.SAMPLE_MILLIS;
  private static final long HOUR = 3_600_000L;
  private static final long END = 1_800_000_000_000L - (1_800_000_000_000L % SLOT);
  private static final Color DOWN = new Color(0x1E88E5);

  /** Seven days at 30 s: a daily download wave, a paused afternoon, steady seeding after day 5. */
  static TransferSpeedHistory sevenDays() {
    TransferSpeedHistory h = new TransferSpeedHistory();
    int samples = TransferSpeedHistory.CAPACITY;
    long start = END - samples * SLOT;
    long down = 0;
    long up = 0;
    h.observe(start, 0, 0, -1, -1, TransferState.DOWNLOADING);
    for (int i = 1; i <= samples; i++) {
      long t = start + i * SLOT;
      double day = (i * SLOT) / (24.0 * HOUR);
      TransferState state;
      int dRate;
      int uRate;
      if (day > 2.40 && day < 2.65) {
        state = TransferState.PAUSED;
        dRate = 0;
        uRate = 0;
      } else if (day < 5) {
        state = TransferState.DOWNLOADING;
        double wave = 0.55 + 0.45 * Math.sin(day * 2 * Math.PI);
        dRate = (int) (wave * 3.2 * 1024 * 1024 * (0.85 + 0.3 * noise(i)));
        uRate = (int) (180 * 1024 * (0.7 + 0.6 * noise(i + 7)));
      } else {
        state = TransferState.SEEDING;
        dRate = 0;
        uRate = (int) (420 * 1024 * (0.6 + 0.8 * noise(i + 3)));
      }
      if (day > 6.1 && day < 6.2) {
        state = TransferState.WAITING_FOR_I2P;
        uRate = 0;
      }
      down += dRate * 30L;
      up += uRate * 30L;
      long peakD = (long) (dRate * (1.2 + 0.8 * noise(i + 11)));
      long peakU = (long) (uRate * (1.2 + 0.8 * noise(i + 13)));
      h.observe(t, down, up, peakD, peakU, state);
    }
    return h;
  }

  /** A repeatable 0..1 pseudo random value. */
  private static double noise(int i) {
    long x = i * 2654435761L;
    x ^= x >>> 13;
    x *= 0x5bd1e995L;
    x ^= x >>> 15;
    return (x & 0xffff) / 65535.0;
  }

  private static SpeedGraphPanel panel(TransferSpeedHistory h, int w, int ht) {
    SpeedGraphPanel panel = new SpeedGraphPanel();
    panel.setSource(() -> h);
    panel.graph().setClock(() -> END, TimeZone.getTimeZone("UTC"), SpeedUnits.english());
    JPanel host = new JPanel(new java.awt.BorderLayout());
    host.setBackground(Color.WHITE);
    host.setOpaque(true);
    host.add(panel);
    host.setSize(w, ht);
    layout(host);
    return panel;
  }

  private static void layout(Component c) {
    c.doLayout();
    if (c instanceof Container) {
      for (Component child : ((Container) c).getComponents()) {
        layout(child);
      }
    }
  }

  private static BufferedImage render(SpeedGraphPanel panel) {
    Container host = panel.getParent();
    BufferedImage img =
        new BufferedImage(host.getWidth(), host.getHeight(), BufferedImage.TYPE_INT_RGB);
    Graphics2D g = img.createGraphics();
    host.paint(g);
    g.dispose();
    return img;
  }

  private static int countNear(BufferedImage img, Color c) {
    int n = 0;
    for (int y = 0; y < img.getHeight(); y++) {
      for (int x = 0; x < img.getWidth(); x++) {
        int rgb = img.getRGB(x, y);
        int dr = Math.abs(((rgb >> 16) & 0xff) - c.getRed());
        int dg = Math.abs(((rgb >> 8) & 0xff) - c.getGreen());
        int db = Math.abs((rgb & 0xff) - c.getBlue());
        if (dr + dg + db < 40) {
          n++;
        }
      }
    }
    return n;
  }

  private static void save(BufferedImage img, String name) throws Exception {
    File dir = new File(System.getProperty("speedGraph.pngDir", "build/reports/speed-graph"));
    if (dir.isDirectory() || dir.mkdirs()) {
      ImageIO.write(img, "png", new File(dir, name));
    }
  }

  @Test
  void sevenDayViewDrawsBothSeriesAndMarkers() throws Exception {
    TransferSpeedHistory h = sevenDays();
    assertEquals(TransferSpeedHistory.CAPACITY, h.sampleCount());
    assertTrue(h.markers().size() >= 4, "markers: " + h.markers());
    SpeedGraphPanel panel = panel(h, 900, 300);
    panel.graph().showSpan(SpeedViewport.MAX_SPAN_MILLIS);
    assertTrue(panel.spanButton(3).isSelected(), "7d is selected");
    assertFalse(panel.nowButton().isEnabled(), "live: Now has nothing to do");
    panel.graph().setLimits(4L * 1024 * 1024, 0);
    BufferedImage img = render(panel);
    save(img, "speed-graph-7d.png");
    assertTrue(countNear(img, DOWN) > 500, "download line drawn");
    assertTrue(countNear(img, new Color(0x43A047)) > 200, "upload line drawn");
  }

  @Test
  void oneHourViewWithHoverReadout() throws Exception {
    TransferSpeedHistory h = sevenDays();
    SpeedGraphPanel panel = panel(h, 900, 300);
    panel.graph().showSpan(HOUR);
    BufferedImage plain = render(panel);
    panel.graph().setHover(new Point(600, 170));
    BufferedImage hovered = render(panel);
    save(hovered, "speed-graph-1h-hover.png");
    int diff = 0;
    for (int y = 0; y < plain.getHeight(); y++) {
      for (int x = 0; x < plain.getWidth(); x++) {
        if (plain.getRGB(x, y) != hovered.getRGB(x, y)) {
          diff++;
        }
      }
    }
    assertTrue(diff > 1000, "hover pane drawn: " + diff + " pixels changed");
    assertTrue(panel.spanButton(0).isSelected());
  }

  @Test
  void dragParksTheViewAndNowGoesLive() {
    TransferSpeedHistory h = sevenDays();
    SpeedGraphPanel panel = panel(h, 900, 300);
    render(panel); // lays out the plot the drag maps against
    panel.graph().viewport().pan(-2 * HOUR, END, h.oldestMillis());
    panel.syncButtons();
    assertFalse(panel.graph().viewport().isLive());
    assertTrue(panel.nowButton().isEnabled());
    panel.nowButton().doClick();
    assertTrue(panel.graph().viewport().isLive());
    assertFalse(panel.nowButton().isEnabled());
    panel.spanButton(1).doClick();
    assertEquals(6 * HOUR, panel.graph().viewport().spanMillis());
    assertTrue(panel.spanButton(1).isSelected());
    assertFalse(panel.spanButton(0).isSelected());
  }

  @Test
  void emptyHistoryShowsTheWaitingText() throws Exception {
    SpeedGraphPanel panel = panel(new TransferSpeedHistory(), 600, 240);
    BufferedImage img = render(panel);
    save(img, "speed-graph-empty.png");
    assertTrue(countNear(img, DOWN) < 100, "only the legend swatch, no line");
    SpeedGraphPanel none = panel(null, 600, 240);
    render(none);
  }
}
